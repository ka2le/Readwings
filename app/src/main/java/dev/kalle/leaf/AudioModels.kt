package dev.kalle.leaf

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract as Docs
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

internal data class NarrationVoice(val uri: String, val name: String)
internal data class NarrationModel(val uri: String, val name: String, val decoder: String, val voices: List<NarrationVoice>)
internal data class AudioModelState(val folder: String? = null, val folderName: String = "Choose model folder",
    val models: List<NarrationModel> = emptyList(), val selected: String? = null, val voice: String? = null,
    val speed: Float = 1f, val busy: Boolean = false, val status: String = "", val progress: Float? = null, val error: String? = null, val problem: NarrationComponent? = null) {
    val model get() = models.firstOrNull { it.uri == selected }
    val chosenVoice get() = model?.voices?.firstOrNull { it.uri == voice }
    val ready get() = model != null && chosenVoice != null
}

/** One shared, scoped folder. Only small URI references live in private app storage. */
internal class AudioModels private constructor(private val context: Context) {
    private val prefs=context.getSharedPreferences("leaf-audiobook",0)
    private val resolver=context.contentResolver
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val mutable=MutableStateFlow(restore())
    val state=mutable.asStateFlow()
    private var work: Job?=null
    @Volatile private var connection: HttpURLConnection?=null
    companion object {
        @Volatile private var instance: AudioModels?=null
        fun get(context: Context): AudioModels = instance ?: synchronized(this) {
            instance ?: AudioModels(context.applicationContext).also { instance=it }
        }
    }
    private fun restore(): AudioModelState = runCatching {
        val a=JSONArray(prefs.getString("models","[]"))
        AudioModelState(prefs.getString("folder",null),prefs.getString("folderName",null) ?: "Choose model folder",
            List(a.length()) { i -> val j=a.getJSONObject(i); val voices=j.getJSONArray("voices")
                NarrationModel(j.getString("uri"),j.getString("name"),j.getString("decoder"),List(voices.length()) { v ->
                    val voice=voices.getJSONObject(v); NarrationVoice(voice.getString("uri"),voice.getString("name")) }) },
            prefs.getString("selected",null),prefs.getString("voice",null),prefs.getFloat("speed",1f).takeIf { it.isFinite() }?.coerceIn(.5f,2f) ?: 1f)
    }.getOrDefault(AudioModelState())
    private fun save() {
        val s=mutable.value; val a=JSONArray()
        s.models.forEach { m -> a.put(JSONObject().put("uri",m.uri).put("name",m.name).put("decoder",m.decoder)
            .put("voices",JSONArray().apply { m.voices.forEach { put(JSONObject().put("uri",it.uri).put("name",it.name)) } })) }
        check(prefs.edit().putString("folder",s.folder).putString("folderName",s.folderName).putString("models",a.toString())
            .putString("selected",s.selected).putString("voice",s.voice).putFloat("speed",s.speed).commit()) { "Cannot save audiobook settings." }
    }
    fun select(model: NarrationModel) { mutable.update { it.copy(selected=model.uri,voice=model.voices.firstOrNull { v -> v.uri==it.voice }?.uri ?: preferred(model.voices),error=null) }; save() }
    fun voice(voice: NarrationVoice) { mutable.update { it.copy(voice=voice.uri,error=null) }; save() }
    fun speed(value: Float) { if(value.isFinite()) { mutable.update { it.copy(speed=value.coerceIn(.5f,2f)) }; save() } }
    private fun preferred(voices: List<NarrationVoice>)=voices.firstOrNull { it.name.startsWith("Wyatt") }?.uri ?: voices.firstOrNull()?.uri
    private fun root(tree: Uri)=Docs.buildDocumentUriUsingTree(tree,Docs.getTreeDocumentId(tree))
    private data class Entry(val name: String,val uri: Uri,val directory: Boolean)
    private fun children(dir: Uri): List<Entry> = narrationStep(NarrationComponent.MODEL_ACCESS) { resolver.query(Docs.buildChildDocumentsUriUsingTree(dir,Docs.getDocumentId(dir)),
        arrayOf(Docs.Document.COLUMN_DISPLAY_NAME,Docs.Document.COLUMN_DOCUMENT_ID,Docs.Document.COLUMN_MIME_TYPE),null,null,null)?.use { c ->
        buildList { while(c.moveToNext()) add(Entry(c.getString(0),Docs.buildDocumentUriUsingTree(dir,c.getString(1)),c.getString(2)==Docs.Document.MIME_TYPE_DIR)) }
    } ?: error("Cannot read the model folder. Choose the folder again.") }
    fun chooseFolder(tree: Uri)=launch {
        require(tree.authority=="com.android.externalstorage.documents") { "Choose a folder on this phone or SD card." }
        resolver.takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val models=scan(tree) // A failed/cancelled choice preserves the working configuration.
        val old=mutable.value
        mutable.update { it.copy(folder=tree.toString(),folderName=Docs.getTreeDocumentId(tree).substringAfter(':').ifBlank { "Internal storage" },models=models,
            selected=old.selected?.takeIf { id -> models.any { m -> m.uri==id } },error=null) }
        adoptFirst(); save()
    }
    fun refresh()=launch {
        val tree=Uri.parse(checkNotNull(mutable.value.folder) { "Choose a model folder first." })
        val models=scan(tree)
        mutable.update { it.copy(models=models,selected=it.selected?.takeIf { id -> models.any { m -> m.uri==id } }) }
        adoptFirst(); save()
    }
    private fun adoptFirst() {
        val s=mutable.value; val model=s.model ?: s.models.firstOrNull()
        mutable.update { it.copy(selected=model?.uri,voice=model?.voices?.firstOrNull { v -> v.uri==s.voice }?.uri ?: model?.voices?.let(::preferred),
            status=if(model==null) "No compatible bundles found. Download ZONOS3-Mini below, or add a ZONOS3 backbone, matching ZAC decoder and voice embeddings in one folder." else "") }
    }
    private suspend fun scan(tree: Uri): List<NarrationModel> {
        val found=mutableListOf<NarrationModel>()
        suspend fun visit(dir: Uri,depth: Int) {
            currentCoroutineContext().ensureActive()
            val entries=children(dir)
            val weights=entries.filter { !it.directory && it.name.endsWith(".gguf",true) }.map { it to architecture(it.uri) }
            val decoder=weights.firstOrNull { it.second=="mossdual_istft" }?.first
            if(decoder!=null) {
                val voices=mutableListOf<NarrationVoice>()
                suspend fun voicesAt(d: Uri,n: Int) { children(d).forEach { e ->
                    currentCoroutineContext().ensureActive()
                    if(e.name.endsWith(".embedding.npy",true)) voices.add(NarrationVoice(e.uri.toString(),voiceLabel(e.name)))
                    else if(e.directory && n<3) voicesAt(e.uri,n+1)
                } }
                voicesAt(dir,0)
                weights.filter { it.second=="zonos3" }.forEach { (entry,_) ->
                    found.add(NarrationModel(entry.uri.toString(),entry.name,decoder.uri.toString(),voices.sortedBy { it.name }))
                }
            }
            if(depth<3) entries.filter { it.directory && !it.name.startsWith('.') }.forEach { visit(it.uri,depth+1) }
        }
        visit(root(tree),0)
        return found.sortedBy { it.name }
    }
    private fun architecture(uri: Uri): String? {
        val input=narrationStep(NarrationComponent.MODEL_ACCESS) { resolver.openInputStream(uri) ?: throw java.io.FileNotFoundException("Model file is unavailable") }
        return try { input.buffered().use(::ggufArchitecture) } catch(e: SecurityException) { throw NarrationProblem(NarrationComponent.MODEL_ACCESS,e) }
        catch(e: java.io.IOException) { throw NarrationProblem(NarrationComponent.MODEL_ACCESS,e) }
        catch(_: IllegalArgumentException) { null } // An unrelated/invalid GGUF is not an access problem.
        catch(_: IllegalStateException) { null }
    }
    private fun pending(uri: String,add: Boolean) {
        val set=prefs.getStringSet("partials",emptySet()).orEmpty().toMutableSet(); if(add) set.add(uri) else set.remove(uri)
        check(prefs.edit().putStringSet("partials",set).commit())
    }
    private suspend fun cleanup() { prefs.getStringSet("partials",emptySet()).orEmpty().toSet().forEach { u ->
        currentCoroutineContext().ensureActive()
        if(runCatching { Docs.deleteDocument(resolver,Uri.parse(u)) }.getOrDefault(false)) pending(u,false)
    } }
    fun download()=launch {
        val tree=Uri.parse(checkNotNull(mutable.value.folder) { "Choose a model folder first." })
        cleanup()
        val catalog=JSONObject(context.assets.open("zonos-catalog.json").bufferedReader().use { it.readText() })
        val files=catalog.getJSONArray("files"); val total=(0 until files.length()).sumOf { files.getJSONObject(it).getLong("size") }
        var completed=0L
        val base=root(tree)
        val bundle=children(base).firstOrNull { it.directory && it.name=="zonos3-mini" }?.uri
            ?: checkNotNull(Docs.createDocument(resolver,base,Docs.Document.MIME_TYPE_DIR,"zonos3-mini"))
        for(i in 0 until files.length()) {
            currentCoroutineContext().ensureActive()
            val item=files.getJSONObject(i); val path=item.getString("path").removePrefix("gguf/"); val pieces=path.split('/')
            var dir=bundle
            for(piece in pieces.dropLast(1)) dir=children(dir).firstOrNull { it.directory && it.name==piece }?.uri
                ?: checkNotNull(Docs.createDocument(resolver,dir,Docs.Document.MIME_TYPE_DIR,piece))
            val name=pieces.last(); val size=item.getLong("size"); val expected=item.getString("sha256")
            mutable.update { it.copy(status="Downloading $name",progress=(completed.toDouble()/total).toFloat()) }
            val existing=children(dir).firstOrNull { it.name==name }
            if(existing!=null) {
                check(verify(existing.uri,size,expected)) { "$name already exists but does not match this download. Keep it in another bundle folder, then retry." }
                completed+=size; continue
            }
            var document=checkNotNull(Docs.createDocument(resolver,dir,"application/octet-stream",".readwing-${UUID.randomUUID()}.partial"))
            pending(document.toString(),true); var done=false
            try {
                val address="https://huggingface.co/Zyphra/ZONOS3-Mini/resolve/${catalog.getString("revision")}/"+item.getString("path").split('/').joinToString("/") { Uri.encode(it) }
                val conn=(URL(address).openConnection() as HttpURLConnection).apply { connectTimeout=30000; readTimeout=60000 }; connection=conn
                try {
                    check(conn.responseCode in 200..299) { "Download failed (HTTP ${conn.responseCode}): $name. Retry the download." }
                    val digest=MessageDigest.getInstance("SHA-256"); var copied=0L; var last=0L
                    conn.inputStream.use { input -> checkNotNull(resolver.openOutputStream(document,"w")).use { output ->
                        val buffer=ByteArray(128*1024)
                        while(true) { currentCoroutineContext().ensureActive(); val n=input.read(buffer); if(n<0) break
                            copied+=n; check(copied<=size) { "Unexpected download size: $name" }; output.write(buffer,0,n); digest.update(buffer,0,n)
                            val now=android.os.SystemClock.elapsedRealtime()
                            if(now-last>250) { mutable.update { it.copy(progress=((completed+copied).toDouble()/total).toFloat()) }; last=now }
                        }
                    } }
                    check(copied==size && digest.digest().hex()==expected) { "Download verification failed: $name. Retry." }
                } finally { conn.disconnect(); connection=null }
                mutable.update { it.copy(status="Verifying $name") }
                check(verify(document,size,expected)) { "Saved file verification failed: $name" }
                currentCoroutineContext().ensureActive()
                val previous=document.toString(); document=checkNotNull(Docs.renameDocument(resolver,document,name))
                pending(document.toString(),true); pending(previous,false); done=true
            } finally { if(done || runCatching { Docs.deleteDocument(resolver,document) }.getOrDefault(false)) pending(document.toString(),false) }
            completed+=size
        }
        val models=scan(tree); mutable.update { it.copy(models=models) }; adoptFirst(); save()
        mutable.update { it.copy(status="ZONOS3-Mini is ready",progress=1f) }
    }
    private suspend fun verify(uri: Uri,size: Long,hash: String): Boolean {
        var count=0L; val digest=MessageDigest.getInstance("SHA-256")
        resolver.openInputStream(uri)!!.use { input -> val b=ByteArray(128*1024)
            while(true) { currentCoroutineContext().ensureActive(); val n=input.read(b); if(n<0) break; count+=n; if(count>size) return false; digest.update(b,0,n) } }
        return count==size && digest.digest().hex()==hash
    }
    private fun launch(block: suspend () -> Unit) {
        if(mutable.value.busy) return
        mutable.update { it.copy(busy=true,error=null,problem=null,status="Reading model folder…",progress=null) }
        work=scope.launch {
            try { block() }
            catch(e: CancellationException) { mutable.update { it.copy(status="Cancelled. Completed files are kept.") }; throw e }
            catch(e: Exception) { mutable.update { if(isActive) it.copy(error=e.message ?: "Cannot access audiobook models.",problem=(e as? NarrationProblem)?.component ?: if(e is SecurityException || e is java.io.FileNotFoundException) NarrationComponent.MODEL_ACCESS else null) else it.copy(status="Cancelled. Completed files are kept.") } }
            finally { connection=null; mutable.update { it.copy(busy=false,progress=null) } }
        }
    }
    fun cancel() { work?.cancel(); connection?.disconnect() }
}
private fun ByteArray.hex()=joinToString("") { "%02x".format(it.toInt() and 255) }

/** Read only bounded GGUF metadata, never tensor data, when scanning shared folders. */
internal fun ggufArchitecture(input: InputStream): String? {
    fun bytes(n: Int): ByteArray { require(n in 0..1048576); return ByteArray(n).also { var p=0; while(p<n) { val r=input.read(it,p,n-p); require(r>0); p+=r } } }
    fun u32()=ByteBuffer.wrap(bytes(4)).order(ByteOrder.LITTLE_ENDIAN).int
    fun u64()=ByteBuffer.wrap(bytes(8)).order(ByteOrder.LITTLE_ENDIAN).long.also { require(it in 0..1000000) }
    fun string()=bytes(u64().toInt()).toString(Charsets.UTF_8)
    fun skip(type: Int,depth: Int=0) {
        require(depth<3)
        when(type) { 0,1,7 -> bytes(1); 2,3 -> bytes(2); 4,5,6 -> bytes(4); 10,11,12 -> bytes(8); 8 -> string()
            9 -> { val element=u32(); val count=u64(); repeat(count.toInt()) { skip(element,depth+1) } }; else -> error("Invalid GGUF metadata") }
    }
    require(bytes(4).contentEquals(byteArrayOf(71,71,85,70)))
    require(u32() in 2..3); u64(); val count=u64()
    repeat(count.toInt().coerceAtMost(4096)) { val key=string(); val type=u32()
        if(key=="general.architecture") { require(type==8); return string() }; skip(type)
    }
    return null
}

internal fun readVoice(input: InputStream): FloatArray {
    val b=input.use { it.readBytes() }; require(b.size in 778..65536 && b.copyOfRange(0,6).contentEquals(byteArrayOf(-109,78,85,77,80,89))) { "Invalid voice embedding file." }
    val v=b[6].toInt(); val offset=if(v==1) 10+(b[8].toInt() and 255)+((b[9].toInt() and 255) shl 8) else 12+ByteBuffer.wrap(b,8,4).order(ByteOrder.LITTLE_ENDIAN).int
    require(offset>0 && offset+192*4==b.size) { "Choose a 192-value ZONOS3 voice embedding." }
    val header=b.copyOfRange(if(v==1) 10 else 12,offset).toString(Charsets.US_ASCII)
    require(header.contains("<f4") && header.contains("False") && header.contains("192")) { "Unsupported voice embedding format." }
    val data=ByteBuffer.wrap(b,offset,192*4).order(ByteOrder.LITTLE_ENDIAN)
    return FloatArray(192) { data.float.also { require(it.isFinite()) } }
}

internal fun voiceLabel(filename: String): String {
    val parts=filename.removeSuffix(".embedding.npy").split('_')
    if(parts.size<2) return parts.first()
    val code=parts[1].substringBefore('-')
    val language=mapOf("en" to "English","fr" to "French","de" to "German","hi" to "Hindi","it" to "Italian",
        "ko" to "Korean","zh" to "Mandarin Chinese","pt" to "Portuguese","es" to "Spanish","te" to "Telugu")[code] ?: code
    val style=parts[1].substringAfter('-',"").replace("announcervoice","announcer").replace("asrm","ASMR")
    return parts[0]+" · "+if(style.isBlank()) language else "$style $language"
}

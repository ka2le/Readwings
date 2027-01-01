package dev.kalle.leaf

import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Point
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.models.selection.SelectionBoundary
import android.media.*
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal object ZonosNative {
    init { System.loadLibrary("readwing-audio") }
    external fun create(): Long
    external fun load(handle: Long, model: Int, decoder: Int)
    external fun speak(handle: Long, text: String, speaker: FloatArray): FloatArray?
    external fun cancel(handle: Long)
    external fun close(handle: Long)
}
internal data class SpeechCursor(val chapter: Int,val offset: Int)
internal data class SpeechChunk(val text: String,val start: SpeechCursor,val next: SpeechCursor)
/** Sample positions come from AudioTrack's playback head, never the ahead-of-playback write cursor. */
internal data class SpeechPlayback(val chunk: SpeechChunk,val frame: Int,val frames: Int,val speed: Float,val playing: Boolean,
    val following: Boolean=true)
internal interface SpeechSource: Closeable { suspend fun next(cursor: SpeechCursor): SpeechChunk? }

/** An isolated publication DOM keeps UTF-16 anchors identical to selection and page anchors. */
internal class EpubSpeechSource(context: Context,private val epub: Epub,host: FrameLayout): SpeechSource {
    private var current=-1
    private var ready: CancellableContinuation<Unit>?=null
    private var closed=false
    private val web: WebView=publicationWeb(context,{epub},object: PublicationBridge {
        override fun selecting(value: Boolean, centerX: Float, top: Float, bottom: Float, short: Boolean) {}; override fun boundary(direction: Int) {}; override fun position(raw: String) {}; override fun ready() {}
    },finished={ view ->
        view.evaluateJavascript(context.assets.open("reader.js").bufferedReader().use { it.readText() }) {
            ready?.takeIf { it.isActive }?.resume(Unit); ready=null
        }
    },failed={ message -> ready?.takeIf { it.isActive }?.resumeWithException(IllegalStateException(message)); ready=null })
    init { web.visibility=View.INVISIBLE; host.addView(web,FrameLayout.LayoutParams(1,1)) }
    override suspend fun next(cursor: SpeechCursor): SpeechChunk? = withContext(Dispatchers.Main.immediate) {
        var chapter=cursor.chapter; var offset=cursor.offset
        while(chapter in epub.chapters.indices) {
            check(!closed) { "Book narration has closed." }
            if(current!=chapter) {
                bookReadDeadline(15000) { suspendCancellableCoroutine<Unit> { cont ->
                    ready=cont
                    web.loadUrl("https://leaf.local/"+epub.chapters[chapter].path.split('/').joinToString("/") { Uri.encode(it) })
                } }
                current=chapter
            }
            val json=bookReadDeadline(5000) { suspendCancellableCoroutine<String> { c ->
                web.evaluateJavascript("window.leaf.narration($offset)") { if(c.isActive) c.resume(it) }
            } }
            val j=JSONObject(json)
            val text=j.getString("text")
            if(text.isNotBlank()) return@withContext SpeechChunk(text,SpeechCursor(chapter,j.getInt("start")),SpeechCursor(chapter,j.getInt("end")))
            chapter++; offset=0
        }
        null
    }
    override fun close() { closed=true; ready?.cancel(); ready=null; (web.parent as? FrameLayout)?.removeView(web); web.stopLoading(); web.destroy() }
}

internal class PdfSpeechSource(private val file: File): SpeechSource {
    private var renderer: PdfRenderer?=null
    override suspend fun next(cursor: SpeechCursor): SpeechChunk? =
        if (Build.VERSION.SDK_INT >= 35) nextPdf(cursor)
        else error("PDF narration needs Android 15 or newer and a PDF with selectable text.")

    @androidx.annotation.RequiresApi(35)
    private suspend fun nextPdf(cursor: SpeechCursor): SpeechChunk? = withContext(Dispatchers.IO) {
        val pdf=renderer ?: PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)).also { renderer=it }
        var number=cursor.chapter; var offset=cursor.offset
        while(number<pdf.pageCount) {
            currentCoroutineContext().ensureActive()
            if(number==remainderPage && offset==consumed && remainder.isNotBlank()) return@withContext pdfChunk(remainder,number,offset)
            val text=pdf.openPage(number).use { p ->
                if(offset==0) p.textContents.joinToString("\n") { it.text }
                else p.selectContent(SelectionBoundary(offset),SelectionBoundary(Point(p.width,p.height)))?.selectedTextContents?.joinToString("\n") { it.text }.orEmpty()
            }
            if(text.isNotBlank()) {
                // PDF API indices are not String offsets. Keep remaining extracted text in this source.
                return@withContext pdfChunk(text,number,offset)
            }
            number++; offset=0
        }
        null
    }
    private var remainder=""; private var remainderPage=-1; private var consumed=0
    private fun pdfChunk(text: String,page: Int,offset: Int): SpeechChunk {
        if(page!=remainderPage || offset!=consumed) { remainder=text; remainderPage=page; consumed=offset }
        val length=speechChunkEnd(remainder,0)
        val part=remainder.take(length); remainder=remainder.drop(length)
        val start=SpeechCursor(page,consumed); consumed+=length
        return SpeechChunk(part,start,if(remainder.isBlank()) SpeechCursor(page+1,0) else SpeechCursor(page,consumed))
    }
    override fun close() { renderer?.close(); renderer=null }
}

/** Prefer sentence boundaries; never split a surrogate pair or silently discard remaining text. */
internal fun speechChunkEnd(text: String,start: Int,limit: Int=220): Int {
    var end=(start+limit).coerceAtMost(text.length)
    if(end<text.length) {
        val sentence=(start until end).lastOrNull { it>start+40 && text[it] in ".!?。！？\n" }
        val space=(start until end).lastOrNull { it>start+40 && text[it].isWhitespace() }
        end=sentence?.plus(1) ?: space?.plus(1) ?: end
        if(end>start && end<text.length && text[end-1].isHighSurrogate() && text[end].isLowSurrogate()) end--
    }
    return end
}

internal data class AudiobookState(
    val active: Boolean=false, val paused: Boolean=false, val status: String="", val error: String?=null,
    val bookId: String?=null, val title: String="", val cursor: SpeechCursor?=null,
    val preparing: Boolean=false, val buffered: Int=0,val playback: SpeechPlayback?=null,
    val problem: NarrationComponent?=null) {
    /** Transport buttons already communicate playing/paused; keep preparation and recovery visible. */
    val message: String? get() = error ?: status.takeIf { it.isNotBlank() && it!="Paused" && it!="Reading aloud" }
}

internal interface SpeechSynthesizer: Closeable {
    fun load(model: NarrationModel, voice: NarrationVoice)
    fun speak(text: String): FloatArray?
    fun cancel()
}
private class NativeSpeechSynthesizer(private val context: Context): SpeechSynthesizer {
    private val handle=ZonosNative.create()
    private var speaker=FloatArray(0)
    override fun load(model: NarrationModel,voice: NarrationVoice) {
        val input=narrationStep(NarrationComponent.MODEL_ACCESS) {
            context.contentResolver.openInputStream(Uri.parse(voice.uri)) ?: throw java.io.FileNotFoundException("Voice embedding is missing")
        }
        speaker=narrationStep(NarrationComponent.VOICE) { readVoice(input) }
        narrationStep(NarrationComponent.MODEL_ACCESS) {
            context.contentResolver.openFileDescriptor(Uri.parse(model.uri),"r") ?: throw java.io.FileNotFoundException("ZONOS3 model is missing")
        }.use { m ->
            narrationStep(NarrationComponent.MODEL_ACCESS) {
                context.contentResolver.openFileDescriptor(Uri.parse(model.decoder),"r") ?: throw java.io.FileNotFoundException("ZAC decoder is missing")
            }.use { d ->
                narrationStep(NarrationComponent.RUNTIME) { ZonosNative.load(handle,m.fd,d.fd) }
            }
        }
    }

    override fun speak(text: String)=ZonosNative.speak(handle,text,speaker)
    override fun cancel()=ZonosNative.cancel(handle)
    override fun close()=ZonosNative.close(handle)
}

/** Process-owned playback. The foreground service, never an Activity lifecycle, owns its lifetime. */
internal class Audiobook private constructor(private val context: Context) {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val models=AudioModels.get(context)
    private val mutable=MutableStateFlow(AudiobookState()); val state=mutable.asStateFlow()
    val controls=state.map { it.copy(playback=null) }.distinctUntilChanged()
        .stateIn(scope,SharingStarted.Eagerly,AudiobookState())
    private val audio=context.getSystemService(AudioManager::class.java)
    private val lock=Any(); private var synth: SpeechSynthesizer?=null; private var track: AudioTrack?=null; private var trackStart=0
    private var work: Job?=null; private var serial=0; private var registered=false
    private var pending: (() -> Unit)?=null
    private val transport=NarrationTransport { state.value.paused }
    private var hasFocus=false
    private var sleepVolume = 1f
    fun sleepGain(gain: Float) = synchronized(lock) {
        sleepVolume = gain.coerceIn(0f, 1f)
        track?.setVolume(sleepVolume)
    }
    internal var synthesizerFactory: ()->SpeechSynthesizer = { NativeSpeechSynthesizer(context) }
    private val noisy=object: BroadcastReceiver() { override fun onReceive(c: Context?,i: Intent?) { pause() } }
    private val attributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { change ->
            hasFocus=change==AudioManager.AUDIOFOCUS_GAIN
            if(!hasFocus) pause()
        }.setWillPauseWhenDucked(true).build()
    init {
        scope.launch {
            models.state.map { it.selected to it.voice }.distinctUntilChanged().drop(1).collect {
                if(state.value.active) stop()
            }
        }
    }
    fun pause() { if(mutable.value.active) {
        mutable.update { it.copy(paused=true,status="Paused",playback=it.playback?.copy(playing=false)) }
        val frame=synchronized(lock) { track?.let { it.pause(); trackStart+it.playbackHeadPosition } }
        if(frame!=null) mutable.update { it.copy(playback=it.playback?.let { p -> p.copy(frame=frame.coerceIn(0,p.frames)) }) }
    } }
    fun resume() { if(mutable.value.active) {
        // Reassert the media service before requesting focus, including lock-screen resumes.
        try { context.startForegroundService(Intent(context,AudiobookService::class.java).setAction("play")) }
        catch(e: Exception) { mutable.update { it.copy(status="Cannot resume audiobook: ${e.message}") } }
    } }
    internal fun resumeForeground() { if(mutable.value.active) {
        if(hasFocus || requestFocus()) {
            mutable.update { it.copy(paused=false,status=if(it.preparing) "Preparing narration…" else "Reading aloud",playback=it.playback?.copy(playing=!it.preparing)) }
            synchronized(lock) { track?.play() }
            transport.wake()
        } else mutable.update { it.copy(status="Audio is in use. Tap Play to try again.") }
    } }
    private fun requestFocus(): Boolean {
        hasFocus=audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasFocus
    }
    fun seek(seconds: Int) { if(mutable.value.active) transport.seek(seconds) }
    /** Keep the audible position after the transport disappears, including a stop between progress ticks. */
    private fun stoppedPlayback(): SpeechPlayback? = synchronized(lock) {
        track?.pause()
        mutable.value.playback?.let { p -> p.copy(
            frame=track?.let { (trackStart+it.playbackHeadPosition.toLong().and(0xffffffffL)).coerceIn(0,p.frames.toLong()).toInt() } ?: p.frame,
            playing=false,following=false) }
    }
    internal fun clearStoppedPosition(bookId: String) {
        mutable.update { if(!it.active && it.bookId==bookId) it.copy(playback=null) else it }
    }
    fun stop() {
        val previous=mutable.value
        val last=stoppedPlayback()
        serial++; pending=null; work?.cancel()
        synchronized(lock) { synth?.cancel(); track?.pause(); track?.flush() }
        transport.takeSeekSeconds()
        mutable.value=AudiobookState(bookId=previous.bookId,cursor=previous.cursor,playback=last)
        hasFocus=false; audio.abandonAudioFocusRequest(focus)
        if(registered) { context.unregisterReceiver(noisy); registered=false }
    }
    fun start(book: Book,source: () -> SpeechSource,start: SpeechCursor, onPassage: (SpeechCursor) -> Unit = {}) {
        val settings=models.state.value
        if(!settings.ready) return
        stop(); val token=serial; val previous=work
        mutable.value=AudiobookState(active=true,bookId=book.id,title=book.title,cursor=start,status="Loading ${settings.model!!.name}…",preparing=true)
        pending={
            work=scope.launch {
                previous?.join() // A cancelled native call must release its weights before the next session loads.
                var content: SpeechSource?=null; var native: SpeechSynthesizer?=null
                try {
                    narrationStep(NarrationComponent.AUDIO) { check(requestFocus()) { "Audio is in use. Try narration again when it is available." } }
                    context.registerReceiver(noisy,IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)); registered=true
                    content=narrationStep(NarrationComponent.BOOK) { source() }
                    withContext(Dispatchers.IO) {
                        native=narrationStep(NarrationComponent.RUNTIME) { synthesizerFactory() }; synchronized(lock) { synth=native }; ensureActive()
                        narrationStep(NarrationComponent.RUNTIME) { native!!.load(settings.model!!,settings.chosenVoice!!) }
                    }
                    runPipeline(content!!,native!!,start,onPassage)
                    if(token==serial) mutable.update { it.copy(active=false,paused=false,preparing=false,buffered=0,
                        playback=it.playback?.let { p -> p.copy(frame=p.frames,playing=false,following=false) },status="Finished reading") }
                } catch(e: CancellationException) { throw e }
                catch(e: Exception) { if(token==serial) { val last=stoppedPlayback(); mutable.update { it.copy(active=false,paused=false,preparing=false,buffered=0,playback=last,problem=(e as? NarrationProblem)?.component ?: NarrationComponent.RUNTIME,error=e.message ?: "Audiobook playback failed.") } } }
                catch(e: LinkageError) { if(token==serial) { val last=stoppedPlayback(); mutable.update { it.copy(active=false,preparing=false,playback=last,problem=NarrationComponent.RUNTIME,error="The ZONOS3 runtime is unavailable on this device: ${e.message}") } } }
                finally {
                    withContext(NonCancellable) {
                        withContext(Dispatchers.IO) {
                            synchronized(lock) { if(synth===native) synth=null }
                            native?.close()
                        }
                        content?.close()
                        if(token==serial) { hasFocus=false; audio.abandonAudioFocusRequest(focus); if(registered) { context.unregisterReceiver(noisy); registered=false } }
                    }
                }
            }
        }
        try { context.startForegroundService(Intent(context,AudiobookService::class.java)) }
        catch(e: Exception) { pending=null; mutable.update { it.copy(active=false,problem=NarrationComponent.AUDIO,error="Cannot start audiobook playback: ${e.message}") } }
    }
    internal fun beginForeground() { pending?.also { pending=null }?.invoke() }

    private suspend fun runPipeline(source: SpeechSource,native: SpeechSynthesizer,start: SpeechCursor,
        onPassage: (SpeechCursor) -> Unit)=coroutineScope {
        val timeline=NarrationTimeline(); var cursor=start; var index=0; var position=0
        val moved=MutableStateFlow(0L)
        val sourceLock=kotlinx.coroutines.sync.Mutex()
        suspend fun ensure(target: Int): Boolean {
            sourceLock.lock()
            try {
                while(timeline.passages.size<=target && !timeline.ended) {
                    val chunk=narrationStep(NarrationComponent.BOOK) { source.next(cursor) }
                    if(chunk==null) timeline.ended=true
                    else { check(chunk.next!=cursor) { "Narration could not advance through this passage." }; cursor=chunk.next; timeline.add(chunk) }
                }
                return target in timeline.passages.indices
            } finally { sourceLock.unlock() }
        }
        val producer=launch {
            while(isActive) {
                // A seek can change the target while ensure is suspended reading the end of the book.
                val stamp=moved.value
                val target=(index..index+2).firstOrNull { i ->
                    i>=timeline.passages.size || timeline.passages[i].samples==null
                }
                if(target==null || !ensure(target)) { moved.first { it!=stamp }; continue }
                val passage=timeline.passages[target]
                val began=android.os.SystemClock.elapsedRealtime()
                val samples=withContext(Dispatchers.IO) { narrationStep(NarrationComponent.RUNTIME) { native.speak(passage.chunk.text) } }
                ensureActive(); check(samples!=null && samples.isNotEmpty()) { "ZONOS3 produced no audio for this passage." }
                passage.frames=samples.size; passage.samples=samples
                timeline.retain(index)
                android.util.Log.i("ReadwingAudio","Prepared passage=$target audioMs=${samples.size*1000L/44100} generationMs=${android.os.SystemClock.elapsedRealtime()-began}")
                mutable.update { it.copy(buffered=(index+1..index+2).count { i -> timeline.passages.getOrNull(i)?.samples!=null }) }
                transport.wake()
            }
        }
        try {
            while(isActive) {
                val seconds=transport.takeSeekSeconds()
                if(seconds!=0) {
                    var remaining=position.toLong()+seconds.toLong()*44100
                    while(remaining<0 && index>0) { index--; remaining+=timeline.passages[index].frames }
                    while(ensure(index) && remaining>=timeline.passages[index].frames) {
                        if(!ensure(index+1)) { remaining=timeline.passages[index].frames-1L; break }
                        remaining-=timeline.passages[index].frames; index++
                    }
                    position=remaining.coerceAtLeast(0).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    val target=timeline.passages.getOrNull(index)
                    mutable.update { it.copy(cursor=target?.chunk?.start,playback=target?.let { p ->
                        SpeechPlayback(p.chunk,position.coerceAtMost(p.frames),p.frames,models.state.value.speed,false)
                    }) }
                    moved.value++
                }
                val available=ensure(index)
                if(transport.seeking) continue
                if(!available) break
                val passage=timeline.passages[index]
                val samples=passage.samples
                if(samples==null) {
                    mutable.update { it.copy(preparing=true,playback=it.playback?.copy(playing=false),status=if(it.paused) "Paused" else "Preparing narration…") }
                }
                if(samples==null || state.value.paused) { transport.awaitPlayback(passage); continue }
                position=position.coerceAtMost(samples.lastIndex)
                mutable.update { it.copy(cursor=passage.chunk.start,preparing=false,status="Reading aloud",
                    playback=SpeechPlayback(passage.chunk,position,samples.size,models.state.value.speed,true)) }
                onPassage(passage.chunk.start)
                position=narrationStep(NarrationComponent.AUDIO) { play(samples,position,passage.chunk) }
                if(transport.seeking) continue
                index++; position=0; timeline.retain(index.coerceAtMost(timeline.passages.size)); moved.value++
            }
        } finally { producer.cancelAndJoin() }
    }
    /** Nonblocking writes let pause, seek and cancellation interrupt both feeding and final drain. */
    private suspend fun play(samples: FloatArray,start: Int,chunk: SpeechChunk): Int=withContext(Dispatchers.IO) {
        val buffer=maxOf(32768,AudioTrack.getMinBufferSize(44100,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_FLOAT))
        val player=AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(AudioFormat.Builder().setSampleRate(44100)
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(buffer).setTransferMode(AudioTrack.MODE_STREAM).build()
        synchronized(lock) { player.setVolume(sleepVolume); track=player; trackStart=start }
        fun head()=(start+player.playbackHeadPosition.toLong().and(0xffffffffL)).coerceAtMost(samples.size.toLong()).toInt()
        try {
            var offset=start; var speed=0f; var reported=0L
            while(isActive && !transport.seeking) {
                if(state.value.paused) { transport.awaitPlayback(); continue }
                val desired=models.state.value.speed
                if(desired!=speed) { player.playbackParams=PlaybackParams().setSpeed(desired).setPitch(1f); speed=desired }
                synchronized(lock) { if(!state.value.paused && player.playState!=AudioTrack.PLAYSTATE_PLAYING) player.play() }
                val now=android.os.SystemClock.elapsedRealtime()
                if(now-reported>=80) {
                    reported=now; val frame=head()
                    mutable.update { s -> if(s.playback?.chunk===chunk && s.active && !s.paused)
                        s.copy(playback=SpeechPlayback(chunk,frame,samples.size,desired,true)) else s }
                }
                if(offset<samples.size) {
                    val written=player.write(samples,offset,minOf(2048,samples.size-offset),AudioTrack.WRITE_NON_BLOCKING)
                    check(written>=0) { "Audio output failed ($written). Reconnect your audio output and try again." }
                    offset+=written; if(written==0) delay(12)
                } else if(head()>=samples.size) break else delay(20)
            }
            ensureActive(); head()
        } finally { synchronized(lock) { if(track===player) track=null; player.pause(); player.flush(); player.release() } }
    }
    companion object {
        @Volatile private var instance: Audiobook?=null
        fun get(context: Context): Audiobook=instance ?: synchronized(this) {
            instance ?: Audiobook(context.applicationContext).also { instance=it }
        }
    }
}

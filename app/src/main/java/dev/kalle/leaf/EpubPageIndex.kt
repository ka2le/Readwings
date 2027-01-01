package dev.kalle.leaf

import android.content.Context
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.FrameLayout
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

/** Measures each spine document with the same WebView, fonts and viewport as the reader, without navigating it. */
internal class EpubPageIndex(private val context: Context, private val host: FrameLayout, private val book: Book,
    private val publication: Epub, private val scope: CoroutineScope, private val changed: (BookPages)->Unit) {
    private val prefs=context.getSharedPreferences("leaf-page-counts",0)
    private var layoutKey=""
    private var settings="{}"
    private var width=0; private var height=0
    private var counts=IntArray(publication.chapters.size)
    private val localNotes=mutableMapOf<String,Pair<Int,Int>>()
    private var notes=emptyList<BookNotesWire.Entry>()
    private var worker: Job?=null
    private var disposed=false
    var state=BookPages(counts.toList())
        private set
    private fun emit(error: String?=null) {
        val base=BookPages(counts.toList(),error=error)
        state=base.copy(notePages=if(base.ready) localNotes.mapValues { (_,point)->base.page(point.first,point.second)!! } else emptyMap())
        if(!disposed) changed(state)
    }
    fun configure(w: Int,h: Int,style: ReadingStyle,cssSize: Float) {
        if(w<1 || h<1 || disposed) return
        val version=WebView.getCurrentWebViewPackage()?.longVersionCode ?: 0
        val key=stableId("pages-v1:${book.modified}:${book.size}:${publication.chapters.map { it.path }}:$w:$h:${context.resources.displayMetrics.density}:$cssSize:${style.fontChoice}:$version")
        if(key==layoutKey) return
        layoutKey=key; width=w; height=h
        settings=JSONObject().put("size",cssSize).put("publisher",style.publisherFont).put("font",style.readerFont)
            .put("paper","#ffffff").put("text","#000000").toString()
        localNotes.clear()
        counts=runCatching {
            val saved=JSONArray(prefs.getString("${book.id}:$key","[]"))
            require(saved.length()==publication.chapters.size)
            IntArray(saved.length()) { saved.getInt(it).also { n->require(n>0) } }
        }.getOrElse { IntArray(publication.chapters.size) }
        emit(); start()
    }
    fun notes(rows: List<BookNotesWire.Entry>) {
        val next=rows.filter { it.passage!=null && it.passage.pdfPoints==null && it.passage.chapter in publication.chapters.indices }
        if(next.map { it.id to it.passage?.let { p->Triple(p.chapter,p.start,p.quote) } } == notes.map { it.id to it.passage?.let { p->Triple(p.chapter,p.start,p.quote) } }) return
        notes=next
        localNotes.keys.retainAll(next.map { it.id }.toSet())
        if(layoutKey.isNotEmpty()) start()
    }
    fun retry() { if(layoutKey.isNotEmpty()) start() }
    private fun start() {
        worker?.cancel()
        worker=scope.launch {
            delay(100)
            if(disposed) return@launch
            var browser: WebView?=null
            var waiting: CompletableDeferred<Int>?=null
            var reported=0
            var expected=""
            val bridge=object : PublicationBridge {
                @JavascriptInterface override fun selecting(value: Boolean, centerX: Float, top: Float, bottom: Float, short: Boolean) {}
                @JavascriptInterface override fun boundary(direction: Int) {}
                @JavascriptInterface override fun position(raw: String) { host.post { reported=runCatching { JSONObject(raw).getInt("pages") }.getOrDefault(0) } }
                @JavascriptInterface override fun ready() { host.post { if(reported>0) waiting?.complete(reported) } }
            }
            try {
                val targets=notes.toList()
                for(chapter in publication.chapters.indices) {
                    val inSection=targets.filter { it.passage!!.chapter==chapter && it.id !in localNotes }
                    if(counts[chapter]>0 && inSection.isEmpty()) continue
                    if(browser==null) {
                        browser=publicationWeb(context,{ publication },bridge,finished={ view ->
                            if(view.url==expected && waiting?.isActive==true) view.evaluateJavascript(context.assets.open("reader.js").bufferedReader().use { it.readText() }) {
                                view.evaluateJavascript("window.leaf.layout($settings,0,false,null)",null)
                            }
                        },failed={ message -> waiting?.completeExceptionally(IllegalStateException(message)) }).apply {
                            alpha=0f; importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                            isFocusable=false; isFocusableInTouchMode=false
                        }
                        host.overlay.add(browser)
                        browser.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
                        browser.layout(0,0,width,height)
                    }
                    reported=0; waiting=CompletableDeferred()
                    expected="https://leaf.local/"+publication.chapters[chapter].path.split('/').joinToString("/") { android.net.Uri.encode(it) }
                    browser.loadUrl(expected)
                    counts[chapter]=withTimeout(20_000) { waiting!!.await() }
                    if(inSection.isNotEmpty()) {
                        val raw=withTimeout(8_000) { evaluate(browser,"window.leaf.pageIndices(${JSONArray(inSection.map { it.passage!!.json() })})") }
                        val pages=JSONArray(raw)
                        inSection.forEachIndexed { i,row -> if(!pages.isNull(i)) localNotes[row.id]=chapter to pages.getInt(i) }
                    }
                    emit()
                }
                if(counts.all { it>0 }) prefs.edit().putString("${book.id}:$layoutKey",JSONArray(counts.toList()).toString()).apply()
                emit()
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { emit("${book.title}: book pages could not be counted. ${e.localizedMessage ?: "Try again"}") }
            finally { waiting=null; browser?.let { host.overlay.remove(it); it.removeJavascriptInterface("LeafBridge"); it.stopLoading(); it.destroy() } }
        }
    }
    private suspend fun evaluate(view: WebView,script: String): String = suspendCancellableCoroutine { continuation ->
        view.evaluateJavascript(script) { if(continuation.isActive) continuation.resume(it) }
    }
    fun dispose() { disposed=true; worker?.cancel() }
}

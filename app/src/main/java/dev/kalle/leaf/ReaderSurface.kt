package dev.kalle.leaf

import android.animation.Animator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.webkit.*
import android.widget.FrameLayout
import android.widget.ImageView
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLConnection
import kotlin.math.*

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility", "ViewConstructor")
class ReaderSurface(context: Context, val book: Book, private val library: Library,
    private val onTap: (Float, Float) -> Unit,
    private val onStyle: (ReadingStyle) -> Unit,
    private val onPlace: (Place) -> Unit,
    private val onProblem: (String) -> Unit,
    private val onLoaded: () -> Unit,
    private val onSelection: (String) -> Unit = {},
    private val onComment: (String) -> Unit = {},
    private val onNarrate: (Int,Int) -> Unit = { _,_ -> },
    private val onBookPages: () -> Unit = {},
    private val onNavigate: () -> Unit = {},
    private val onReturnPoint: (Boolean) -> Unit = {},
    private val onBlund: (Int,Int) -> Unit = { _,_ -> },
    private val onDefine: (String,Boolean) -> Unit = { _,_ -> }) : FrameLayout(context) {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Main.immediate)
    private var style = library.style(book.id)
    private var place = library.place(book.id)
    private var epub: Epub? = null
    private var pageIndex: EpubPageIndex? = null
    private var pendingBookPage: Int? = null
    private data class ReturnPoint(val place: Place, val width: Int, val height: Int, val style: ReadingStyle)
    private var returnPoint: ReturnPoint? = null
    /** Only explicit contents/page/progress UI calls this; ordinary turns and speech do not. */
    internal fun deliberateJump(jump: () -> Unit) {
        if(!loaded || disposed || awaiting) return
        if(returnPoint==null) { returnPoint=ReturnPoint(place, width, height, style); onReturnPoint(true) }
        jump()
    }
    /** The temporary return strip goes away when tapped. Compare the full destination viewport. */
    internal fun returnPage(viewportWidth: Int, viewportHeight: Int, destinationStyle: ReadingStyle): Int? {
        val origin = returnPoint ?: return null
        if (book.format == "pdf") return origin.place.page + 1
        return origin.place.bookPage?.takeIf {
            origin.width == viewportWidth && origin.height == viewportHeight &&
                origin.style.textSp == destinationStyle.textSp && origin.style.fontChoice == destinationStyle.fontChoice
        }
    }
    internal fun dismissReturnPoint() { returnPoint=null; onReturnPoint(false) }
    internal fun returnToOrigin() {
        val origin=returnPoint?.place ?: return
        if(!loaded || disposed) return
        dismissReturnPoint()
        // EPUB offsets identify text, so a changed font/viewport cannot stale the destination.
        jumpTo(BookNotesWire.Passage(origin.chapter,origin.offset,origin.offset,"",origin.page+1,0.0))
    }
    private var pdf: PdfRenderer? = null
    internal var pdfJumpPanelOpen = false
        set(value) {
            // Return changes place synchronously before closing the panel. If a
            // render is still outstanding, it will save with the new visibility.
            if (field && !value && place.finished) library.revealPdfEnd(book.id)
            field = value
        }
    private var pdfImage: Bitmap? = null
    private var web: WebView? = null
    private var image: ImageView? = null
    private var pdfNotes: PdfNotesLayer? = null
    private var pdfHeld=false
    private val pdfHold=Runnable {
        if(android.os.Build.VERSION.SDK_INT>=35 && !dragged && !pinched && book.format=="pdf" && pdfNotes!=null) { pdfHeld=true; pdfNotes?.begin(touchX,touchY) }
    }
    internal var selectionAnchor by mutableStateOf<SelectionAnchor?>(null)
        private set
    private var pendingAction = false
    private val nativeSelecting get() = selectionMode != null || selectionAnchor != null
    private var selectionTouch = false
    private var selectionMode: ActionMode? = null
    internal var pageKeysEnabled = false
    private var noteRows: List<BookNotesWire.Entry> = emptyList()
    private var notesVisible = true
    private var loaded = false
    private var disposed = false
    private var speechPlayback: SpeechPlayback?=null
    var accessDenied = false
        private set
    private var pendingLast = false
    private var pendingFraction: Float? = null
    private var renderJob: Job? = null
    private var generation = 0
    private var pdfPageWidth=1
    private var pdfPageHeight=1
    private var touchX = 0f
    private var touchY = 0f
    private var lastY = 0f
    private var dragged = false
    private var brightnessDrag = false
    private var brightnessSwipe: BrightnessSwipe? = null
    private var pinched = false
    private var scaleValue = 1f
    private var panX = 0f
    private var panY = 0f
    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val haptics = Haptics(context) { library.feel.haptics }
    private val palette get() = PagePalette.of(style)

    // ---- page turning state ----
    private inner class Turn(val direction: Int, val interactive: Boolean, val style: TurnStyle) {
        val stoppedSpeech=speechPlayback?.takeIf { !it.following }
        val frame = TurnFrame()
        var view: PageTurnView? = null
        var released = !interactive
        var reverting = false
        var blocked = false
        var started = false
        var done = false
        var animator: ValueAnimator? = null
    }
    private var turnState: Turn? = null
    /** An underlying page change has been asked for and hasn't reported back yet. */
    private var awaiting = false
    private var awaitingSince = 0L
    /** How many pages the content underneath is ahead of where the current turn began. */
    private var moved = 0
    private var turnDrag = false
    private var velocity: VelocityTracker? = null
    private var fromBuffer: Bitmap? = null
    private var toBuffer: Bitmap? = null
    private val timeout = Runnable {
        if (awaiting && SystemClock.uptimeMillis() - awaitingSince >= 2800) { awaiting = false; moved = 0; cancelTurn() }
    }

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            if (turnDrag) { turnDrag = false; release(0f) }
            pinched = true
            scaleValue = if (book.format == "epub") style.textSp else style.pdfZoom
            return true
        }
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            scaleValue = (scaleValue * detector.scaleFactor).coerceIn(
                if (book.format == "epub") 12f else 1f, if (book.format == "epub") 48f else 4f)
            if (book.format == "pdf") { image?.scaleX = scaleValue; image?.scaleY = scaleValue }
            return true
        }
        override fun onScaleEnd(detector: ScaleGestureDetector) {
            changeStyle(if (book.format == "epub") style.copy(textSp = scaleValue) else style.copy(pdfZoom = scaleValue))
        }
    })

    init {
        setBackgroundColor(palette.paper)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        updateLanguage()
        isFocusableInTouchMode = true
        scope.launch {
            try {
                if (book.format == "epub") {
                    epub = withContext(Dispatchers.IO) { Epub.open(context, book) }
                    place = place.copy(chapter = place.chapter.coerceIn(epub!!.chapters.indices), chapters = epub!!.chapters.size)
                    createWeb()
                    loadChapter()
                } else {
                    pdf = withContext(Dispatchers.IO) {
                        val target = File(context.cacheDir, "${book.id}.pdf")
                        context.contentResolver.openInputStream(android.net.Uri.parse(book.uri))?.use { input ->
                            target.outputStream().use { input.copyTo(it) }
                        } ?: error(ui("@1 could not be opened.", book.filename))
                        PdfRenderer(ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY))
                    }
                    place = place.copy(chapter = 0, page = place.page.coerceIn(0, pdf!!.pageCount - 1),
                        pages = pdf!!.pageCount, chapters = 1)
                    image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                    addView(image, LayoutParams(-1, -1))
                    if(android.os.Build.VERSION.SDK_INT>=35) {
                        pdfNotes=PdfNotesLayer(context,pdf!!,scope) { selectionAnchor = it }
                        addView(pdfNotes,LayoutParams(-1,-1))
                    }
                    post { renderPdf() }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                accessDenied = (book.phoneDiscovered && !PhoneDiscovery.hasAccess(context)) ||
                    generateSequence<Throwable>(e) { it.cause }.any { it is SecurityException }
                onProblem(if (book.phoneDiscovered && accessDenied) ui("Allow All files access to reopen @1.", book.title)
                    else bookOpenMessage(book.format, e))
            }
        }
    }

    override fun startActionModeForChild(originalView: View, callback: ActionMode.Callback, type: Int): ActionMode? =
        super.startActionModeForChild(originalView, if(book.format=="epub") selectionCallback(callback) else callback, type)
    @Suppress("DEPRECATION")
    override fun startActionModeForChild(originalView: View, callback: ActionMode.Callback): ActionMode? =
        super.startActionModeForChild(originalView, if(book.format=="epub") selectionCallback(callback) else callback)
    // WebView still owns the Android handles, magnifier and selection lifecycle.
    // Leave its floating menu empty so only the reader's actions are drawn.
    private fun selectionCallback(callback: ActionMode.Callback) = object : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            if (!callback.onCreateActionMode(mode, menu)) return false
            selectionMode = mode
            // Chromium can replace the action mode after dragging a handle even
            // when the DOM selection hasn't changed since the last move.
            web?.evaluateJavascript("window.leaf?.reportSelection()", null)
            menu.clear()
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            callback.onPrepareActionMode(mode, menu)
            menu.clear()
            return true
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = callback.onActionItemClicked(mode, item)

        override fun onDestroyActionMode(mode: ActionMode) {
            // The DOM selection, not the lifetime of the floating toolbar, owns the anchor.
            if (mode === selectionMode) selectionMode = null
            callback.onDestroyActionMode(mode)
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            if (callback is ActionMode.Callback2) callback.onGetContentRect(mode, view, outRect)
            else super.onGetContentRect(mode, view, outRect)
        }
    }

    internal fun dismissSelection() {
        selectionAnchor = null
        if (android.os.Build.VERSION.SDK_INT >= 35) pdfNotes?.clearSelection()
        web?.evaluateJavascript("window.getSelection().removeAllRanges()", null)
        selectionMode?.finish()
    }

    internal fun selectAction(action: SelectionAction) {
        val anchor = selectionAnchor ?: return
        if (disposed || pendingAction) return
        if (book.format == "pdf") {
            if (android.os.Build.VERSION.SDK_INT >= 35) pdfNotes?.passage()?.let { performAction(action, it, anchor) }
            return
        }
        val browser = web ?: return
        val chapter = place.chapter
        pendingAction = true
        browser.evaluateJavascript("window.leaf && window.leaf.selection()") { raw ->
            pendingAction = false
            if (disposed || chapter != place.chapter || selectionAnchor != anchor) return@evaluateJavascript
            val passage = runCatching {
                val j = JSONObject(raw)
                j.put("chapter", chapter).put("percent", place.fraction.toDouble()*100)
                    .put("bookPage", pageIndex?.state?.page(chapter, j.getInt("page")-1) ?: JSONObject.NULL)
                BookNotesWire.passage(j)
            }.getOrNull()
            if (passage == null) dismissSelection() else performAction(action, passage, anchor)
        }
    }

    private fun performAction(action: SelectionAction, passage: BookNotesWire.Passage, anchor: SelectionAnchor) {
        if (action == SelectionAction.DEFINE || action == SelectionAction.SEARCH) {
            if (!context.lookup(action, passage.quote, anchor.top > .5f, onDefine)) return
        }
        dismissSelection()
        when (action) {
            SelectionAction.BLUND -> onBlund(passage.chapter, passage.start)
            SelectionAction.NARRATE -> onNarrate(passage.chapter, passage.start)
            SelectionAction.NOTE -> { web?.clearFocus(); onSelection(passage.json().toString()) }
            SelectionAction.COPY -> context.getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText(book.title, passage.quote))
            SelectionAction.DEFINE, SelectionAction.SEARCH -> Unit
        }
    }

    private fun createWeb() {
        web = publicationWeb(context, { epub }, Bridge(), finished = { view ->
            if(!disposed) view.evaluateJavascript(context.assets.open("reader.js").bufferedReader().use { it.readText() }) { applyWebStyle() }
        }, failed = { if(!disposed) onProblem("${book.title}: $it") }).apply { setBackgroundColor(palette.paper) }
        addView(web, 0, LayoutParams(-1, -1))
    }

    private fun loadChapter(fraction: Float? = null) {
        val publication=epub ?: return
        val view=web ?: return
        val chapter=publication.chapters.getOrNull(place.chapter) ?: return
        loaded = false
        pendingFraction = fraction
        view.loadUrl("https://leaf.local/" + chapter.path.split('/').joinToString("/") { android.net.Uri.encode(it) })
    }

    private fun configurePages() {
        if(book.format!="epub" || epub==null || disposed || width<1 || height<1) return
        if(pageIndex==null) pageIndex=EpubPageIndex(context,this,book,epub!!,scope) { pages ->
            if(loaded) {
                place=place.copy(bookPage=pages.page(place.chapter,place.page),bookPages=pages.total)
                library.savePlace(book.id,place); onPlace(place)
            }
            onBookPages()
        }
        pageIndex!!.notes(noteRows)
        pageIndex!!.configure(width,height,style,style.textSp*resources.displayMetrics.scaledDensity/density)
    }
    internal fun bookPages(): BookPages = if(book.format=="pdf") BookPages(listOf(place.pages)) else pageIndex?.state ?: BookPages()
    internal fun retryBookPages() { pageIndex?.retry() }
    internal fun jumpBookPage(index: Int) {
        if(book.format=="pdf") { jumpPage(index); return }
        // A tap just inside the slider endpoint also resolves to the last
        // page. Carry that destination through the resize when Return appears.
        if (index + 1 == pageIndex?.state?.total) {
            leaveStoppedSpeech()
            jumpBySection(1f)
            return
        }
        val target=pageIndex?.state?.destination(index) ?: return
        if(target.first==place.chapter && loaded) jumpPage(target.second)
        else { pendingBookPage=target.second; jumpChapter(target.first) }
    }
    private fun applyWebStyle() {
        val cssSize = style.textSp * resources.displayMetrics.scaledDensity / density
        val colors = palette
        val json = JSONObject().put("dark", style.dark).put("ink", style.ink)
            .put("size", cssSize).put("publisher", style.publisherFont).put("font",style.readerFont)
            .put("paper", colors.css).put("text", colors.textCss)
        web?.setBackgroundColor(colors.paper)
        web?.evaluateJavascript("window.leaf && window.leaf.layout($json, ${place.offset}, $pendingLast, ${pendingFraction ?: "null"})", null)
        pendingLast = false
        pendingFraction = null
    }

    private inner class Bridge : PublicationBridge {
        @JavascriptInterface override fun selecting(value: Boolean, centerX: Float, top: Float, bottom: Float, short: Boolean) {
            post {
                if (disposed) return@post
                selectionAnchor = if (value) SelectionAnchor(centerX, top, bottom, short) else null
            }
        }
        @JavascriptInterface override fun position(raw: String) { post {
            if (disposed) return@post
            runCatching {
                val j = JSONObject(raw)
                place = place.copy(offset = j.getInt("offset"), page = j.getInt("page"), pages = j.getInt("pages"), started = true)
                val counted=pageIndex?.state
                place=place.copy(bookPage=counted?.page(place.chapter,place.page),bookPages=counted?.total)
                library.savePlace(book.id, place)
                onPlace(place)
            }
        } }
        @JavascriptInterface override fun ready() { post {
            if (disposed) return@post
            loaded = true
            if(applySpeech()) return@post
            configurePages()
            pendingBookPage?.let { index -> pendingBookPage=null; web?.evaluateJavascript("window.leaf.jump($index)",null) }
            paintNotes()
            underlyingReady()
            onLoaded()
        } }
        @JavascriptInterface override fun boundary(direction: Int) { post {
            if (disposed) return@post
            val next = place.chapter + direction
            if (next in epub!!.chapters.indices) {
                place = place.copy(chapter = next, offset = 0)
                pendingLast = direction < 0
                loadChapter()
            } else {
                // End (or start) of the book: nothing changed underneath.
                awaiting = false; moved -= direction
                endOfBook(direction)
            }
        } }
    }

    fun changeStyle(newStyle: ReadingStyle) {
        val previous = style
        style = newStyle.normalized()
        if(book.format=="epub" && (previous.textSp!=style.textSp || previous.fontChoice!=style.fontChoice)) configurePages()
        library.saveStyle(book.id, style)
        if (style.brightness != previous.brightness) PhoneBrightness.apply(context, style.brightness)
        onStyle(style)
        setBackgroundColor(palette.paper)
        if (book.format == "epub") {
            if (style.copy(brightness = previous.brightness) != previous) applyWebStyle()
        } else {
            applyPdfColors()
            image?.scaleX = style.pdfZoom; image?.scaleY = style.pdfZoom
            if (style.pdfZoom == 1f) { panX = 0f; panY = 0f; image?.translationX = 0f; image?.translationY = 0f }
            if (previous.pdfZoom != style.pdfZoom) renderPdf()
        }
    }

    internal fun showNotes(rows: List<BookNotesWire.Entry>, visible: Boolean) { noteRows=rows; notesVisible=visible; pageIndex?.notes(rows); paintNotes(); if(android.os.Build.VERSION.SDK_INT>=35) pdfNotes?.notes(rows,visible) }
    private fun paintNotes() {
        val rows=noteRows.filter { it.passage?.chapter==place.chapter }
        web?.evaluateJavascript("window.leaf && window.leaf.notes(${BookNotesWire.encode(rows)},$notesVisible)",null)
    }
    internal fun jumpTo(passage: BookNotesWire.Passage) {
        leaveStoppedSpeech()
        dismissSelection(); cancelTurn(); awaiting=false; moved=0
        if(book.format=="pdf") { jumpPdf(passage.page-1); return }
        if(passage.chapter !in (epub?.chapters?.indices ?: IntRange.EMPTY)) return
        val sameChapter = passage.chapter == place.chapter && loaded
        // The return strip can disappear and resize the page before the JS bridge reports back.
        place = place.copy(chapter = passage.chapter, offset = passage.start)
        if (sameChapter) web?.evaluateJavascript("window.leaf.jumpOffset(${passage.start})",null)
        else { pendingLast=false; loadChapter() }
    }
    internal fun speechStart() = SpeechCursor(if(book.format=="pdf") place.page else place.chapter,if(book.format=="pdf") 0 else place.offset)
    internal fun speechSource(): SpeechSource {
        return speechSourceFactory()()
    }
    internal fun speechSourceFactory(): ()->SpeechSource {
        check(loaded && !disposed) { "Wait for this book page to finish opening, then try again.".ui() }
        val appContext=context.applicationContext
        val publication=epub
        val pdfFile=File(appContext.cacheDir,"${book.id}.pdf")
        return if(book.format=="epub") ({ EpubSpeechSource(appContext,checkNotNull(publication),FrameLayout(appContext)) })
        else ({ PdfSpeechSource(pdfFile) })
    }
    internal fun followSpeech(playback: SpeechPlayback?) {
        if(disposed) return
        speechPlayback=playback
        if(playback==null) {
            web?.evaluateJavascript("window.leaf && window.leaf.followNarration(null)",null)
            if(android.os.Build.VERSION.SDK_INT>=35) pdfNotes?.followSpeech(null)
        } else applySpeech()
    }
    /** Deliberate navigation takes over from a stopped narration bookmark. */
    private fun leaveStoppedSpeech() {
        if(speechPlayback?.following==false) { followSpeech(null); onNavigate() }
    }
    /** Progress may arrive before the asynchronous publication open or a chapter transition finishes. */
    private fun applySpeech(): Boolean {
        val playback=speechPlayback ?: return false
        if(disposed || !loaded) return false
        val cursor=playback.chunk.start
        if(book.format=="pdf") {
            if(place.page!=cursor.chapter) { jumpPdf(cursor.chapter); return true }
            if(android.os.Build.VERSION.SDK_INT>=35) pdfNotes?.followSpeech(playback)
            return false
        }
        val publication=epub ?: return false
        if(web==null || cursor.chapter !in publication.chapters.indices) return false
        if(cursor.chapter!=place.chapter) {
            cancelTurn(); awaiting=false; moved=0; place=place.copy(chapter=cursor.chapter,offset=cursor.offset); pendingLast=false; loadChapter()
            return true
        }
        val json=JSONObject().put("start",cursor.offset).put("end",playback.chunk.next.offset)
            .put("frame",playback.frame).put("frames",playback.frames).put("speed",playback.speed).put("playing",playback.playing)
        web?.evaluateJavascript("window.leaf && window.leaf.followNarration($json)",null)
        return false
    }
    fun updateLanguage() {
        contentDescription = "Book page. Tap for reading controls. Swipe left for next page, right for previous page. Pinch to resize.".ui()
    }

    fun chapterTitles(): List<String> = epub?.chapters?.map { chapter ->
        chapter.fallbackIndex?.let { ui("Section @1", it) } ?: chapter.title
    }.orEmpty()
    fun jumpChapter(index: Int) {
        if (index !in (epub?.chapters?.indices ?: IntRange.EMPTY)) return
        leaveStoppedSpeech()
        cancelTurn(); awaiting = false; moved = 0
        pendingLast = false
        place = place.copy(chapter = index, offset = 0); loadChapter()
    }
    fun jumpPage(index: Int) {
        if (book.format == "pdf") { jumpPdf(index); return }
        if (!loaded || index !in 0 until place.pages) return
        leaveStoppedSpeech()
        cancelTurn(); awaiting = false; moved = 0
        web?.evaluateJavascript("window.leaf.jump($index)", null)
    }
    /** The same section-weighted book estimate used by Place.fraction. */
    fun jumpProgress(fraction: Float) {
        if (!fraction.isFinite()) return
        leaveStoppedSpeech()
        val value = fraction.coerceIn(0f, 1f)
        if (book.format == "pdf") {
            jumpPdf(progressPageIndex(value, pdf?.pageCount ?: return))
            return
        }
        pageIndex?.state?.total?.let { total ->
            if (total == 1 && value < 1f) jumpPage(0)
            else jumpBookPage(progressPageIndex(value, total))
            return
        }
        jumpBySection(value)
    }
    private fun jumpBySection(value: Float) {
        val count = epub?.chapters?.size ?: return
        val position = value * count
        val chapter = position.toInt().coerceAtMost(count - 1)
        val within = (position - chapter).coerceIn(0f, 1f)
        cancelTurn(); awaiting = false; moved = 0; pendingLast = false
        if (chapter == place.chapter && loaded) {
            web?.evaluateJavascript("window.leaf.jumpFraction($within)", null)
        } else {
            place = place.copy(chapter = chapter, offset = 0)
            loadChapter(within)
        }
    }
    fun jumpPdf(index: Int) {
        if (index !in 0 until (pdf?.pageCount ?: 0)) return
        // applySpeech also uses this path while loading the final narrated page.
        if(speechPlayback?.chunk?.start?.chapter!=index) leaveStoppedSpeech()
        cancelTurn(); awaiting = false; moved = 0
        place = place.copy(page = index); renderPdf()
    }

    // ================= Page turning =================

    /** Turn without a finger: keys, accessibility, or a quick swipe in Instant mode. */
    fun turn(direction: Int) { beginTurn(direction, interactive = false) }

    private fun currentStyle(): TurnStyle =
        if (!ValueAnimator.areAnimatorsEnabled()) TurnStyle.INSTANT else library.feel.turn

    private fun buffer(existing: Bitmap?): Bitmap =
        existing?.takeIf { !it.isRecycled && it.width == width && it.height == height }
            ?: run { existing?.recycle(); Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }

    private fun beginTurn(direction: Int, interactive: Boolean): Boolean {
        if (!loaded || width < 1 || height < 1) return false
        val running = turnState
        if (running != null) {
            // Quick readers: a page still settling is simply finished, so the next can begin.
            if (awaiting || running.reverting || !running.released) return false
            finishTurn()
        }
        if (awaiting) return false
        val turnStyle = currentStyle()
        val outside = book.format == "pdf" && place.page + direction !in 0 until (pdf?.pageCount ?: 0)
        if (outside && !interactive) { haptics.play(this, Haptics.Kind.BUMP); return false }
        val t = Turn(direction, interactive, turnStyle)
        turnState = t
        if (turnStyle != TurnStyle.INSTANT) {
            val from = buffer(fromBuffer).also { fromBuffer = it }
            draw(Canvas(from))
            val colors = palette
            val f = t.frame
            f.style = turnStyle; f.direction = direction; f.from = from; f.to = null; f.liveNew = false
            f.paper = colors.paper; f.back = colors.back; f.dark = style.dark; f.density = density
            f.topCorner = interactive && touchY < height * .3f; f.progress = 0f; f.bend = 0f
            t.view = PageTurnView(context, t.frame).also { addView(it, LayoutParams(-1, -1)) }
        }
        if (outside) { t.blocked = true; haptics.play(this, Haptics.Kind.BUMP); return true }
        if (!interactive) haptics.play(this, Haptics.Kind.TURN)
        if(t.stoppedSpeech!=null) followSpeech(null)
        request(direction)
        if (!interactive && turnStyle != TurnStyle.INSTANT) {
            // Give the new page a moment to be ready so the turn reveals it; never wait long.
            postDelayed({ if (turnState === t && !t.started) startCompletion(t) }, 140)
        }
        return true
    }

    private fun request(direction: Int) {
        awaiting = true; awaitingSince = SystemClock.uptimeMillis(); moved += direction
        removeCallbacks(timeout); postDelayed(timeout, 3000)
        if (book.format == "epub") web?.evaluateJavascript("window.leaf.turn($direction)", null)
        else { place = place.copy(page = place.page + direction); renderPdf() }
    }

    /** The content underneath reported a finished page change (or ordinary layout). */
    private fun underlyingReady() {
        if (!awaiting) return
        awaiting = false
        removeCallbacks(timeout)
        val t = turnState ?: return
        if (t.reverting) { continueRevert(); return }
        if (t.style == TurnStyle.INSTANT) { finishTurn(); return }
        t.frame.liveNew = true
        t.view?.invalidate()
        if (t.direction < 0) captureArriving(t)
        if (!t.interactive && !t.started) startCompletion(t)
        else if (t.done) finishTurn()
    }

    private fun endOfBook(direction: Int) {
        announceForAccessibility(if (direction > 0) "End of book".ui() else "Beginning of book".ui())
        haptics.play(this, Haptics.Kind.BUMP)
        val t = turnState ?: return
        t.blocked = true
        if (t.style == TurnStyle.INSTANT || !t.interactive) finishTurn()
        else if (t.released) startRevert(t)
    }

    /** A backward turn shows the arriving sheet moving, so it needs a picture of it. */
    private fun captureArriving(t: Turn) {
        if (t.style == TurnStyle.INSTANT) return
        postOnAnimation { postOnAnimation {
            if (turnState !== t || t.reverting || disposed || width < 1) return@postOnAnimation
            val view = t.view ?: return@postOnAnimation
            val target = buffer(toBuffer).also { toBuffer = it }
            view.visibility = INVISIBLE
            draw(Canvas(target))
            view.visibility = VISIBLE
            t.frame.to = target
            view.invalidate()
        } }
    }

    private fun dragTo(distance: Float, vertical: Float) {
        val t = turnState ?: return
        if (t.released) return
        val span = width * if (t.style == TurnStyle.SLIDE) 1f else .82f
        val raw = (distance / span).coerceAtLeast(0f)
        t.frame.progress = if (t.blocked) .05f * (1 - exp(-raw * 5)) else min(raw, 1f)
        t.frame.bend = vertical
        t.view?.invalidate()
    }

    /** Finger lifted. [toward] is the finger speed in px/s in the turning direction. */
    private fun release(toward: Float) {
        val t = turnState ?: return
        if (t.released) return
        t.released = true
        val p = t.frame.progress
        val fast = 320 * density
        val commit = !t.blocked && ((p > .45f && toward > -fast) || (toward > fast && p > .015f))
        if (commit) { haptics.play(this, Haptics.Kind.TURN); startCompletion(t) } else startRevert(t)
    }

    private fun startCompletion(t: Turn) {
        if (t.started || turnState !== t) return
        t.started = true
        val start = t.frame.progress
        val bend = t.frame.bend
        val full = library.feel.turnMillis
        t.animator = ValueAnimator.ofFloat(start, 1f).apply {
            duration = (full * (.28f + .72f * (1 - start))).toLong().coerceAtLeast(70)
            // A released page carries the finger's momentum and settles; an untouched one lifts, then glides.
            interpolator = if (t.interactive) DecelerateInterpolator(1.5f) else PathInterpolator(.45f, .05f, .2f, 1f)
            addUpdateListener { t.frame.progress = it.animatedValue as Float; t.frame.bend = bend * (1 - it.animatedFraction); t.view?.invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    t.done = true
                    if (turnState === t && !awaiting) finishTurn()
                }
            })
            start()
        }
    }

    private fun startRevert(t: Turn) {
        if (turnState !== t) return
        t.reverting = true; t.started = true
        t.animator?.removeAllListeners(); t.animator?.cancel()
        val start = t.frame.progress
        val bend = t.frame.bend
        t.animator = ValueAnimator.ofFloat(start, 0f).apply {
            duration = (library.feel.turnMillis * (.25f + .6f * start)).toLong().coerceAtLeast(90)
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { t.frame.progress = it.animatedValue as Float; t.frame.bend = bend * (1 - it.animatedFraction); t.view?.invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { t.done = true; continueRevert() }
            })
            start()
        }
    }

    /** After a cancelled turn, put the content underneath back where it was, hidden under the old page. */
    private fun continueRevert() {
        val t = turnState ?: return
        if (!t.done || awaiting) return
        if (moved != 0) { request(-moved); return }
        finishTurn()
    }

    private fun finishTurn() {
        val t = turnState ?: return
        t.animator?.removeAllListeners(); t.animator?.cancel()
        t.view?.let { removeView(it) }
        t.frame.from = null; t.frame.to = null
        turnState = null
        t.stoppedSpeech?.let { previous ->
            if(speechPlayback==null) {
                if(t.reverting || t.blocked || moved==0) followSpeech(previous) else onNavigate()
            }
        }
        if (!awaiting) moved = 0
    }

    private fun cancelTurn() { finishTurn() }

    // ================= PDF =================

    private fun renderPdf() {
        if (width < 1 || height < 1 || pdf == null) return
        renderJob?.cancel()
        val renderer = pdf!!
        val number = place.page
        val request = ++generation
        val targetWidth = (width * style.pdfZoom).toInt().coerceAtMost(2800)
        renderJob = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    synchronized(renderer) {
                        renderer.openPage(number).use { page ->
                            pdfPageWidth=page.width; pdfPageHeight=page.height
                            val targetHeight = (targetWidth.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                            val ratio = min(1f, sqrt(10_000_000f / (targetWidth.toLong() * targetHeight)))
                            Bitmap.createBitmap((targetWidth * ratio).toInt().coerceAtLeast(1),
                                (targetHeight * ratio).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(Color.WHITE); page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                }
                if (disposed || generation != request) { result.recycle(); return@launch }
                val old = pdfImage
                pdfImage = result; image?.setImageBitmap(result); old?.recycle()
                if(android.os.Build.VERSION.SDK_INT>=35) {
                    pdfNotes?.updatePage(number,renderer.pageCount,pdfPageWidth,pdfPageHeight)
                    pdfNotes?.transform(style.pdfZoom,panX,panY); pdfNotes?.notes(noteRows,notesVisible)
                }
                applyPdfColors()
                image?.scaleX = style.pdfZoom; image?.scaleY = style.pdfZoom
                loaded = true
                if(applySpeech()) return@launch
                place = place.copy(started = true)
                library.savePlace(book.id, place, previewPdfEnd = pdfJumpPanelOpen)
                onPlace(place); onLoaded(); underlyingReady()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { awaiting = false; moved = 0; cancelTurn(); onProblem("${book.title}: ${e.message ?: "Could not render this PDF page.".ui()}") }
        }
    }

    /** Map the page's black→white onto this theme's ink→paper (which inverts in dark mode). */
    private fun applyPdfColors() {
        val colors = palette
        fun row(channel: (Int) -> Int, index: Int): FloatArray {
            val t = channel(colors.text).toFloat(); val p = channel(colors.paper).toFloat()
            return FloatArray(5).also { it[index] = (p - t) / 255f; it[4] = t }
        }
        val r = row({ Color.red(it) }, 0); val g = row({ Color.green(it) }, 1); val b = row({ Color.blue(it) }, 2)
        image?.colorFilter = ColorMatrixColorFilter(r + g + b + floatArrayOf(0f, 0f, 0f, 1f, 0f))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == oldw && h == oldh) return
        cancelTurn()
        if (book.format == "epub" && loaded) post { applyWebStyle() }
        if (pdf != null) post { renderPdf() }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if(android.os.Build.VERSION.SDK_INT>=35 && pdfNotes?.selecting==true) {
            pdfHeld = true
            return pdfNotes!!.touch(event)
        }
        if (pdfHeld && event.actionMasked != MotionEvent.ACTION_DOWN) return true
        if (event.actionMasked == MotionEvent.ACTION_DOWN) selectionTouch = nativeSelecting
        if (nativeSelecting || selectionTouch) return super.dispatchTouchEvent(event)
        scaleDetector.onTouchEvent(event)
        if(event.actionMasked==MotionEvent.ACTION_POINTER_DOWN) {
            brightnessSwipe = null
            removeCallbacks(pdfHold)
            if(book.format=="epub") { val cancel=MotionEvent.obtain(event); cancel.action=MotionEvent.ACTION_CANCEL; super.dispatchTouchEvent(cancel); cancel.recycle() }
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchX = event.x; touchY = event.y; lastY = event.y
                brightnessSwipe = BrightnessSwipe(event.y, event.eventTime, height, style.brightness)
                pdfHeld=false
                if(book.format=="pdf") postDelayed(pdfHold,ViewConfiguration.getLongPressTimeout().toLong())
                dragged = false; pinched = false; brightnessDrag = false; turnDrag = false
                velocity?.recycle(); velocity = VelocityTracker.obtain().also { it.addMovement(event) }
                if(book.format=="epub") super.dispatchTouchEvent(event)
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event)
                if (pinched || event.pointerCount > 1) { removeCallbacks(pdfHold); return true }
                sampleBrightness(event)
                val dx = event.x - touchX; val dy = event.y - touchY
                if (!dragged && hypot(dx, dy) > slop) {
                    dragged = true
                    removeCallbacks(pdfHold)
                    if(book.format=="epub") { val cancel=MotionEvent.obtain(event); cancel.action=MotionEvent.ACTION_CANCEL; super.dispatchTouchEvent(cancel); cancel.recycle() }
                    brightnessDrag = touchX < width / 3f && abs(dy) > abs(dx)
                    val zoomed = book.format == "pdf" && style.pdfZoom > 1.01f
                    if (!brightnessDrag && !zoomed && abs(dx) > abs(dy) && currentStyle() != TurnStyle.INSTANT)
                        turnDrag = beginTurn(if (dx < 0) 1 else -1, interactive = true)
                }
                if (turnDrag) {
                    val t = turnState
                    if (t == null || t.released) turnDrag = false
                    else dragTo(-dx * t.direction, dy)
                } else if (brightnessDrag) {
                    brightnessSwipe?.let { changeStyle(style.copy(brightness = it.brightness)) }
                } else if (dragged && book.format == "pdf" && style.pdfZoom > 1.01f) {
                    val maxX = width * (style.pdfZoom - 1f) / 2
                    val maxY = height * (style.pdfZoom - 1f) / 2
                    panX = (panX + event.x - touchX).coerceIn(-maxX, maxX)
                    panY = (panY + event.y - lastY).coerceIn(-maxY, maxY)
                    image?.translationX = panX; image?.translationY = panY
                    if(android.os.Build.VERSION.SDK_INT>=35) pdfNotes?.transform(style.pdfZoom,panX,panY)
                    touchX = event.x
                }
                lastY = event.y
            }
            MotionEvent.ACTION_UP -> {
                // Keep the reading surface in the key dispatch path after a touch turn.
                if (dragged && canUsePageKeys() && !hasFocus()) requestFocus()
                if (brightnessDrag && !pinched) {
                    sampleBrightness(event)
                    brightnessSwipe?.let { changeStyle(style.copy(brightness = it.brightness)) }
                }
                brightnessSwipe = null
                removeCallbacks(pdfHold)
                if(pdfHeld) return true
                velocity?.addMovement(event)
                if (turnDrag) {
                    turnDrag = false
                    val t = turnState
                    val vx = velocity?.let { it.computeCurrentVelocity(1000); it.xVelocity } ?: 0f
                    if (t != null) release(-vx * t.direction)
                    return true
                }
                if (pinched || brightnessDrag) return true
                val dx = event.x - touchX; val dy = event.y - touchY
                if (!dragged) {
                    performClick()
                    if(book.format=="epub") {
                        super.dispatchTouchEvent(event)
                        val x=event.x/density; val y=event.y/density
                        web?.evaluateJavascript("window.getSelection()?.isCollapsed === false ? '__selection__' : (window.leaf && window.leaf.hit($x,$y))") { result ->
                            val id=runCatching { org.json.JSONTokener(result).nextValue() as? String }.getOrNull()
                            if(id=="__selection__") return@evaluateJavascript
                            if(id != null) onComment(id) else onTap(x,y)
                        }
                    } else {
                        val hit=if(android.os.Build.VERSION.SDK_INT>=35) pdfNotes?.hit(event.x,event.y) else null
                        if(hit!=null) onComment(hit) else onTap(event.x/density,event.y/density)
                    }
                }
                else if (abs(dx) > 48 * density && abs(dx) > abs(dy) * 1.3f) turn(if (dx < 0) 1 else -1)
            }
            MotionEvent.ACTION_CANCEL -> {
                brightnessSwipe = null
                if (turnDrag) { turnDrag = false; release(0f) }
            }
        }
        return true
    }

    private fun sampleBrightness(event: MotionEvent) {
        // Batched movements retain their own timing instead of becoming one fast jump.
        for (i in 0 until event.historySize)
            brightnessSwipe?.sample(event.getHistoricalY(i), event.getHistoricalEventTime(i))
        brightnessSwipe?.sample(event.y, event.eventTime)
    }

    override fun performClick(): Boolean { super.performClick(); return true }
    private fun canUsePageKeys() = pageKeysEnabled && loaded && !disposed && !nativeSelecting &&
        web?.onCheckIsTextEditor() != true

    // Android can consume the first navigation key to leave touch mode. Handle plain page
    // keys on the focused book before that transition, never on a field or control panel.
    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
        if ((event.keyCode == KeyEvent.KEYCODE_PAGE_UP || event.keyCode == KeyEvent.KEYCODE_PAGE_DOWN) &&
            event.hasNoModifiers() && canUsePageKeys()) {
            if (event.action == KeyEvent.ACTION_DOWN) turn(if (event.keyCode == KeyEvent.KEYCODE_PAGE_DOWN) 1 else -1)
            return true
        }
        return super.dispatchKeyEventPreIme(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (selectionAnchor != null) {
            if (keyCode == KeyEvent.KEYCODE_ESCAPE) { dismissSelection(); return true }
            return super.onKeyDown(keyCode, event)
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_PAGE_UP ->
                if (canUsePageKeys() && event?.hasNoModifiers() != false) { turn(if (keyCode == KeyEvent.KEYCODE_PAGE_DOWN) 1 else -1); true }
                else super.onKeyDown(keyCode, event)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_SPACE -> { turn(1); true }
            KeyEvent.KEYCODE_DPAD_LEFT -> { turn(-1); true }
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> { onTap(width / density / 2, height / density / 2); true }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    fun dispose() {
        disposed = true; pageIndex?.dispose(); job.cancel(); cancelTurn(); removeCallbacks(timeout); removeCallbacks(pdfHold)
        velocity?.recycle(); velocity = null
        web?.removeJavascriptInterface("LeafBridge"); web?.stopLoading(); web?.destroy(); web = null
        val renderer = pdf; pdf = null
        if (renderer != null) CoroutineScope(Dispatchers.IO).launch { synchronized(renderer) { renderer.close() } }
        image?.setImageDrawable(null); pdfImage?.recycle(); pdfImage = null
        fromBuffer?.recycle(); fromBuffer = null; toBuffer?.recycle(); toBuffer = null
    }
}

package dev.kalle.leaf

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.view.*
import android.webkit.*
import android.widget.FrameLayout
import android.widget.ImageView
import android.animation.ValueAnimator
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
    private val onLoaded: () -> Unit) : FrameLayout(context) {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Main.immediate)
    private var style = library.style(book.id)
    private var place = library.place(book.id)
    private var epub: Epub? = null
    private var pdf: PdfRenderer? = null
    private var pdfImage: Bitmap? = null
    private var web: WebView? = null
    private var image: ImageView? = null
    private var loaded = false
    private var disposed = false
    var accessDenied = false
        private set
    private var pendingLast = false
    private var animation: PageCurl? = null
    private var renderJob: Job? = null
    private var generation = 0
    private var turning = false
    private var touchX = 0f
    private var touchY = 0f
    private var lastY = 0f
    private var dragged = false
    private var brightnessDrag = false
    private var pinched = false
    private var scaleValue = 1f
    private var panX = 0f
    private var panY = 0f
    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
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
        setBackgroundColor(if (style.dark) Color.BLACK else Color.WHITE)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "Book page. Tap for reading controls. Swipe left for next page, right for previous page. Pinch to resize."
        isFocusable = true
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
                        } ?: error("${book.filename} could not be opened.")
                        PdfRenderer(ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY))
                    }
                    place = place.copy(chapter = 0, page = place.page.coerceIn(0, pdf!!.pageCount - 1),
                        pages = pdf!!.pageCount, chapters = 1)
                    image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                    addView(image, LayoutParams(-1, -1))
                    post { renderPdf() }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                accessDenied = (book.phoneDiscovered && !PhoneDiscovery.hasAccess(context)) ||
                    generateSequence<Throwable>(e) { it.cause }.any { it is SecurityException }
                onProblem(if (book.phoneDiscovered && accessDenied) "Allow All files access to reopen ${book.title}."
                    else e.message ?: "This book could not be opened.")
            }
        }
    }

    private fun createWeb() {
        web = WebView(context).apply {
            setBackgroundColor(if (style.dark) Color.BLACK else Color.WHITE)
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.domStorageEnabled = false
            settings.blockNetworkLoads = true
            settings.textZoom = 100
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addJavascriptInterface(Bridge(), "LeafBridge")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val publication = epub ?: return blocked()
                    if (request.url.host != "leaf.local") return blocked()
                    return runCatching {
                        val file = Epub.safeFile(publication.directory, request.url.path.orEmpty().removePrefix("/"))
                        val extension = file.extension.lowercase()
                        val html = extension in listOf("html", "xhtml", "htm")
                        val mime = if (html) "text/html" else when (extension) {
                            "css" -> "text/css"; "svg" -> "image/svg+xml"; "woff" -> "font/woff"
                            "woff2" -> "font/woff2"; "otf" -> "font/otf"; "ttf" -> "font/ttf"
                            else -> URLConnection.guessContentTypeFromName(file.name) ?: "application/octet-stream"
                        }
                        WebResourceResponse(mime, if (html || extension == "css") "UTF-8" else null, 200, "OK",
                            mapOf("Content-Security-Policy" to "default-src 'none'; script-src 'none'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self' data:; object-src 'none'; base-uri 'none'; frame-src 'none'"), file.inputStream())
                    }.getOrElse { blocked() }
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (disposed) return
                    view.evaluateJavascript(context.assets.open("reader.js").bufferedReader().use { it.readText() }) {
                        applyWebStyle()
                    }
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) onProblem("${book.title}: ${error.description}")
                }
            }
        }
        addView(web, LayoutParams(-1, -1))
    }

    private fun blocked() = WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun loadChapter() {
        loaded = false
        val chapter = epub!!.chapters[place.chapter]
        web!!.loadUrl("https://leaf.local/" + chapter.path.split('/').joinToString("/") { android.net.Uri.encode(it) })
    }

    private fun applyWebStyle() {
        val cssSize = style.textSp * resources.displayMetrics.scaledDensity / density
        val json = JSONObject().put("dark", style.dark).put("ink", style.ink)
            .put("size", cssSize).put("publisher", style.publisherFont)
        web?.setBackgroundColor(if (style.dark) Color.BLACK else Color.WHITE)
        web?.evaluateJavascript("window.leaf && window.leaf.layout($json, ${place.offset}, $pendingLast)", null)
        pendingLast = false
    }

    private inner class Bridge {
        @JavascriptInterface fun position(raw: String) { post {
            if (disposed) return@post
            runCatching {
                val j = JSONObject(raw)
                place = place.copy(offset = j.getInt("offset"), page = j.getInt("page"), pages = j.getInt("pages"), started = true)
                library.savePlace(book.id, place)
                onPlace(place)
            }
        } }
        @JavascriptInterface fun ready() { post {
            if (disposed) return@post
            loaded = true
            animateTurn()
            onLoaded()
        } }
        @JavascriptInterface fun boundary(direction: Int) { post {
            if (disposed) return@post
            val next = place.chapter + direction
            if (next in epub!!.chapters.indices) {
                place = place.copy(chapter = next, offset = 0)
                pendingLast = direction < 0
                loadChapter()
            } else { cancelTurn(); announceForAccessibility(if (direction > 0) "End of book" else "Beginning of book") }
        } }
    }

    fun changeStyle(newStyle: ReadingStyle) {
        val previous = style
        style = newStyle.normalized()
        library.saveStyle(book.id, style)
        onStyle(style)
        setBackgroundColor(if (style.dark) Color.BLACK else Color.WHITE)
        if (book.format == "epub") {
            if (style.copy(brightness = previous.brightness) != previous) applyWebStyle()
        } else {
            applyPdfColors()
            image?.scaleX = style.pdfZoom; image?.scaleY = style.pdfZoom
            if (style.pdfZoom == 1f) { panX = 0f; panY = 0f; image?.translationX = 0f; image?.translationY = 0f }
            if (previous.pdfZoom != style.pdfZoom) renderPdf()
        }
    }

    fun chapterTitles(): List<String> = epub?.chapters?.map { it.title }.orEmpty()
    fun jumpChapter(index: Int) {
        if (index !in (epub?.chapters?.indices ?: IntRange.EMPTY)) return
        cancelTurn(); place = place.copy(chapter = index, offset = 0); loadChapter()
    }
    fun jumpPdf(index: Int) {
        if (index !in 0 until (pdf?.pageCount ?: 0)) return
        place = place.copy(page = index); renderPdf()
    }

    fun turn(direction: Int) {
        if (!loaded || turning || width < 1 || height < 1) return
        if (book.format == "pdf" && place.page + direction !in 0 until (pdf?.pageCount ?: 0)) return
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        animation = PageCurl(context, bitmap, direction, style.dark)
        addView(animation, LayoutParams(-1, -1))
        turning = true
        if (book.format == "epub") web?.evaluateJavascript("window.leaf.turn($direction)", null)
        else { place = place.copy(page = place.page + direction); renderPdf() }
        // If a malformed publication fails to report readiness, never strand a frozen overlay.
        postDelayed({ if (turning) cancelTurn() }, 3000)
    }

    private fun animateTurn() {
        val overlay = animation ?: return
        overlay.start { if (animation === overlay) cancelTurn() }
    }
    private fun cancelTurn() {
        animation?.let { it.stop(); removeView(it) }
        animation = null; turning = false
    }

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
                applyPdfColors()
                image?.scaleX = style.pdfZoom; image?.scaleY = style.pdfZoom
                loaded = true
                place = place.copy(started = true)
                library.savePlace(book.id, place); onPlace(place); onLoaded(); animateTurn()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { cancelTurn(); onProblem("${book.title}: ${e.message ?: "Could not render this PDF page."}") }
        }
    }

    private fun applyPdfColors() {
        val i = style.ink
        val matrix = if (style.dark) floatArrayOf(-i,0f,0f,0f,255*i, 0f,-i,0f,0f,255*i,
            0f,0f,-i,0f,255*i, 0f,0f,0f,1f,0f)
        else floatArrayOf(i,0f,0f,0f,255*(1-i), 0f,i,0f,0f,255*(1-i),
            0f,0f,i,0f,255*(1-i), 0f,0f,0f,1f,0f)
        image?.colorFilter = ColorMatrixColorFilter(matrix)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == oldw && h == oldh) return
        cancelTurn()
        if (book.format == "epub" && loaded) post { applyWebStyle() }
        if (pdf != null) post { renderPdf() }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchX = event.x; touchY = event.y; lastY = event.y
                dragged = false; pinched = false; brightnessDrag = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (pinched || event.pointerCount > 1) return true
                val dx = event.x - touchX; val dy = event.y - touchY
                if (!dragged && hypot(dx, dy) > slop) {
                    dragged = true
                    brightnessDrag = touchX < 40 * density && abs(dy) > abs(dx)
                }
                if (brightnessDrag) changeStyle(style.copy(brightness = style.brightness + (lastY - event.y) / (height * .8f)))
                else if (dragged && book.format == "pdf" && style.pdfZoom > 1.01f) {
                    val maxX = width * (style.pdfZoom - 1f) / 2
                    val maxY = height * (style.pdfZoom - 1f) / 2
                    panX = (panX + event.x - touchX).coerceIn(-maxX, maxX)
                    panY = (panY + event.y - lastY).coerceIn(-maxY, maxY)
                    image?.translationX = panX; image?.translationY = panY
                    touchX = event.x
                }
                lastY = event.y
            }
            MotionEvent.ACTION_UP -> {
                if (pinched || brightnessDrag) return true
                val dx = event.x - touchX; val dy = event.y - touchY
                if (!dragged) { performClick(); onTap(event.x / density, event.y / density) }
                else if (abs(dx) > 48 * density && abs(dx) > abs(dy) * 1.3f) turn(if (dx < 0) 1 else -1)
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_SPACE -> { turn(1); true }
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_PAGE_UP -> { turn(-1); true }
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> { onTap(width / density / 2, height / density / 2); true }
        else -> super.onKeyDown(keyCode, event)
    }

    fun dispose() {
        disposed = true; job.cancel(); cancelTurn()
        web?.removeJavascriptInterface("LeafBridge"); web?.stopLoading(); web?.destroy(); web = null
        val renderer = pdf; pdf = null
        if (renderer != null) CoroutineScope(Dispatchers.IO).launch { synchronized(renderer) { renderer.close() } }
        image?.setImageDrawable(null); pdfImage?.recycle(); pdfImage = null
    }
}

/** A folded sheet reveals the next page without scrolling either document. */
private class PageCurl(context: Context, private val page: Bitmap, val direction: Int, val dark: Boolean) : View(context) {
    private var progress = 0f
    private var animator: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun start(done: () -> Unit) {
        if (animator != null) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 330
            interpolator = android.view.animation.DecelerateInterpolator(1.4f)
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { done() }
            })
            start()
        }
    }
    fun stop() { animator?.removeAllListeners(); animator?.cancel(); if (!page.isRecycled) page.recycle() }
    override fun onDraw(canvas: Canvas) {
        if (page.isRecycled) return
        val w = width.toFloat(); val h = height.toFloat()
        canvas.save()
        if (direction < 0) canvas.scale(-1f, 1f, w / 2, h / 2)
        val edge = w * (1 - progress * 1.2f)
        val fold = w * .22f * sin(progress * Math.PI).toFloat()
        val path = Path().apply { moveTo(0f, 0f); lineTo(edge, 0f); lineTo(edge - fold * .4f, h); lineTo(0f, h); close() }
        canvas.save(); canvas.clipPath(path)
        if (direction < 0) { canvas.scale(-1f, 1f, w / 2, h / 2) }
        canvas.drawBitmap(page, 0f, 0f, null); canvas.restore()
        if (fold > 1) {
            paint.shader = LinearGradient(edge - fold, 0f, edge + 28, 0f,
                intArrayOf(Color.TRANSPARENT, if (dark) 0xFF252525.toInt() else 0xFFE1DED6.toInt(), 0x66000000, Color.TRANSPARENT),
                floatArrayOf(0f, .55f, .82f, 1f), Shader.TileMode.CLAMP)
            val flap = Path().apply { moveTo(edge - fold, 0f); lineTo(edge, 0f); lineTo(edge - fold * .4f, h); lineTo(edge - fold * 1.2f, h); close() }
            canvas.drawPath(flap, paint)
            paint.shader = null
        }
        canvas.restore()
    }
}

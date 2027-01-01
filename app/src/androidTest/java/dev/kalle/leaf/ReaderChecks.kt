package dev.kalle.leaf

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Bounded integration checks against Android's actual document provider, WebView and PDF renderer. */
class ReaderChecks : Instrumentation() {
    private var recovery=false
    private var audio=false
    private var nativeAudio=false
    private var audioPlayback=false
    private var audioBuffer=false
    private var blund=false
    private var passed = 0
    private var preview = false
    private var collection = false
    private var phone = false
    private var gallery = false
    private var shelves = false
    private var shelfPreview = false
    private var settings = false
    private var settingsBrightness = false
    private var wholeBookPages = false
    private var prioryPages = false
    private var bookNotesGallery = false
    private var wordActions = false
    private var pdfBookNotes = false
    private var bookNotes = false
    private var booksLink = false
    private var contents = false
    private var controls = false
    private var strictContinuity = false
    override fun onCreate(arguments: Bundle?) {
        recovery=arguments?.getString("recovery")=="true"
        blund=arguments?.getString("blund")=="true"
        audioBuffer=arguments?.getString("audioBuffer")=="true"
        audioPlayback=arguments?.getString("audioPlayback")=="true"
        strictContinuity=arguments?.getString("strictContinuity")=="true"
        audio=arguments?.getString("audiobook")=="true"
        nativeAudio=arguments?.getString("nativeAudio")=="true"
        wholeBookPages = arguments?.getString("wholeBookPages") == "true"
        prioryPages = arguments?.getString("prioryPages") == "true"
        bookNotesGallery = arguments?.getString("bookNotesGallery") == "true"
        wordActions = arguments?.getString("wordActions") == "true"
        pdfBookNotes = arguments?.getString("pdfBookNotes") == "true"
        bookNotes = arguments?.getString("bookNotes") == "true"
        controls = arguments?.getString("controls") == "true"
        contents = arguments?.getString("contents") == "true"
        booksLink = arguments?.getString("booksLink") == "true"
        settings = arguments?.getString("settings") == "true"
        settingsBrightness = arguments?.getString("settings") == "brightness"
        shelfPreview = arguments?.getString("shelfView") == "true"
        shelves = arguments?.getString("shelves") == "true"
        gallery = arguments?.getString("gallery") == "true"
        preview = arguments?.getString("preview") == "true"
        collection = arguments?.getString("collection") == "true"
        phone = arguments?.getString("phone") == "true"
        super.onCreate(arguments); start()
    }
    override fun onStart() {
        try {
            runChecks()
            finish(Activity.RESULT_OK, Bundle().apply { putString("stream", "\n$passed reader checks passed.\n") })
        } catch (e: Throwable) {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("stream", "\nFAILED after $passed checks: ${e.stackTraceToString()}\n") })
        }
    }
    private fun check(name: String, condition: Boolean) {
        if (!condition) error(name)
        passed++
        sendStatus(0, Bundle().apply { putString("stream", "PASS $name\n") })
    }
    private fun await(name: String, timeout: Long = 15000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeout
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        error("Timed out: $name")
    }
    private fun launch(): MainActivity = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    private fun surface(activity: MainActivity): ReaderSurface? {
        fun find(v: View): ReaderSurface? {
            if (v is ReaderSurface) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }
            return null
        }
        var result: ReaderSurface? = null
        runOnMainSync { result = find(activity.window.decorView) }
        return result
    }
    private fun js(reader: ReaderSurface, script: String): String {
        val done = CountDownLatch(1); var result = "null"
        runOnMainSync {
            (reader.getChildAt(0) as WebView).evaluateJavascript(script) { result = it; done.countDown() }
        }
        require(done.await(6, TimeUnit.SECONDS)) { "WebView did not respond" }
        return result
    }
    private fun snapshot(reader: ReaderSurface): JSONObject = JSONObject(js(reader, "window.leaf.snapshot()"))
    private fun screenshot(name: String) {
        val directory = File(targetContext.getExternalFilesDir(null), "verification").apply { mkdirs() }
        uiAutomation.takeScreenshot()?.let { bmp -> File(directory, "$name.png").outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }; bmp.recycle() }
    }
    private fun swipe(reader: ReaderSurface, fromX: Float, fromY: Float, toX: Float, toY: Float, stepMs: Long = 25) {
        val xy = IntArray(2); runOnMainSync { reader.getLocationOnScreen(xy) }
        val time = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float, delay: Long) {
            val event = MotionEvent.obtain(time, time + delay, action,
                xy[0] + x * reader.width, xy[1] + y * reader.height, 0)
            uiAutomation.injectInputEvent(event,true); event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, fromX, fromY, 0)
        for (i in 1..8) { val f = i / 8f; send(MotionEvent.ACTION_MOVE, fromX + (toX-fromX)*f, fromY + (toY-fromY)*f, i*stepMs) }
        send(MotionEvent.ACTION_UP, toX, toY, 9 * stepMs)
        waitForIdleSync()
    }
    private fun pinch(reader: ReaderSurface) {
        val xy = IntArray(2); runOnMainSync { reader.getLocationOnScreen(xy) }
        val time = SystemClock.uptimeMillis()
        val properties = Array(2) { index -> MotionEvent.PointerProperties().apply {
            id = index; toolType = MotionEvent.TOOL_TYPE_FINGER
        } }
        fun event(action: Int, spread: Float, count: Int, elapsed: Long) {
            val coords = Array(count) { index -> MotionEvent.PointerCoords().apply {
                x = xy[0] + reader.width * (.5f + if (index == 0) -spread else spread)
                y = xy[1] + reader.height * .5f; pressure = 1f; size = 1f
            } }
            val motion = MotionEvent.obtain(time, time + elapsed, action, count, properties, coords,
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
            uiAutomation.injectInputEvent(motion,true); motion.recycle()
        }
        event(MotionEvent.ACTION_DOWN, .12f, 1, 0)
        event(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), .12f, 2, 20)
        for (i in 1..10) event(MotionEvent.ACTION_MOVE, .12f + i * .012f, 2, 20L + i * 25)
        event(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), .24f, 2, 290)
        event(MotionEvent.ACTION_UP, .24f, 1, 310)
        waitForIdleSync()
    }
    /** Rendered review: each turn style caught mid-drag, both directions, in day and night. */
    private fun turnGallery(store: Library, epub: Book) {
        store.lastBook = null
        val shelfActivity = launch()
        waitForIdleSync(); SystemClock.sleep(900); screenshot("gallery-shelf")
        // Finish the library before starting the reader: NEW_TASK can otherwise reuse
        // its existing root and leave startActivitySync waiting for a new activity.
        runOnMainSync { shelfActivity.finish() }; waitForIdleSync()
        store.savePlace(epub.id, Place()); store.lastBook = epub.id
        for (dark in listOf(false, true)) {
            store.saveStyle(epub.id, ReadingStyle(dark = dark))
            val activity = launch()
            await("Gallery reader") { surface(activity) != null }
            val reader = surface(activity)!!
            await("Gallery pagination") { runCatching { snapshot(reader).optInt("pages") > 3 }.getOrDefault(false) }
            swipe(reader, .8f, .5f, .2f, .5f); await("Gallery settle", 3000) { reader.childCount == 1 }
            for (turnStyle in TurnStyle.entries.drop(1)) {
                store.feel = ReadingFeel(turnStyle, .5f, haptics = false)
                for ((name, from, to) in listOf(Triple("forward", .9f, .42f), Triple("back", .1f, .58f))) {
                    val xy = IntArray(2); runOnMainSync { reader.getLocationOnScreen(xy) }
                    val time = SystemClock.uptimeMillis()
                    fun send(action: Int, x: Float, y: Float, t: Long) {
                        val e = MotionEvent.obtain(time, time + t, action, xy[0] + x * reader.width, xy[1] + y * reader.height, 0)
                        sendPointerSync(e); e.recycle()
                    }
                    send(MotionEvent.ACTION_DOWN, from, .82f, 0)
                    for (i in 1..12) send(MotionEvent.ACTION_MOVE, from + (to - from) * i / 12f, .82f - .1f * i / 12f, i * 40L)
                    waitForIdleSync(); SystemClock.sleep(350)
                    screenshot("turn-${turnStyle.name.lowercase()}-$name-${if (dark) "night" else "day"}")
                    send(MotionEvent.ACTION_UP, to, .72f, 13 * 40L + 600)
                    waitForIdleSync()
                    await("Gallery $turnStyle $name", 3000) { reader.childCount == 1 }
                    SystemClock.sleep(250)
                }
            }
            swipe(reader, .5f, .5f, .5f, .5f); SystemClock.sleep(500)
            screenshot("gallery-wheel-${if (dark) "night" else "day"}")
            runOnMainSync { activity.finish() }; waitForIdleSync()
        }
        store.feel = ReadingFeel(); store.lastBook = null
        launch(); waitForIdleSync(); SystemClock.sleep(900); screenshot("gallery-shelf-night")
    }

    private fun shelfUiChecks(store: Library) {
        val before = store.shelves.layout
        val beforeMode = store.browseMode; val beforePath = store.browsePath
        val beforeShelf = store.activeShelf; val beforeSection = store.browseSection
        val beforeView = store.shelfView; val beforeQuery = store.query
        var activity: MainActivity? = null
        fun nodes(): List<android.view.accessibility.AccessibilityNodeInfo> {
            val service = uiAutomation.serviceInfo
            service.flags = service.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            uiAutomation.serviceInfo = service
            val root = uiAutomation.windows.mapNotNull { it.root }.firstOrNull { it.packageName?.toString() == targetContext.packageName }
                ?: uiAutomation.rootInActiveWindow ?: return emptyList()
            fun walk(n: android.view.accessibility.AccessibilityNodeInfo): List<android.view.accessibility.AccessibilityNodeInfo> =
                listOf(n) + (0 until n.childCount).flatMap { n.getChild(it)?.let(::walk).orEmpty() }
            return walk(root)
        }
        fun find(label: String) = nodes().firstOrNull { it.contentDescription?.toString() == label || it.text?.toString() == label }
        fun rect(label: String): android.graphics.Rect = android.graphics.Rect().also { r ->
            (find(label) ?: error("UI item missing: $label")).getBoundsInScreen(r)
        }
        fun tap(label: String) {
            // Settings owns a vertical scroll surface; reveal offscreen actions there.
            for (attempt in 0..7) {
                if (find(label)?.isVisibleToUser == true) break
                val scroll = nodes().firstOrNull { it.isScrollable } ?: break
                if (!scroll.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) break
                waitForIdleSync(); SystemClock.sleep(150)
            }
            val r = rect(label); val t = SystemClock.uptimeMillis()
            sendPointerSync(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, r.exactCenterX(), r.exactCenterY(), 0))
            sendPointerSync(MotionEvent.obtain(t, t + 70, MotionEvent.ACTION_UP, r.exactCenterX(), r.exactCenterY(), 0))
            waitForIdleSync(); SystemClock.sleep(250)
        }
        try {
            store.browseMode = BrowseMode.ALL; store.browsePath = emptyList(); store.activeShelf = null
            store.browseSection = "books"; store.shelfView = false; store.query = ""
            store.shelves.update(LibraryLayout(shelves = listOf(BookShelfRecord("ui-drag", "Drag target"),
                BookShelfRecord("ui-source", "Source shelf", members = store.books.map { it.id }))))
            activity = launch(); waitForIdleSync(); SystemClock.sleep(600)
            val actions = nodes().first { it.contentDescription?.toString()?.startsWith("Actions for ") == true }.contentDescription.toString()
            tap(actions); tap("Pin")
            check("Rendered book actions persist pinning", Library(targetContext).shelves.layout.pinned.isNotEmpty())
            tap(actions); tap("Favourite")
            check("Rendered book actions persist favourites", Library(targetContext).shelves.layout.favourites.isNotEmpty())
            tap(actions); tap("Select"); tap("Actions for selected books")
            val readAction = nodes().first { it.text?.toString()?.startsWith("Mark as ") == true }.text.toString()
            tap(readAction)
            check("Overview read action targets the selected book", Library(targetContext).books.filter { Library(targetContext).info(it).title == actions.removePrefix("Actions for ") }
                .all { Library(targetContext).isRead(it.id) == readAction.startsWith("Mark as read:") })
            tap("Done")
            val handle = rect("Drag to reorder book or move to a shelf")
            val down = SystemClock.uptimeMillis()
            sendPointerSync(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, handle.exactCenterX(), handle.exactCenterY(), 0))
            SystemClock.sleep(700)
            val target = rect("Drag target")
            for (i in 1..12) {
                val f = i / 12f
                sendPointerSync(MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE,
                    handle.exactCenterX() + (target.exactCenterX() - handle.exactCenterX()) * f,
                    handle.exactCenterY() + (target.exactCenterY() - handle.exactCenterY()) * f, 0))
                SystemClock.sleep(25)
            }
            sendPointerSync(MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, target.exactCenterX(), target.exactCenterY(), 0))
            waitForIdleSync(); SystemClock.sleep(400)
            val moved = Library(targetContext).shelves.layout.shelves.first { it.id == "ui-drag" }.members
            check("Actual long-press drag transfers a visible book onto its shelf", moved.isNotEmpty())
            // Shelf-wide actions live inside the shelf: open it by its name, then use its menu.
            tap("Drag target"); tap("Actions for shelf Drag target"); tap("Hide everywhere"); tap("Back to all books")
            check("Shelf menu persists global hiding from the rendered library", Library(targetContext).shelves.layout.hiddenIds(store.books, store::info).containsAll(moved))
            screenshot("shelves-hidden")
            // New shelves start from Settings, which now holds the collection's actions.
            tap("Settings"); tap("Collection"); tap("New shelf")
            val editable = nodes().firstOrNull { it.isEditable } ?: error("Shelf name field missing")
            editable.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "Second shelf")
            })
            waitForIdleSync(); SystemClock.sleep(250)
            tap("Create")
            check("Inline shelf creation persists while keeping the next name ready", Library(targetContext).shelves.layout.shelves.any { it.name == "Second shelf" })
            screenshot("shelves-create")
        } finally {
            activity?.let { runOnMainSync { it.finish() }; waitForIdleSync() }
            store.shelves.update(before); store.browseMode = beforeMode; store.browsePath = beforePath
            store.activeShelf = beforeShelf; store.browseSection = beforeSection; store.shelfView = beforeView; store.query = beforeQuery
        }
    }

    private fun controlChecks(store: Library, epub: Book) {
        val previousStyle = store.style(epub.id)
        val previousPlace = store.place(epub.id)
        val previousBook = store.lastBook
        var activity: MainActivity? = null
        try {
            store.saveStyle(epub.id, previousStyle.copy(brightness = .8f))
            store.lastBook = epub.id
            val current = launch(); activity = current
            await("Controls reader") { surface(current) != null }
            val reader = surface(current)!!
            if (epub.format == "epub")
                await("Controls pagination") { runCatching { snapshot(reader).optInt("pages") > 0 }.getOrDefault(false) }
            else await("Controls PDF") {
                var rendered = false
                runOnMainSync { rendered = (reader.getChildAt(0) as? android.widget.ImageView)?.drawable != null }
                rendered
            }
            // The chapter can render before background pagination finishes writing bookPage/bookPages.
            // Take the full Place baseline only once those fields are available.
            if (epub.format == "epub") await("Controls whole-book pagination", 30000) {
                store.place(epub.id).let { it.bookPage != null && it.bookPages != null }
            }
            val place = store.place(epub.id)
            // Dispatch deterministic touch times through the real reader; include Android-style batching.
            fun brightnessSwipe(fromY: Float, toY: Float, duration: Long, batched: Boolean = false,
                                end: Int = MotionEvent.ACTION_UP) {
                runOnMainSync {
                    val start = SystemClock.uptimeMillis() - duration
                    fun event(action: Int, elapsed: Long, y: Float) = MotionEvent.obtain(start, start + elapsed,
                        action, reader.width * .2f, reader.height * y, 0)
                    event(MotionEvent.ACTION_DOWN, 0, fromY).also { reader.dispatchTouchEvent(it); it.recycle() }
                    if (batched) {
                        val move = event(MotionEvent.ACTION_MOVE, duration / 10, fromY + (toY - fromY) / 10)
                        for (i in 2..10) move.addBatch(start + duration * i / 10, reader.width * .2f,
                            reader.height * (fromY + (toY - fromY) * i / 10), 1f, 1f, 0)
                        reader.dispatchTouchEvent(move); move.recycle()
                    } else for (i in 1..10) {
                        event(MotionEvent.ACTION_MOVE, duration * i / 10, fromY + (toY - fromY) * i / 10)
                            .also { reader.dispatchTouchEvent(it); it.recycle() }
                    }
                    event(end, duration, toY).also { reader.dispatchTouchEvent(it); it.recycle() }
                }
                waitForIdleSync()
            }
            brightnessSwipe(.5f, .75f, 5000)
            val afterSlow = store.style(epub.id).brightness
            check("${epub.format}: slow quarter-screen sweep changes less than two brightness points", .8f - afterSlow in .001f.. .02f)
            brightnessSwipe(.5f, .75f, 200)
            check("${epub.format}: same distance swiped fast reaches minimum brightness", store.style(epub.id).brightness == .01f)
            brightnessSwipe(.75f, .5f, 5000, batched = true)
            val nearDark = store.style(epub.id).brightness
            check("${epub.format}: batched slow movement allows fine control near dark", nearDark in .011f.. .03f)
            screenshot("brightness-fine-${epub.format}")
            brightnessSwipe(.35f, .1f, 200, batched = true)
            check("${epub.format}: one fast upward swipe reaches maximum from near dark", store.style(epub.id).brightness == 1f)
            brightnessSwipe(.35f, .1f, 5000)
            brightnessSwipe(.5f, .75f, 5000)
            check("${epub.format}: reversing after the maximum responds immediately", store.style(epub.id).brightness in .98f.. .999f)
            brightnessSwipe(.5f, .75f, 200, end = MotionEvent.ACTION_CANCEL)
            brightnessSwipe(.75f, .5f, 5000)
            check("${epub.format}: a fresh slow swipe after cancellation has no stale acceleration", store.style(epub.id).brightness in .011f.. .03f)
            brightnessSwipe(.5f, .75f, 200)
            check("${epub.format}: a single fast downward swipe reaches minimum", store.style(epub.id).brightness == .01f)
            check("Brightness swipes preserve ink and reading position", store.style(epub.id).ink == previousStyle.ink && store.place(epub.id) == place)
            // Open via the reader's keyboard contract, then inspect and activate the rendered Books control.
            runOnMainSync { reader.onKeyDown(android.view.KeyEvent.KEYCODE_ENTER, null) }
            fun find(node: android.view.accessibility.AccessibilityNodeInfo?, label: String): android.view.accessibility.AccessibilityNodeInfo? {
                if (node == null) return null
                if (node.contentDescription?.toString() == label) return node
                for (i in 0 until node.childCount) find(node.getChild(i), label)?.let { return it }
                return null
            }
            fun node(label: String): android.view.accessibility.AccessibilityNodeInfo? {
                if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
                return find(uiAutomation.rootInActiveWindow, label)
            }
            await("Books quick control") { node("Books") != null }
            SystemClock.sleep(600); waitForIdleSync()
            val books = node("Books")!!
            val booksBounds = android.graphics.Rect().also { books.getBoundsInScreen(it) }
            val closeBounds = android.graphics.Rect().also { node("Close reading controls")!!.getBoundsInScreen(it) }
            check("Books is at the middle left of the quick menu", booksBounds.centerX() < closeBounds.left && kotlin.math.abs(booksBounds.centerY() - closeBounds.centerY()) < 4)
            screenshot("controls-wheel-${epub.format}")
            if (!books.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) {
                val time = SystemClock.uptimeMillis()
                for ((action, delay) in listOf(MotionEvent.ACTION_DOWN to 0L, MotionEvent.ACTION_UP to 60L)) {
                    val event = MotionEvent.obtain(time, time + delay, action, booksBounds.exactCenterX(), booksBounds.exactCenterY(), 0)
                    uiAutomation.injectInputEvent(event,true); event.recycle()
                }
            }
            await("Library after Books") { surface(current) == null }
            check("Books control returns to the library", store.lastBook == null)
            check("Leaving the book preserves the adjusted brightness", store.style(epub.id).brightness == .01f)
        } finally {
            activity?.let { runOnMainSync { it.finish() }; waitForIdleSync() }
            store.saveStyle(epub.id, previousStyle); store.savePlace(epub.id, previousPlace); store.lastBook = previousBook
        }
    }

    private fun runChecks() {
        if(recovery) { passed=RecoveryChecks(this).run(); return }
        if (wholeBookPages) { passed = BookNotesChecks(this).wholeBookPages(); return }
        if(blund) { passed=AudiobookChecks(this).bufferedPlayback(blund=true); return }
        if(audioBuffer) { passed=AudiobookChecks(this).bufferedPlayback(); return }
        if(audioPlayback) { passed=AudiobookChecks(this).playback(strictContinuity); return }
        if(nativeAudio && !audio) { passed=AudiobookChecks(this).nativeOnly(); return }
        if(audio) { passed=AudiobookChecks(this).run(nativeAudio); return }
        if (prioryPages) { passed = BookNotesChecks(this).prioryPages(); return }
        if (bookNotesGallery) { passed = BookNotesChecks(this).gallery(); return }
        if (wordActions) { passed = BookNotesChecks(this).wordActions(); return }
        if (pdfBookNotes) { passed = BookNotesChecks(this).runPdf(); return }
        if (bookNotes) { passed = BookNotesChecks(this).run(); return }
        if (contents) { passed = ContentsChecks(this).run(); return }
        if (booksLink) { passed = BooksLinkChecks(this).run(); return }
        if (settings || settingsBrightness) { passed = SettingsChecks(this).run(settingsBrightness); return }
        uiAutomation.adoptShellPermissionIdentity()
        val store = Library(targetContext)
        val root = Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")
        // scan() returns the entire library, including books in other sample folders.
        fun fixtureBooks() = runBlocking { store.scan(root) }.filter { it.root == root.toString() }
        val books = fixtureBooks()
        check("Recursive folder scan finds each book and ignores other files", books.size == 4)
        check("EPUB metadata and DOCTYPE parsed", books.any { it.title == "The Quiet Hours" && it.author == "Alex Rowan" })
        check("Damaged EPUB remains a separate library item", books.any { it.filename == "Broken.epub" })
        val epub = books.first { it.title == "The Quiet Hours" }
        val pdf = books.first { it.format == "pdf" }
        check("Rescanning preserves document identities", fixtureBooks().map { it.id } == books.map { it.id })
        if (shelves) {
            checkShelves(targetContext, ::check)
            checkConsolidationAndBrightness(targetContext, ::check)
            checkStructuredMoves(targetContext, ::check)
            shelfUiChecks(Library(targetContext))
            store.lastBook = null; store.shelfView = false; launch(); waitForIdleSync(); SystemClock.sleep(700); screenshot("shelves-preview")
            return
        }
        if (phone) { checkPhoneDiscovery(targetContext, ::check); return }
        if (collection) {
            checkCollection(targetContext, ::check, keepPreview = preview)
            if (preview) { store.shelfView = shelfPreview; if (shelfPreview) store.browseMode = BrowseMode.ALL; store.lastBook = null; launch(); waitForIdleSync(); SystemClock.sleep(500); screenshot("collection-preview") }
            return
        }
        if (gallery) { turnGallery(store, epub); return }
        if (controls) { controlChecks(store, epub); controlChecks(store, pdf); return }
        if (preview) {
            store.shelfView = shelfPreview
            store.lastBook = null
            launch(); waitForIdleSync(); SystemClock.sleep(500); screenshot("library-preview")
            return
        }
        store.savePlace(epub.id, Place())
        store.saveStyle(epub.id, ReadingStyle())
        store.lastBook = epub.id
        var activity = launch()
        await("Reader attached") { surface(activity) != null }
        var reader = surface(activity)!!
        await("EPUB pagination") { runCatching { snapshot(reader).optInt("pages") > 3 }.getOrDefault(false) }
        check("Real EPUB paginates into discrete pages", snapshot(reader).getInt("pages") > 3)
        check("Publication scripts are blocked", js(reader, "typeof window.untrustedRan") == "\"undefined\"")
        check("Default font is sans serif", js(reader, "getComputedStyle(document.querySelector('p')).fontFamily").contains("sans-serif"))
        var barsHidden = false
        runOnMainSync { barsHidden = !activity.window.decorView.rootWindowInsets.isVisible(android.view.WindowInsets.Type.systemBars()) }
        check("Reading hides system bars and standing controls", barsHidden && reader.childCount == 1)
        screenshot("reader-dark")
        swipe(reader, .8f, .5f, .2f, .5f)
        await("Forward swipe") { store.place(epub.id).page == 1 }
        check("Left swipe turns one page and persists text anchor", store.place(epub.id).offset > 0)
        await("Page curl finishes", 2000) { reader.childCount == 1 }
        sendKeyDownUpSync(KeyEvent.KEYCODE_PAGE_DOWN)
        await("First Page Down after touch") { store.place(epub.id).page == 2 && reader.childCount == 1 }
        swipe(reader, .8f, .5f, .2f, .5f)
        await("Another touch turn") { store.place(epub.id).page == 3 && reader.childCount == 1 }
        sendKeyDownUpSync(KeyEvent.KEYCODE_PAGE_UP)
        await("First Page Up after touch") { store.place(epub.id).page == 2 && reader.childCount == 1 }
        check("Touch and page keys each turn exactly once", snapshot(reader).getInt("page") == 2)
        val saved = store.place(epub.id)
        runOnMainSync { activity.finish() }; waitForIdleSync()
        activity = launch()
        await("Restored reader") { surface(activity) != null }
        reader = surface(activity)!!
        await("Restore completed") { runCatching { snapshot(reader).getInt("page") == saved.page }.getOrDefault(false) }
        check("App reopening restores book and page", store.lastBook == epub.id && store.place(epub.id).page == saved.page)
        runOnMainSync { reader.changeStyle(store.style(epub.id).copy(textSp = 30f)) }
        await("Text resize") { js(reader, "parseFloat(getComputedStyle(document.querySelector('#leaf-flow')).fontSize)").toFloatOrNull() == 30f }
        waitForIdleSync()
        val resized = snapshot(reader)
        check("Text resize keeps the saved passage", resized.getInt("offset") <= saved.offset && saved.offset - resized.getInt("offset") < 1700)
        pinch(reader)
        await("Pinch adjusts text size") { store.style(epub.id).textSp > 30f }
        check("Two-finger pinch changes text size", store.style(epub.id).textSp > 30f)
        runOnMainSync { reader.changeStyle(store.style(epub.id).copy(textSp = 21f, publisherFont = true, dark = false, ink = .7f)) }
        await("Publisher font") { js(reader, "getComputedStyle(document.querySelector('p')).fontFamily").contains("serif") }
        check("Publisher font toggle applies", js(reader, "getComputedStyle(document.querySelector('p')).fontFamily") == "\"serif\"")
        val dayPage = PagePalette.of(store.style(epub.id))
        check("Day paper and ink brightness apply", js(reader, "getComputedStyle(document.body).backgroundColor") == "\"${dayPage.css}\"" &&
            js(reader, "getComputedStyle(document.body).color") == "\"${dayPage.textCss}\"")
        screenshot("reader-light")
        val beforeBrightness = store.style(epub.id).brightness
        swipe(reader, .25f, .7f, .25f, .3f)
        check("Left-third drag changes screen brightness without changing ink", store.style(epub.id).brightness > beforeBrightness && store.style(epub.id).ink == .7f)
        runOnMainSync { reader.jumpChapter(1) }
        await("Next chapter") { store.place(epub.id).chapter == 1 && store.place(epub.id).page == 0 }
        check("Chapter selection persists", store.place(epub.id).chapter == 1)
        swipe(reader, .2f, .5f, .8f, .5f)
        await("Back across chapter") { store.place(epub.id).chapter == 0 && store.place(epub.id).page > 0 }
        check("Backward swipe crosses to previous chapter's last page", store.place(epub.id).page == store.place(epub.id).pages - 1)
        await("Curl dismissed", 2000) { reader.childCount == 1 }
        // A short, slow drag lifts the page but lets it fall back: same page, overlay gone.
        val resting = store.place(epub.id)
        swipe(reader, .8f, .6f, .68f, .62f, stepMs = 70)
        await("Released page settles back", 3000) { reader.childCount == 1 }
        SystemClock.sleep(400)
        check("Cancelled drag returns to the same page", store.place(epub.id).let { it.chapter == resting.chapter && it.page == resting.page })
        // Every turn style completes a forward and a backward turn and removes its overlay.
        for (turnStyle in TurnStyle.entries) {
            store.feel = ReadingFeel(turnStyle, .7f, haptics = false)
            val before = store.place(epub.id)
            swipe(reader, .2f, .5f, .8f, .5f)
            await("$turnStyle back") { store.place(epub.id) != before }
            await("$turnStyle back overlay", 3000) { reader.childCount == 1 }
            val middle = store.place(epub.id)
            swipe(reader, .85f, .7f, .25f, .55f)
            await("$turnStyle forward") { store.place(epub.id).let { it.chapter == before.chapter && it.page == before.page } }
            await("$turnStyle forward overlay", 3000) { reader.childCount == 1 }
            check("${turnStyle.label} turns both ways", middle != before)
        }
        store.feel = ReadingFeel()
        // Open the actual tap controls for rendered review.
        swipe(reader, .5f, .5f, .5f, .5f)
        SystemClock.sleep(300); screenshot("settings-circle")
        runOnMainSync { activity.finish() }; waitForIdleSync()
        store.lastBook = pdf.id; store.savePlace(pdf.id, Place()); store.saveStyle(pdf.id, ReadingStyle(dark = false))
        activity = launch()
        await("PDF attached") { surface(activity) != null }
        reader = surface(activity)!!
        await("PDF rendered") { store.place(pdf.id).started }
        check("PDF renders all original pages", store.place(pdf.id).pages == 3)
        screenshot("pdf-light")
        swipe(reader, .8f, .5f, .2f, .5f)
        await("PDF next page") { store.place(pdf.id).page == 1 }
        check("PDF swipes persist independently from EPUB", store.place(pdf.id).page == 1 && store.place(epub.id).chapter == 0)
        runOnMainSync { reader.changeStyle(store.style(pdf.id).copy(pdfZoom = 2f, dark = true)) }
        check("PDF zoom and theme save per book", store.style(pdf.id).pdfZoom == 2f && store.style(epub.id).publisherFont)
        runOnMainSync { reader.changeStyle(store.style(pdf.id).copy(pdfZoom = 1f)); reader.jumpPdf(2) }
        await("PDF last page read state") { store.place(pdf.id).page == 2 && store.isRead(pdf.id) }
        check("Actual PDF completion updates the read tracker", store.isRead(pdf.id))
        store.setRead(pdf.id, false)
        check("Completed PDF can be marked unread without losing its page", !Library(targetContext).isRead(pdf.id) && store.place(pdf.id).page == 2)
        runOnMainSync { activity.finish() }; waitForIdleSync()
        store.lastBook = null; store.query = ""; store.scrollIndex = 0; store.scrollOffset = 0
        activity = launch(); waitForIdleSync(); SystemClock.sleep(400)
        check("Library navigation persists when reader is closed", store.lastBook == null && surface(activity) == null)
        if (PhoneBrightness.allowed(targetContext)) check("Leaving the reader keeps the phone at the chosen screen brightness",
            android.provider.Settings.System.getInt(targetContext.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) ==
                (store.style(pdf.id).brightness * 255).toInt())
        screenshot("library")
    }
}

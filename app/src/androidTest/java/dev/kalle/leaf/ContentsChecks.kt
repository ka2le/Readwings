package dev.kalle.leaf

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.runBlocking
import java.io.File

/** Navigation through the rendered Contents panel, using real EPUB/PDF pagination. */
internal class ContentsChecks(private val runner: Instrumentation) {
    private var passed = 0
    private fun check(name: String, condition: Boolean) {
        if (!condition) shot("failed")
        require(condition) { name }
        passed++; runner.sendStatus(0, Bundle().apply { putString("stream", "PASS $name\n") })
    }
    private fun settle() { runner.waitForIdleSync(); SystemClock.sleep(250) }
    private fun await(name: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 12000
        while (!condition()) {
            if (SystemClock.uptimeMillis() >= deadline) {
                shot("timed-out")
                error("Timed out: $name; controls=" + nodes().mapNotNull { it.contentDescription?.toString() })
            }
            SystemClock.sleep(100)
        }
        settle()
    }
    private fun nodes(): List<AccessibilityNodeInfo> {
        // TextField decoration nodes can retain a cached label after a section jump.
        if (android.os.Build.VERSION.SDK_INT >= 33) runner.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo): List<AccessibilityNodeInfo> = listOf(n) +
            (0 until n.childCount).flatMap { n.getChild(it)?.let(::walk).orEmpty() }
        return runner.uiAutomation.windows.mapNotNull { it.root }.filter { it.packageName == runner.targetContext.packageName }
            .flatMap(::walk)
    }
    private fun find(label: String) = nodes().firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label }
    private fun tap(x: Float, y: Float) {
        val time = SystemClock.uptimeMillis()
        runner.sendPointerSync(MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0))
        runner.sendPointerSync(MotionEvent.obtain(time, time + 60, MotionEvent.ACTION_UP, x, y, 0)); settle()
    }
    private fun tap(label: String) {
        val deadline = SystemClock.uptimeMillis() + 4000
        while (find(label) == null && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(100)
        val node = find(label) ?: run {
            shot("missing-control")
            error("Missing $label; fields=" + nodes().filter { it.isEditable }.map { it.text })
        }
        val target = if (label.startsWith("Chapter ")) node.parent ?: node else node
        if (!target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            val bounds = Rect(); node.getBoundsInScreen(bounds); tap(bounds.exactCenterX(), bounds.exactCenterY())
        }
        settle()
    }
    private fun enter(label: String, value: String) {
        tap(label)
        val node = editable(label)
        require(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        })) { "Could not edit $label" }; settle()
    }
    private fun editable(label: String): AccessibilityNodeInfo {
        var node = find(label)
        repeat(4) {
            node?.let { if (it.isEditable) return it }
            node = node?.parent
        }
        error("Missing editable $label")
    }
    private fun positionSlider(): AccessibilityNodeInfo {
        val label = find("Book position slider") ?: error("Slider missing")
        return if (label.rangeInfo != null) label else label.parent ?: error("Slider control missing")
    }
    private fun sliderBounds() = Rect().also { positionSlider().getBoundsInScreen(it) }
    private fun keyboardVisible() = runner.uiAutomation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
    private fun dismissKeyboard() {
        if (keyboardVisible()) {
            runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            await("Keyboard hidden") { !keyboardVisible() }
        }
    }
    private fun shot(name: String) {
        val directory = File(runner.targetContext.getExternalFilesDir(null), "verification/contents").apply { mkdirs() }
        runner.uiAutomation.takeScreenshot()?.let { bmp ->
            File(directory, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
    }
    fun run(): Int {
        runner.uiAutomation.adoptShellPermissionIdentity()
        val service = runner.uiAutomation.serviceInfo
        service.flags = service.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        runner.uiAutomation.serviceInfo = service
        val store = Library(runner.targetContext)
        val last = store.lastBook
        val books = runBlocking { store.scan(Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")) }
        val epub = books.first { it.title == "The Quiet Hours" }
        val pdf = books.first { it.format == "pdf" }
        val places = listOf(epub, pdf).associate { it.id to store.place(it.id) }
        val read = places.keys.associateWith { store.isRead(it) }
        val styles = listOf(epub, pdf).associate { it.id to store.style(it.id) }
        var activity: MainActivity? = null
        fun surface(): ReaderSurface? {
            fun walk(v: View): ReaderSurface? {
                if (v is ReaderSurface) return v
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))?.let { return it }
                return null
            }
            var result: ReaderSurface? = null
            runner.runOnMainSync { result = activity?.window?.decorView?.let(::walk) }
            return result
        }
        var epubTapY: Float? = null
        var chaptersBounds: Rect? = null
        fun openContents() {
            val reader = surface() ?: error("Reader missing")
            val xy = IntArray(2); runner.runOnMainSync { reader.getLocationOnScreen(xy) }
            val isPdf = reader.book.format == "pdf"
            val centerY = xy[1] + reader.height / 2f
            // Repeat the same screen tap when Return has shortened the reading surface.
            if (!isPdf && epubTapY == null) epubTapY = centerY
            tap(xy[0] + reader.width / 2f, if (isPdf) centerY else requireNotNull(epubTapY))
            if (!isPdf) {
                await("Reading wheel") { find("Chapters") != null }
                val bounds = Rect().also { requireNotNull(find("Chapters")).getBoundsInScreen(it) }
                chaptersBounds?.let { check("Return leaves the Chapters target in place", bounds == it) }
                chaptersBounds = bounds
            }
            tap(if (isPdf) "Go to page" else "Chapters")
            await("Contents fields") { find("Book percentage") != null }
        }
        fun launch(book: Book) {
            store.savePlace(book.id, Place()); store.saveStyle(book.id, ReadingStyle())
            store.lastBook = book.id
            activity = runner.startActivitySync(Intent(runner.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            await("Pagination") { store.place(book.id).started }
            if(book.format=="epub") await("Whole-book pagination") { surface()?.bookPages()?.ready==true }
            openContents()
        }
        try {
            store.resetProgress(epub.id)
            launch(epub)
            val firstSection=surface()!!.bookPages().sectionPages.first()
            check("Chapter rows show whole-book start pages",find("p.1")!=null && find("p.${firstSection+1}")!=null)
            check("Navigation labels replace repeated HTML book titles",surface()!!.chapterTitles()==listOf("Chapter 1","Chapter 2","Chapter 3"))
            val startPercent = chapterStartPercent(firstSection, surface()!!.bookPages().total!!)
            check("Chapter destinations include percentages", find("0%") != null && find("$startPercent%") != null)
            shot("epub")
            enter("Book percentage", startPercent); tap("Go to percentage")
            await("Printed percentage opens the first page of Chapter 2") {
                store.place(epub.id).let { it.chapter == 1 && it.page == 0 }
            }
            enter("Book percentage", "50"); tap("Go to percentage")
            await("Halfway across sections") { store.place(epub.id).chapter == 1 && store.place(epub.id).page > 0 }
            check("Percentage jumps across sections and keeps Contents open", find("Book percentage") != null)
            enter("Book page number", "${firstSection+3}"); tap("Go to page")
            await("Page 3") { store.place(epub.id).chapter == 1 && store.place(epub.id).page == 2 }
            check("Book page field navigates across the full spine", store.place(epub.id).page == 2)
            tap("Book page number")
            // Some Android accessibility nodes report -1..-1 even while the whole
            // number is highlighted. Verify the effect of selection with a real key.
            runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_7)
            settle()
            check("Focusing the page number selects its value for replacement",
                editable("Book page number").text.toString() == "7")
            runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_PAGE_DOWN)
            settle()
            check("A focused number field protects the reading position", store.place(epub.id).page == 2)
            enter("Book page number", "${firstSection+4}")
            shot("epub-keyboard")
            require(editable("Book page number").performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id))
            await("Keyboard page jump") { store.place(epub.id).page == 3 }
            check("Keyboard Go navigates and dismisses keyboard", store.place(epub.id).page == 3)
            enter("Book page number", "0")
            check("Invalid page is explained without navigation", find("Enter 1–${surface()!!.bookPages().total}") != null && find("Go to page") == null)
            enter("Book percentage", "101")
            check("Invalid percentage is explained without navigation", find("Enter 0–100") != null && find("Go to percentage") == null)
            enter("Book percentage", "100"); tap("Go to percentage")
            await("End of book") { store.place(epub.id).finished }
            check("100 percent reaches the final page", store.place(epub.id).finished)
            check("EPUB completion still applies within Chapters", store.isRead(epub.id))
            enter("Book percentage", "0"); tap("Go to percentage")
            await("Start of book") { store.place(epub.id).chapter == 0 && store.place(epub.id).page == 0 }
            check("0 percent reaches the first page", store.place(epub.id).page == 0)
            require(positionSlider().performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 75f)
            }))
            await("Slider navigation") { store.place(epub.id).chapter == 2 }
            check("Accessible slider navigates across the book", store.place(epub.id).chapter == 2)
            tap("Chapter 3")
            await("Chapter selection") { store.place(epub.id).chapter == 2 && store.place(epub.id).page == 0 }
            check("Chapter selection returns directly to the passage", find("Book percentage") == null && find("Chapters") == null)
            shot("chapter-selected")
            openContents()
            await("Section page control") { find("Book page number") != null && surface()?.bookPages()?.ready == true }
            enter("Book page number", "3"); tap("Go to page")
            await("Exact page after chapter") { store.place(epub.id).let { it.chapter == 0 && it.page == 2 } }
            check("Refining by page keeps Contents open", find("Book percentage") != null)
            tap("Return to page 1")
            await("Original passage survives chapter and page jumps") { store.place(epub.id).let { it.chapter == 0 && it.page == 0 } }
            check("Return takes the reader directly to the book", find("Book percentage") == null && find("Chapters") == null)
            runner.runOnMainSync { activity?.finish() }; settle()
            store.resetProgress(pdf.id)
            launch(pdf)
            shot("pdf")
            fun atPdfPosition(number: Int, percent: String) = store.place(pdf.id).page == number - 1 &&
                editable("Page number").text.toString() == number.toString() &&
                editable("Book percentage").text.toString() == percent &&
                positionSlider().rangeInfo.current == percent.toFloat() && find("Go to percentage") == null

            tap("Book percentage"); tap("Go to percentage")
            await("Unchanged percentage closed IME") { !keyboardVisible() }
            check("Unchanged PDF percentage creates no return point", atPdfPosition(1, "33.3") && find("Return to page 1") == null)
            val before = sliderBounds()
            tap(before.exactCenterX(), before.exactCenterY())
            await("First PDF slider jump") { store.place(pdf.id).page == 1 }
            check("First slider jump updates all PDF readouts", atPdfPosition(2, "66.7") && find("Return to page 1") != null)
            val config = runner.targetContext.resources.configuration
            if (config.screenHeightDp >= 600 && config.fontScale <= 1.1f && !keyboardVisible()) {
                check("Adding Return keeps the PDF slider in place when there is room", sliderBounds() == before)
            }
            tap("Book percentage")
            require(editable("Book percentage").performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id))
            await("PDF IME Go") { !keyboardVisible() && find("Go to percentage") == null }
            check("Submitting rounded 66.7% stays on page 2 of 3", atPdfPosition(2, "66.7"))
            // The input and slider have the same laid-out width. Slider accessibility bounds
            // extend past the track, so use the input for the handle's horizontal position.
            val field = Rect().also { editable("Book percentage").getBoundsInScreen(it) }
            tap(field.left + field.width() * .667f, sliderBounds().exactCenterY())
            check("Tapping the resting handle stays on page 2 of 3", atPdfPosition(2, "66.7"))
            tap("Book percentage"); dismissKeyboard()
            sliderBounds().let { tap(it.left + it.width() * .2f, it.exactCenterY()) }
            await("PDF jump after focus") { store.place(pdf.id).page == 0 }
            check("An untouched selection follows the first slider tap", atPdfPosition(1, "33.3"))
            enter("Book percentage", "75"); dismissKeyboard()
            check("Dismissing the keyboard retains a draft without navigating", store.place(pdf.id).page == 0 &&
                editable("Book percentage").text.toString() == "75" && positionSlider().rangeInfo.current == 75f)
            sliderBounds().let { tap(it.exactCenterX(), it.exactCenterY()) }
            await("PDF jump after draft") { store.place(pdf.id).page == 1 }
            check("An explicit slider jump replaces a draft and keeps Return", atPdfPosition(2, "66.7") && find("Return to page 1") != null)
            enter("Page number", "3"); tap("Go to page")
            await("PDF page") { store.place(pdf.id).page == 2 }
            check("PDF return names its origin", find("Return to page 1") != null)
            check("PDF direct page selection persists", store.place(pdf.id).finished)
            check("The last PDF page behind Go to page is a preview", !Library(runner.targetContext).isRead(pdf.id))
            enter("Book percentage", "50"); tap("Go to percentage")
            await("PDF halfway") { store.place(pdf.id).page == 1 }
            check("Intermediate jump retains PDF return page", find("Return to page 1") != null)
            check("PDF percentage uses actual pages", store.place(pdf.id).page == 1)
            enter("Book percentage", "0"); tap("Go to percentage")
            await("PDF first page") { store.place(pdf.id).page == 0 }
            check("PDF zero percent reaches first page", store.place(pdf.id).page == 0)
            check("Moving away inside the panel leaves the PDF unread", !store.isRead(pdf.id))
            fun previewEnd() {
                enter("Book percentage", "100"); tap("Go to percentage")
                await("Final PDF preview") { store.place(pdf.id).finished }
            }
            previewEnd()
            shot("pdf-end-preview")
            tap("Return to page 1")
            await("Return from last-page preview") { store.place(pdf.id).page == 0 }
            check("Return preserves the saved origin and unread state", Library(runner.targetContext).let {
                it.place(pdf.id).page == 0 && !it.isRead(pdf.id)
            })
            openContents()
            previewEnd()
            check("A second preview has not completed the book", !store.isRead(pdf.id))
            tap("Back to reading")
            await("Reading the final PDF page") { store.isRead(pdf.id) }
            shot("pdf-end-visible")
            check("Revealing the last page saves completion", Library(runner.targetContext).let {
                it.place(pdf.id).finished && it.isRead(pdf.id)
            })
            tap("Return to page 1")
            await("Return from visible last page") { store.place(pdf.id).page == 0 }
            check("Actual completion survives Return", store.isRead(pdf.id))
            openContents()
            previewEnd()
            tap("Return to page 1")
            await("Reread origin") { store.place(pdf.id).page == 0 }
            check("A preview never clears an existing Read mark", store.isRead(pdf.id))
        } finally {
            runner.runOnMainSync { activity?.finish() }; settle()
            places.forEach { (id, place) -> store.savePlace(id, place) }
            read.forEach { (id, value) -> store.setRead(id, value) }
            styles.forEach { (id, style) -> store.saveStyle(id, style) }
            store.lastBook = last
        }
        return passed
    }
}

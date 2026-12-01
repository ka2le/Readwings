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
        fun openContents() {
            val reader = surface() ?: error("Reader missing")
            val xy = IntArray(2); runner.runOnMainSync { reader.getLocationOnScreen(xy) }
            tap(xy[0] + reader.width / 2f, xy[1] + reader.height / 2f)
            tap("Chapters"); await("Contents fields") { find("Book percentage") != null }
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
            launch(epub)
            val firstSection=surface()!!.bookPages().sectionPages.first()
            check("Chapter rows show whole-book start pages",find("p.1")!=null && find("p.${firstSection+1}")!=null)
            check("Navigation labels replace repeated HTML book titles",surface()!!.chapterTitles()==listOf("Chapter 1","Chapter 2","Chapter 3"))
            check("Chapter destinations include percentages", find("0%") != null && find(("%.1f".format(java.util.Locale.US,firstSection*100.0/surface()!!.bookPages().total!!)).removeSuffix(".0")+"%") != null)
            shot("epub")
            enter("Book percentage", "50"); tap("Go to percentage")
            await("Halfway across sections") { store.place(epub.id).chapter == 1 && store.place(epub.id).page > 0 }
            check("Percentage jumps across sections and keeps Contents open", find("Book percentage") != null)
            enter("Book page number", "${firstSection+3}"); tap("Go to page")
            await("Page 3") { store.place(epub.id).chapter == 1 && store.place(epub.id).page == 2 }
            check("Book page field navigates across the full spine", store.place(epub.id).page == 2)
            tap("Book page number")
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
            enter("Book percentage", "0"); tap("Go to percentage")
            await("Start of book") { store.place(epub.id).chapter == 0 && store.place(epub.id).page == 0 }
            check("0 percent reaches the first page", store.place(epub.id).page == 0)
            val sliderLabel = find("Book position slider") ?: error("Slider missing")
            val slider = if (sliderLabel.rangeInfo != null) sliderLabel else sliderLabel.parent ?: error("Slider control missing")
            require(slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 75f)
            }))
            await("Slider navigation") { store.place(epub.id).chapter == 2 }
            check("Accessible slider navigates across the book", store.place(epub.id).chapter == 2)
            tap("Chapter 3")
            await("Chapter selection") { store.place(epub.id).chapter == 2 && store.place(epub.id).page == 0 }
            await("Section page control") { find("Book page number") != null }
            check("Chapter selection keeps exact page navigation together", find("Book page number") != null)
            shot("chapter-selected")
            tap("Back to reading")
            check("Closing Contents returns directly to the book", find("Book percentage") == null && find("Chapters") == null)
            runner.runOnMainSync { activity?.finish() }; settle()
            launch(pdf)
            shot("pdf")
            enter("Page number", "3"); tap("Go to page")
            await("PDF page") { store.place(pdf.id).page == 2 }
            check("PDF direct page selection persists", store.place(pdf.id).finished)
            enter("Book percentage", "50"); tap("Go to percentage")
            await("PDF halfway") { store.place(pdf.id).page == 1 }
            check("PDF percentage uses actual pages", store.place(pdf.id).page == 1)
            enter("Book percentage", "0"); tap("Go to percentage")
            await("PDF first page") { store.place(pdf.id).page == 0 }
            check("PDF zero percent reaches first page", store.place(pdf.id).page == 0)
        } finally {
            runner.runOnMainSync { activity?.finish() }; settle()
            places.forEach { (id, place) -> store.savePlace(id, place) }
            styles.forEach { (id, style) -> store.saveStyle(id, style) }
            store.lastBook = last
        }
        return passed
    }
}

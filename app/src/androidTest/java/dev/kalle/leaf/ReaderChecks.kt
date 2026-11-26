package dev.kalle.leaf

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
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
    private var passed = 0
    private var preview = false
    private var collection = false
    private var phone = false
    override fun onCreate(arguments: Bundle?) {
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
    private fun swipe(reader: ReaderSurface, fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val xy = IntArray(2); runOnMainSync { reader.getLocationOnScreen(xy) }
        val time = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float, delay: Long) {
            val event = MotionEvent.obtain(time, time + delay, action,
                xy[0] + x * reader.width, xy[1] + y * reader.height, 0)
            sendPointerSync(event); event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, fromX, fromY, 0)
        for (i in 1..8) { val f = i / 8f; send(MotionEvent.ACTION_MOVE, fromX + (toX-fromX)*f, fromY + (toY-fromY)*f, i*25L) }
        send(MotionEvent.ACTION_UP, toX, toY, 225)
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
            sendPointerSync(motion); motion.recycle()
        }
        event(MotionEvent.ACTION_DOWN, .12f, 1, 0)
        event(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), .12f, 2, 20)
        for (i in 1..10) event(MotionEvent.ACTION_MOVE, .12f + i * .012f, 2, 20L + i * 25)
        event(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), .24f, 2, 290)
        event(MotionEvent.ACTION_UP, .24f, 1, 310)
        waitForIdleSync()
    }
    private fun runChecks() {
        uiAutomation.adoptShellPermissionIdentity()
        val store = Library(targetContext)
        val root = Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")
        val books = runBlocking { store.scan(root) }
        check("Recursive folder scan finds each book and ignores other files", books.size == 4)
        check("EPUB metadata and DOCTYPE parsed", books.any { it.title == "The Quiet Hours" && it.author == "Alex Rowan" })
        check("Damaged EPUB remains a separate library item", books.any { it.filename == "Broken.epub" })
        val epub = books.first { it.title == "The Quiet Hours" }
        val pdf = books.first { it.format == "pdf" }
        check("Rescanning preserves document identities", runBlocking { store.scan(root) }.map { it.id } == books.map { it.id })
        if (phone) { checkPhoneDiscovery(targetContext, ::check); return }
        if (collection) {
            checkCollection(targetContext, ::check, keepPreview = preview)
            if (preview) { store.lastBook = null; launch(); waitForIdleSync(); SystemClock.sleep(500); screenshot("collection-preview") }
            return
        }
        if (preview) {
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
        check("White theme and ink brightness apply", js(reader, "getComputedStyle(document.body).backgroundColor") == "\"rgb(255, 255, 255)\"" &&
            js(reader, "getComputedStyle(document.body).color") == "\"rgb(77, 77, 77)\"")
        screenshot("reader-light")
        val beforeBrightness = store.style(epub.id).brightness
        swipe(reader, .03f, .7f, .03f, .3f)
        check("Left-edge drag changes only screen brightness", store.style(epub.id).brightness > beforeBrightness && store.style(epub.id).ink == .7f)
        runOnMainSync { reader.jumpChapter(1) }
        await("Next chapter") { store.place(epub.id).chapter == 1 && store.place(epub.id).page == 0 }
        check("Chapter selection persists", store.place(epub.id).chapter == 1)
        swipe(reader, .2f, .5f, .8f, .5f)
        await("Back across chapter") { store.place(epub.id).chapter == 0 && store.place(epub.id).page > 0 }
        check("Backward swipe crosses to previous chapter's last page", store.place(epub.id).page == store.place(epub.id).pages - 1)
        await("Curl dismissed", 2000) { reader.childCount == 1 }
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
        runOnMainSync { activity.finish() }; waitForIdleSync()
        store.lastBook = null; store.query = ""; store.scrollIndex = 0; store.scrollOffset = 0
        activity = launch(); waitForIdleSync(); SystemClock.sleep(400)
        check("Library navigation persists when reader is closed", store.lastBook == null && surface(activity) == null)
        screenshot("library")
    }
}

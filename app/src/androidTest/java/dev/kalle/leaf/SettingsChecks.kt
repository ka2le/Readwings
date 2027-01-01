package dev.kalle.leaf

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File

/** A bounded settings workflow on the dedicated emulator; all saved fixture state is restored. */
internal class SettingsChecks(private val runner: Instrumentation) {
    private var passed = 0
    fun run(brightnessOnly: Boolean = false): Int { workflow(brightnessOnly); return passed }
    private fun check(name: String, condition: Boolean) {
        if (!condition) error(name)
        passed++; runner.sendStatus(0, Bundle().apply { putString("stream", "PASS $name\n") })
    }
    private fun settle() { runner.waitForIdleSync(); SystemClock.sleep(250) }
    private fun nodes(): List<AccessibilityNodeInfo> {
        val service = runner.uiAutomation.serviceInfo
        service.flags = service.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        runner.uiAutomation.serviceInfo = service
        fun walk(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> = listOf(node) +
            (0 until node.childCount).flatMap { node.getChild(it)?.let(::walk).orEmpty() }
        val roots = runner.uiAutomation.windows.mapNotNull { it.root }.filter { it.packageName?.toString() == runner.targetContext.packageName }
        return roots.ifEmpty { listOfNotNull(runner.uiAutomation.rootInActiveWindow) }.flatMap(::walk)
    }
    private fun find(label: String) = nodes().firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label }
    private fun rect(label: String): Rect = Rect().also { (find(label) ?: error("Missing $label")).getBoundsInScreen(it) }
    private fun tap(label: String) {
        if (label in listOf("Books to get", "Vibration", "Add book", "Night mode", "Audiobook", "Files & folders")) {
            for (attempt in 1..6) {
                if (find(label)?.isVisibleToUser == true) break
                nodes().firstOrNull { it.isScrollable && it.className == "android.widget.ScrollView" }
                    ?.performAction(if (label == "Night mode") AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                        else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                settle()
            }
        }
        val deadline = SystemClock.uptimeMillis() + 6000
        while (find(label) == null && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(100)
        val r = rect(label); val time = SystemClock.uptimeMillis()
        runner.sendPointerSync(MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, r.exactCenterX(), r.exactCenterY(), 0))
        runner.sendPointerSync(MotionEvent.obtain(time, time + 60, MotionEvent.ACTION_UP, r.exactCenterX(), r.exactCenterY(), 0))
        settle()
    }
    private fun text(value: String) {
        val deadline = SystemClock.uptimeMillis() + 4000
        while (nodes().none { it.isEditable } && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(100)
        val field = nodes().firstOrNull { it.isEditable && it.isFocused }
            ?: nodes().firstOrNull { it.isEditable } ?: error("Missing book field")
        require(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }))
        settle()
    }
    private fun shot(name: String) {
        val directory = File(runner.targetContext.getExternalFilesDir(null), "verification/settings").apply { mkdirs() }
        runner.uiAutomation.takeScreenshot()?.let { bmp ->
            File(directory, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
    }
    private fun workflow(brightnessOnly: Boolean) {
        val store = Library(runner.targetContext)
        val saved = store.booksToGet; val last = store.lastBook
        val feel = store.feel; val style = store.style(null)
        var activity: MainActivity? = null
        fun launch() {
            activity = runner.startActivitySync(Intent(runner.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            settle(); tap("Settings")
        }
        try {
            store.lastBook = null; store.booksToGet = emptyList(); store.feel = ReadingFeel(haptics = false)
            launch()
            if (brightnessOnly) {
                // Material's native seek bar owns range/actions; the labelled modifier is its child.
                fun brightnessSlider() = nodes().first { it.className == "android.widget.SeekBar" }
                check("Brightness slider sits under Night mode", rect("Screen brightness").top >= rect("Night mode").bottom &&
                    rect("Screen brightness").bottom <= rect("Page turn").top)
                val slider = brightnessSlider()
                check("Brightness range stays between 1 and 100 percent", slider.rangeInfo?.let { it.min == .01f && it.max == 1f } == true)
                check("Accessible adjustment is available", slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                    Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, .63f) }))
                settle()
                check("Brightness saves immediately and applies to the overview window", Library(runner.targetContext).style().brightness == .63f &&
                    activity!!.window.attributes.screenBrightness == .63f)
                brightnessSlider().performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                runner.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT); settle()
                check("Keyboard adjusts brightness", Library(runner.targetContext).style().brightness > .63f)
                val bounds = rect("Screen brightness")
                val time = SystemClock.uptimeMillis()
                val fromX = bounds.left + bounds.width() * .3f
                val toX = bounds.left + bounds.width() * .8f
                runner.sendPointerSync(MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, fromX, bounds.exactCenterY(), 0))
                for (step in 1..8) runner.sendPointerSync(MotionEvent.obtain(time, time + step * 25L,
                    MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * step / 8, bounds.exactCenterY(), 0))
                runner.sendPointerSync(MotionEvent.obtain(time, time + 250, MotionEvent.ACTION_UP, toX, bounds.exactCenterY(), 0))
                settle()
                val changed = Library(runner.targetContext).style().brightness
                check("Touch drag updates brightness without changing ink", changed in .7f.. .9f && Library(runner.targetContext).style().ink == style.ink)
                tap("Night mode")
                check("Night mode switches the default theme without changing brightness",
                    store.style().dark != style.dark && store.style().brightness == changed)
                shot(if (style.dark) "brightness-day" else "brightness-night")
                tap("Night mode")
                check("Switching back restores the original theme", store.style().dark == style.dark && store.style().brightness == changed)
                shot(if (style.dark) "brightness-night" else "brightness-day")
                tap("Back to books")
                check("Closing settings retains overview brightness", activity!!.window.attributes.screenBrightness == changed)
                runner.runOnMainSync { activity?.finish() }; settle()
                launch()
                check("Reopening restores the slider and window brightness", brightnessSlider().rangeInfo.current == changed &&
                    activity!!.window.attributes.screenBrightness == changed)
                return
            }
            check("Reading starts open with other groups closed", find("Page turn") != null &&
                find("Audiobook model folder") == null && find("Add a folder · EPUB & PDF") == null && nodes().none { it.isEditable })
            check("Explanatory settings copy removed", nodes().none {
                it.text?.contains("Each book also") == true || it.text?.contains("journey") == true || it.text?.contains("pot of tea") == true
            })
            shot("collapsed-night")
            fun switch(label: String): AccessibilityNodeInfo {
                var node = find(label)
                while (node != null && !node.isClickable) node = node.parent
                return requireNotNull(node).also { require(it.isCheckable) { "$label has no switch state" } }
            }
            check("Night mode, fullscreen and vibration expose their saved states",
                switch("Night mode").isChecked == style.dark && switch("Fullscreen reading").isChecked && !switch("Vibration").isChecked)
            tap("Vibration")
            check("Vibration row toggles and persists", Library(runner.targetContext).feel.haptics && switch("Vibration").isChecked)
            require(switch("Fullscreen reading").performAction(AccessibilityNodeInfo.ACTION_CLICK))
            settle()
            check("Accessible fullscreen toggle is independent of vibration", !store.feel.fullscreen && store.feel.haptics)
            tap("Fullscreen reading")
            tap("Page turn"); tap("Instant")
            check("Instant turn has no duration slider", find("Turn duration") == null)
            tap("Page turn"); tap("Slide")
            check("Animated turns retain duration control", find("Turn duration") != null)
            tap("Audiobook")
            check("Opening Audiobook hides Reading without starting work", find("Page turn") == null &&
                find("Audiobook model folder") != null && !AudioModels.get(runner.targetContext).state.value.busy)
            tap("Files & folders")
            check("Files replaces Audiobook", find("Add a folder · EPUB & PDF") != null && find("Audiobook model folder") == null)
            tap("Books to get")
            check("Checklist replaces Files", find("Add a folder · EPUB & PDF") == null && nodes().any { it.isEditable })
            tap("Book title")
            runner.sendStringSync("Piranesi"); settle()
            check("Consecutive keystrokes preserve the whole title", store.booksToGet.single().text == "Piranesi")
            runner.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER); settle(); text("The Left Hand of Darkness")
            runner.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER); settle(); text("A Wizard of Earthsea")
            check("Consecutive Enter entry saves independent titles", Library(runner.targetContext).booksToGet.map { it.text } ==
                listOf("Piranesi", "The Left Hand of Darkness", "A Wizard of Earthsea"))
            shot("entry-keyboard")
            runner.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK); settle()
            tap("Got Piranesi")
            check("Checkbox state saves without changing order", Library(runner.targetContext).booksToGet.first().checked)
            val from = rect("Reorder A Wizard of Earthsea"); val to = rect("Reorder Piranesi")
            val time = SystemClock.uptimeMillis()
            runner.sendPointerSync(MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, from.exactCenterX(), from.exactCenterY(), 0))
            for (step in 1..12) {
                val y = from.exactCenterY() + (to.top + 4 - from.exactCenterY()) * step / 12
                runner.sendPointerSync(MotionEvent.obtain(time, time + step * 35L, MotionEvent.ACTION_MOVE, from.exactCenterX(), y, 0))
            }
            runner.sendPointerSync(MotionEvent.obtain(time, time + 500, MotionEvent.ACTION_UP, from.exactCenterX(), to.top + 4f, 0))
            settle()
            check("Drag handle reorders on drop", Library(runner.targetContext).booksToGet.map { it.text } ==
                listOf("A Wizard of Earthsea", "Piranesi", "The Left Hand of Darkness"))
            tap("Reorder A Wizard of Earthsea"); tap("Move down")
            check("Tap handle offers accessible reorder", Library(runner.targetContext).booksToGet[1].text == "A Wizard of Earthsea")
            tap("A Wizard of Earthsea"); text("Earthsea")
            tap("Delete book")
            check("Active row deletes locally", Library(runner.targetContext).booksToGet.none { it.text == "Earthsea" })
            tap("Undo delete")
            check("Local Undo restores text and order", Library(runner.targetContext).booksToGet[1].text == "Earthsea")
            runner.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK); settle()
            tap("Books to get"); tap("Books to get")
            check("Collapse preserves titles and checks", find("Earthsea") != null && Library(runner.targetContext).booksToGet.first().checked)
            tap("Add book"); runner.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER); settle()
            check("Empty Enter does not save a blank entry", Library(runner.targetContext).booksToGet.size == 3)
            tap("Books to get")
            if (store.style().dark) tap("Night mode")
            tap("Books to get")
            shot("expanded-day")
            runner.runOnMainSync { activity?.finish() }; settle()
            launch(); tap("Books to get")
            check("Activity reopening restores list order and completion", Library(runner.targetContext).booksToGet.map { it.text } ==
                listOf("Piranesi", "Earthsea", "The Left Hand of Darkness") && find("Earthsea") != null && Library(runner.targetContext).booksToGet.first().checked)
            shot("reopened-day")
        } catch (e: Throwable) {
            shot("failure")
            File(runner.targetContext.getExternalFilesDir(null), "verification/settings/failure-nodes.txt").writeText(
                nodes().joinToString("\n") { "${it.className} text=${it.text} label=${it.contentDescription} editable=${it.isEditable} focused=${it.isFocused}" })
            throw e
        } finally {
            runner.runOnMainSync { activity?.finish() }; settle()
            store.booksToGet = saved; store.lastBook = last; store.feel = feel; store.saveStyle(null, style)
        }
    }
}

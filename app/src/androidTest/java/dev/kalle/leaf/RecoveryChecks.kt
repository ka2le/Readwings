package dev.kalle.leaf

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Focused recovery checks; run on a disposable emulator with fixture books. */
internal class RecoveryChecks(private val runner: Instrumentation) {
    private val context get()=runner.targetContext
    private var passed=0
    private fun check(name: String, ok: Boolean) { require(ok) { name }; passed++; runner.sendStatus(0,Bundle().apply { putString("stream","PASS $name\n") }) }
    private fun await(name: String, predicate: ()->Boolean) {
        val end=SystemClock.uptimeMillis()+20000
        while(!predicate()) { check(SystemClock.uptimeMillis()<end) { "Timed out: $name" }; SystemClock.sleep(150) }
        runner.waitForIdleSync()
    }
    private fun nodes(): List<AccessibilityNodeInfo> {
        runner.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo): List<AccessibilityNodeInfo> = listOf(n)+(0 until n.childCount).flatMap { n.getChild(it)?.let(::walk).orEmpty() }
        return runner.uiAutomation.windows.mapNotNull { it.root }.flatMap(::walk)
    }
    private fun find(label: String)=nodes().firstOrNull { it.text?.toString()==label || it.contentDescription?.toString()==label }
    private fun tap(label: String) {
        await(label) { find(label)?.isVisibleToUser==true }
        var n=find(label)
        while(n!=null && !n.isClickable) n=n.parent
        require(n?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true) { "Cannot tap $label" }
        runner.waitForIdleSync(); SystemClock.sleep(300)
    }
    private fun shot(name: String) {
        val dir=File(context.getExternalFilesDir(null),"verification/recovery").apply { mkdirs() }
        runner.uiAutomation.takeScreenshot()?.let { b -> File(dir,"$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }; b.recycle() }
    }
    private fun surface(activity: MainActivity): ReaderSurface? {
        fun walk(v: View): ReaderSurface? { if(v is ReaderSurface) return v
            if(v is ViewGroup) for(i in 0 until v.childCount) walk(v.getChildAt(i))?.let { return it }; return null }
        var result: ReaderSurface?=null; runner.runOnMainSync { result=walk(activity.window.decorView) }; return result
    }
    private fun js(reader: ReaderSurface, script: String): JSONObject {
        val done=CountDownLatch(1); var raw="{}"
        runner.runOnMainSync { (reader.getChildAt(0) as WebView).evaluateJavascript(script) { raw=it; done.countDown() } }
        require(done.await(10,TimeUnit.SECONDS)); return JSONObject(raw)
    }
    fun run(): Int {
        runner.uiAutomation.adoptShellPermissionIdentity()
        val service=runner.uiAutomation.serviceInfo
        service.flags=service.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        runner.uiAutomation.serviceInfo=service
        val prefs=context.getSharedPreferences("leaf-audiobook",0)
        val voice=JSONObject().put("uri","file:///test-voice").put("name","Test voice")
        val model=JSONObject().put("uri","file:///test-model").put("name","Test model").put("decoder","file:///test-decoder").put("voices",JSONArray().put(voice))
        prefs.edit().clear().putString("models",JSONArray().put(model).toString()).putString("selected","file:///test-model").putString("voice","file:///test-voice").commit()
        val library=Library(context)
        val books=runBlocking { library.scan(Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")) }
        val book=books.first { it.title=="The Quiet Hours" }
        library.lastBook=book.id; library.savePlace(book.id,Place()); library.saveStyle(book.id,ReadingStyle())
        val audio=Audiobook.get(context); val originalFactory=audio.synthesizerFactory
        var activity: MainActivity?=null
        try {
            activity=runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            await("reader pagination") { surface(activity!!)?.bookPages()?.ready==true }
            var reader=surface(activity!!)!!
            // Capture from a nonzero offset, then jump repeatedly and reflow before returning.
            runner.runOnMainSync { reader.jumpPage(2) }
            await("origin") { library.place(book.id).page==2 }
            val origin=library.place(book.id)
            val savedStyle=library.style(book.id)
            runner.runOnMainSync { reader.changeStyle(savedStyle.copy(textSp=28f)) }
            await("larger preview") { library.place(book.id).pages!=origin.pages }
            check("A size preview retains the original text anchor",library.place(book.id).offset==origin.offset)
            runner.runOnMainSync { reader.changeStyle(savedStyle) }
            await("original layout") { library.place(book.id).pages==origin.pages && reader.bookPages().ready }
            check("Returning to the original size restores the page",js(reader,"leaf.snapshot()").getInt("page")==origin.page)

            // Chapters hides Return. Check the actual last glyph after the strip takes space.
            for (route in listOf("100 percent", "Final page number", "Inside last slider page")) {
                val fullHeight = reader.height
                val lastIndex = requireNotNull(reader.bookPages().total) - 1
                runner.runOnMainSync { reader.onKeyDown(android.view.KeyEvent.KEYCODE_ENTER, null) }
                tap("Chapters")
                runner.runOnMainSync {
                    reader.deliberateJump {
                        when (route) {
                            "Final page number" -> reader.jumpBookPage(lastIndex)
                            "Inside last slider page" -> reader.jumpProgress((lastIndex + .75f) / (lastIndex + 1))
                            else -> reader.jumpProgress(1f)
                        }
                    }
                }
                await("$route behind Chapters") { library.place(book.id).finished }
                tap("Back to reading")
                await("$route with Return") {
                    reader.height < fullHeight && reader.bookPages().ready &&
                        library.place(book.id).pages == reader.bookPages().sectionPages.last()
                }
                val end = js(reader, """(() => {
                    const text = document.querySelector('#leaf-flow p:last-child').lastChild;
                    const range = document.createRange();
                    range.setStart(text, text.length - 1); range.setEnd(text, text.length);
                    const r = range.getBoundingClientRect();
                    return {visible: r.width > 0 && r.left >= 0 && r.right <= innerWidth && r.top >= 0 && r.bottom <= innerHeight};
                })()""")
                check("$route still shows the last words with Return", end.getBoolean("visible") && library.place(book.id).finished)
                tap("Return to page 3")
                await("$route back to original passage") {
                    reader.height == fullHeight && reader.bookPages().ready &&
                        library.place(book.id).let { it.chapter == origin.chapter && it.offset == origin.offset && it.page == origin.page }
                }
            }
            runner.runOnMainSync { reader.deliberateJump { reader.jumpChapter(1) } }
            await("chapter jump") { library.place(book.id).chapter==1 }
            check("Deliberate jump names its original page",find("Return to page 3")!=null)
            runner.runOnMainSync { reader.deliberateJump { reader.jumpChapter(2) } }
            await("second chapter") { library.place(book.id).chapter==2 }
            runner.runOnMainSync { reader.turn(1) }
            await("ordinary turn") { library.place(book.id).page==1 }
            runner.runOnMainSync { reader.changeStyle(library.style(book.id).copy(textSp=30f)) }
            SystemClock.sleep(500); shot("return-after-font-change")
            tap("Return to previous passage")
            await("returned chapter") { library.place(book.id).chapter==origin.chapter }
            val page=js(reader,"leaf.snapshot()")
            val narration=js(reader,"leaf.narration(${origin.offset})")
            check("Return restores the logical passage after repeated jumps, page turns and font change",page.getInt("offset")<=origin.offset && narration.getInt("start")>=origin.offset)
            check("Return is consumed once",find("Return to previous passage")==null && find("Return to page 3")==null)

            val notes=BookNotesLink.get(context,book)
            val entry=BookNotesWire.Entry("recovery-comment","Original thought",BookNotesWire.Passage(0,10,30,"A quiet passage",1,0.0))
            notes.put(entry)
            // Use the reader's existing annotation click callback via the rendered WebView marker.
            runner.runOnMainSync { reader.showNotes(notes.state.value.entries,true) }
            val callback=ReaderSurface::class.java.getDeclaredField("onComment").apply { isAccessible=true }
            runner.runOnMainSync { @Suppress("UNCHECKED_CAST") (callback.get(reader) as (String)->Unit)(entry.id) }
            await("comment field") { find("Passage comment")!=null }
            fun commentField(): AccessibilityNodeInfo {
                var field=find("Passage comment")
                while(field!=null && !field.isEditable) field=field.parent
                return requireNotNull(field)
            }
            fun edit(text: String) {
                require(commentField().performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text) }))
                runner.waitForIdleSync(); SystemClock.sleep(250)
            }
            fun closeBounds() = Rect().also { find("Close comment")!!.getBoundsInScreen(it) }
            SystemClock.sleep(400)
            val closeBeforeEdit = closeBounds()
            edit("Replacement thought"); shot("comment-keyboard-undo")
            check("Typing preserves the Close target", closeBounds() == closeBeforeEdit)
            require(commentField().performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 1)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, 4)
            }))
            runner.waitForIdleSync()
            runner.runOnMainSync { reader.onKeyDown(android.view.KeyEvent.KEYCODE_ENTER, null) }
            tap("Font")
            check("Font panel owns input while the comment is suspended",find("Close comment")==null && find("Font for this book")!=null)
            tap("EB Garamond")
            check("Last face remains reachable with a draft",library.style(book.id).fontChoice=="garamond")
            tap("Back to reading")
            await("restored draft") { find("Replacement thought")!=null && find("Close comment")!=null }
            check("Returning from Font restores the selection",commentField().let { it.textSelectionStart==1 && it.textSelectionEnd==4 })
            tap("Undo"); check("Comment Undo saves original text and anchor",notes.state.value.entries.first { it.id==entry.id }==entry)
            tap("Redo"); check("Comment Redo restores local replacement",notes.state.value.entries.first { it.id==entry.id }.text=="Replacement thought")
            notes.put(entry.copy(text="Newer Sir Knote text",passage=entry.passage!!.copy(bookPage=12)))
            await("remote comment refresh") { find("Newer Sir Knote text")!=null }
            check("Newer synced text invalidates stale Undo",!notes.canUndo(entry.id) && find("Undo")==null)
            tap("Close comment")
            runner.runOnMainSync { activity!!.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                .hideSoftInputFromWindow(activity!!.window.decorView.windowToken,0) }

            audio.synthesizerFactory={ object: SpeechSynthesizer {
                override fun load(model: NarrationModel,voice: NarrationVoice) {}
                override fun speak(text: String)=FloatArray(44100*20)
                override fun cancel() {}; override fun close() {}
            } }
            runner.runOnMainSync { audio.start(book,reader.speechSourceFactory(),reader.speechStart()) }
            await("active narration") { audio.state.value.playback!=null }
            runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            await("library narration row") { find("Pause narration")!=null }
            shot("library-active-session")
            val queryBefore=library.query; val shelfBefore=library.activeShelf
            tap("Pause narration"); check("Library pauses existing session without changing browsing",audio.state.value.paused && library.query==queryBefore && library.activeShelf==shelfBefore)
            tap("Resume narration"); await("resumed") { !audio.state.value.paused }
            val title=nodes().firstOrNull { it.actionList.any { a -> a.label?.toString()=="Return to narrated book" } }
            require(title?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true)
            await("narrated book returned") { surface(activity!!)!=null }
            check("Library returns to the narrated book without replacing the session",audio.state.value.bookId==book.id)
            reader=surface(activity!!)!!
            runner.runOnMainSync { audio.stop() }
            for(component in listOf(NarrationComponent.MODEL_ACCESS,NarrationComponent.RUNTIME,NarrationComponent.AUDIO,NarrationComponent.VOICE)) {
                audio.synthesizerFactory={ object: SpeechSynthesizer {
                    override fun load(model: NarrationModel,voice: NarrationVoice) { throw NarrationProblem(component,IllegalStateException("Fixture diagnostic: $component")) }
                    override fun speak(text: String)=FloatArray(0)
                    override fun cancel() {}; override fun close() {}
                } }
                runner.runOnMainSync { audio.start(book,reader.speechSourceFactory(),reader.speechStart()) }
                await("classified error") { audio.state.value.problem==component }
                await("error notice") { find(component.explanation)!=null }
                check("$component has accurate recovery",(find("Restore model folder access")!=null)==(component==NarrationComponent.MODEL_ACCESS))
                tap("Details"); check("$component retains raw diagnostic",find("Fixture diagnostic: $component")!=null)
                shot("narration-${component.name.lowercase()}")
                if(component==NarrationComponent.MODEL_ACCESS) {
                    tap("Restore model folder access")
                    runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                    await("cancelled picker") { find("Restore model folder access")!=null }
                    check("Cancelling repair preserves the failed session without synthesis",!audio.state.value.active && audio.state.value.problem==component)
                }
                runner.runOnMainSync { audio.stop() }
            }
            runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            await("library") { surface(activity!!)==null }
            check("Inactive narration row is hidden",find("Pause narration")==null && find("Resume narration")==null)
            runner.runOnMainSync { activity?.finish() }; runner.waitForIdleSync()
            val pdf=books.first { it.format=="pdf" }
            library.lastBook=pdf.id; library.savePlace(pdf.id,Place())
            activity=runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            await("PDF ready") { surface(activity!!)!=null && library.place(pdf.id).started }
            val pdfReader=surface(activity!!)!!
            runner.runOnMainSync { pdfReader.deliberateJump { pdfReader.jumpProgress(1f) } }
            await("PDF jump") { library.place(pdf.id).page==2 }
            runner.runOnMainSync { pdfReader.turn(-1) }
            await("PDF ordinary turn") { library.place(pdf.id).page==1 }
            tap("Return to page 1")
            await("PDF origin") { library.place(pdf.id).page==0 }
            check("PDF return survives an intervening ordinary page turn",true)
            return passed
        } finally { runner.runOnMainSync { audio.stop(); audio.synthesizerFactory=originalFactory; activity?.finish() } }
    }
}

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
import android.webkit.WebView
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal class AudiobookChecks(private val runner: Instrumentation) {
    private var passed=0
    private val context get()=runner.targetContext
    private fun check(name: String,condition: Boolean) { require(condition) { name }; passed++; runner.sendStatus(0,Bundle().apply { putString("stream","PASS $name\n") }) }
    private fun await(name: String,timeout: Long=15000,test: ()->Boolean) { val until=SystemClock.uptimeMillis()+timeout
        while(SystemClock.uptimeMillis()<until) { if(test()) return; SystemClock.sleep(150) }
        shot("failed-check")
        error("Timed out: $name") }
    private fun nodes(): List<AccessibilityNodeInfo> {
        runner.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo): List<AccessibilityNodeInfo> = listOf(n)+(0 until n.childCount).flatMap { n.getChild(it)?.let(::walk).orEmpty() }
        return runner.uiAutomation.windows.mapNotNull { it.root }.flatMap(::walk)
    }
    private fun find(name: String)=nodes().let { all ->
        all.firstOrNull { it.contentDescription?.toString()==name } ?: all.firstOrNull { it.text?.toString()==name }
            ?: all.firstOrNull { it.actionList.any { action -> action.id==AccessibilityNodeInfo.ACTION_CLICK && action.label?.toString()=="Read $name" } }
            ?: all.firstOrNull { it.isClickable && it.text?.toString()?.lineSequence()?.firstOrNull()==name }
    }
    private fun tap(name: String) {
        await(name) { find(name)?.isVisibleToUser==true }
        var node=find(name)
        while(node!=null && !node.isClickable) node=node.parent
        require(node?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true) { "Cannot tap $name" }
        runner.waitForIdleSync(); SystemClock.sleep(300)
    }
    private fun point(reader: ReaderSurface,x: Float,y: Float,hold: Boolean=false) {
        val origin=IntArray(2); runner.runOnMainSync { reader.getLocationOnScreen(origin) }
        val t=SystemClock.uptimeMillis()
        runner.uiAutomation.injectInputEvent(MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,origin[0]+x,origin[1]+y,0),true)
        if(hold) SystemClock.sleep(850)
        runner.uiAutomation.injectInputEvent(MotionEvent.obtain(t,SystemClock.uptimeMillis()+60,MotionEvent.ACTION_UP,origin[0]+x,origin[1]+y,0),true)
        runner.waitForIdleSync(); SystemClock.sleep(300)
    }
    private fun shot(name: String) { val dir=File(context.getExternalFilesDir(null),"verification/audiobook").apply { mkdirs() }
        runner.uiAutomation.takeScreenshot()?.let { b -> File(dir,"$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }; b.recycle() } }
    private fun js(reader: ReaderSurface,script: String): String {
        val done=CountDownLatch(1); var result="null"
        // A recreated ReaderSurface can be attached before its asynchronous EPUB open finishes.
        await("reader WebView") {
            var started=false
            runner.runOnMainSync {
                val web=reader.getChildAt(0) as? WebView ?: return@runOnMainSync
                web.evaluateJavascript(script) { result=it; done.countDown() }
                started=true
            }
            started
        }
        require(done.await(8,TimeUnit.SECONDS)); return result
    }
    private fun surface(activity: MainActivity): ReaderSurface? {
        fun walk(v: View): ReaderSurface? { if(v is ReaderSurface) return v
            if(v is ViewGroup) for(i in 0 until v.childCount) walk(v.getChildAt(i))?.let { return it }; return null }
        var result: ReaderSurface?=null; runner.runOnMainSync { result=walk(activity.window.decorView) }; return result
    }
    fun nativeOnly(): Int { nativeSmoke(); return passed }
    fun run(native: Boolean=false): Int {
        val service=runner.uiAutomation.serviceInfo
        service.flags=service.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        runner.uiAutomation.serviceInfo=service
        val audioPrefs=context.getSharedPreferences("leaf-audiobook",0)
        val savedAudio=audioPrefs.all.toMap()
        audioPrefs.edit().clear().commit()
        val library=Library(context)
        val books=runBlocking { library.scan(Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")) }
        val book=books.first { it.title=="The Quiet Hours" }
        val savedLast=library.lastBook; val savedStyle=library.style(book.id); val savedPlace=library.place(book.id)
        var activity: MainActivity?=null
        try {
            AudioModels.get(context).speed(1f)
            library.lastBook=book.id; library.saveStyle(book.id,ReadingStyle()); library.savePlace(book.id,Place())
            activity=runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            await("reader") { surface(activity!!)!=null }; val reader=surface(activity!!)!!
            await("pagination") { runCatching { JSONObject(js(reader,"leaf.snapshot()")).getInt("pages")>2 }.getOrDefault(false) }
            find("Got it")?.performAction(AccessibilityNodeInfo.ACTION_CLICK); runner.waitForIdleSync(); SystemClock.sleep(250)
            val first=JSONObject(js(reader,"leaf.narration(0)"))
            check("Page-top narration starts with the first readable text",first.getInt("start")>=0 && first.getString("text").isNotBlank())
            val selected=JSONObject(js(reader,"""(() => {const n=document.querySelector('#leaf-flow p').firstChild,r=document.createRange(),s=getSelection();r.setStart(n,10);r.setEnd(n,18);s.removeAllRanges();s.addRange(r);const p=leaf.selection();s.removeAllRanges();return p;})()"""))
            val from=JSONObject(js(reader,"leaf.narration(${selected.getInt("start")})"))
            check("Selection narration continues beyond the selected range",from.getInt("end")>selected.getInt("end") && from.getInt("start") in selected.getInt("start")..selected.getInt("end"))
            val source=runBlocking(Dispatchers.Main) { reader.speechSource() }
            try {
                val a=runBlocking { source.next(SpeechCursor(0,from.getInt("start"))) }!!
                val b=runBlocking { source.next(a.next) }!!
                check("Narration source keeps exact text anchors and continues",a.text==from.getString("text") && b.start.offset>=a.next.offset && b.text.isNotBlank())
                val last=JSONObject(js(reader,"leaf.narration(10000000)"))
                val next=runBlocking { source.next(SpeechCursor(0,last.getInt("end"))) }
                check("Narration crosses the EPUB chapter boundary",next!=null && next.start.chapter==1)
            } finally { runner.runOnMainSync { source.close() } }
            val pdfBook=books.first { it.format=="pdf" }
            val pdfFile=File(context.cacheDir,"audio-check.pdf")
            context.contentResolver.openInputStream(Uri.parse(pdfBook.uri))!!.use { input -> pdfFile.outputStream().use { input.copyTo(it) } }
            val pdfSource=PdfSpeechSource(pdfFile)
            try {
                val a=runBlocking { pdfSource.next(SpeechCursor(0,0)) }!!
                var cursor=a.next; var crossed=false
                repeat(20) { if(!crossed) { val next=runBlocking { pdfSource.next(cursor) }; if(next!=null) { crossed=next.start.chapter==1; cursor=next.next } } }
                check("PDF narration keeps remaining text and crosses pages",a.text.contains("The Field Notes") && crossed)
                val selectedPdf=runBlocking { pdfSource.next(SpeechCursor(2,5)) }
                check("PDF narration accepts an embedded-text selection anchor",selectedPdf!=null && selectedPdf.text.isNotBlank())
            } finally { pdfSource.close(); pdfFile.delete() }
            runner.runOnMainSync { reader.jumpPage(1) }
            await("second page") { library.place(book.id).page==1 }
            var start: SpeechCursor?=null; runner.runOnMainSync { start=reader.speechStart() }
            check("Wheel narration starts at the current page top",start!!.offset==library.place(book.id).offset && start!!.offset>0)
            point(reader,reader.width*.55f,reader.height*.5f); await("wheel") { find("Font")!=null }; shot("wheel")
            check("Wheel has one Font control and Read aloud",find("Read aloud")!=null && find("Text size")==null && find("Book font")==null)
            tap("Font"); await("font options") { find("Literata")!=null }; shot("fonts")
            tap("Literata")
            await("literata saved") { library.style(book.id).readerFont=="literata" }
            await("literata applied") { js(reader,"getComputedStyle(document.querySelector('p')).fontFamily").contains("ReadwingLiterata") }
            check("Literata applies and retains the current chapter",library.place(book.id).chapter==start!!.chapter)
            check("Bundled Literata font loads offline",js(reader,"document.fonts.check('20px ReadwingLiterata')")=="true")
            tap("EB Garamond"); await("garamond applied") { js(reader,"getComputedStyle(document.querySelector('p')).fontFamily").contains("ReadwingGaramond") }
            check("EB Garamond is a second bundled reading font",js(reader,"document.fonts.check('20px ReadwingGaramond')")=="true")
            tap("Book font"); check("Book font restores publisher choice",library.style(book.id).publisherFont)
            tap("Reader default"); check("Reader default clears publisher choice",library.style(book.id).fontChoice=="default")
            runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            await("Back from Font keeps the wheel available") { find("Read aloud") != null }
            tap("Read aloud")
            await("Audiobook setup") { find("Choose model folder")!=null }; shot("setup")
            check("Unconfigured quick start opens Audiobook settings",find("Audiobook playback speed")!=null)
            tap("Back to reading controls"); tap("Settings")
            val scroll=nodes().firstOrNull { it.isScrollable && it.className=="android.widget.ScrollView" }
            scroll?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD); runner.waitForIdleSync(); SystemClock.sleep(300)
            check("Wheel Settings includes the same audiobook group",find("Audiobook playback speed")!=null)
            shot("wheel-settings")
            tap("Back to reading controls"); tap("Close reading controls")
            runner.runOnMainSync { reader.jumpPage(0) }
            await("selection page") { library.place(book.id).page==0 }
            val spot=JSONObject(js(reader,"""(() => {const n=document.querySelector('#leaf-flow p').firstChild,r=document.createRange();r.setStart(n,1);r.setEnd(n,5);const b=r.getBoundingClientRect();return {x:(b.left+b.right)/2,y:(b.top+b.bottom)/2};})()"""))
            val density=context.resources.displayMetrics.density
            point(reader,spot.getDouble("x").toFloat()*density,spot.getDouble("y").toFloat()*density,true)
            await("selection actions") { find("Read aloud from here") != null }
            shot("selection"); tap("Read aloud from here")
            check("Selection quick start opens setup without losing reading context",find("Choose model folder")!=null && surface(activity!!)==reader)
            tap("Back to reading controls"); tap("Books"); tap("Settings")
            repeat(5) { if(find("Audiobook")?.isVisibleToUser!=true) {
                nodes().firstOrNull { it.isScrollable && it.className=="android.widget.ScrollView" }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                runner.waitForIdleSync(); SystemClock.sleep(200)
            } }
            tap("Audiobook")
            check("Overview Settings expands the shared Audiobook group",find("Audiobook model folder")!=null && find("Audiobook playback speed")!=null)
            shot("overview-settings")
            val speed=nodes().firstOrNull { it.rangeInfo?.min==.5f && it.rangeInfo?.max==2f }
            check("Playback speed edits directly in settings",speed?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,1.3f) })==true)
            await("speed persistence") { kotlin.math.abs(AudioModels.get(context).state.value.speed-1.3f)<.001f }
            check("Playback speed persists",kotlin.math.abs(context.getSharedPreferences("leaf-audiobook",0).getFloat("speed",0f)-1.3f)<.001f)
            AudioModels.get(context).speed(1f)
            if(native) nativeSmoke()
            return passed
        } finally {
            activity?.let { runner.runOnMainSync { it.finish() } }; library.lastBook=savedLast
            library.saveStyle(book.id,savedStyle); library.savePlace(book.id,savedPlace)
            val restore=audioPrefs.edit().clear()
            savedAudio.forEach { (k,v) -> when(v) { is String -> restore.putString(k,v); is Float -> restore.putFloat(k,v); is Boolean -> restore.putBoolean(k,v); is Int -> restore.putInt(k,v); is Long -> restore.putLong(k,v) } }
            restore.commit()
        }
    }
    /** Deterministic synthesis exercises the real Android output/service without waiting on model speed. */
    fun bufferedPlayback(blund: Boolean=false): Int {
        val accessibility=runner.uiAutomation.serviceInfo
        accessibility.flags=accessibility.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        runner.uiAutomation.serviceInfo=accessibility
        val prefs=context.getSharedPreferences("leaf-audiobook",0); val saved=prefs.all.toMap()
        val voice=JSONObject().put("uri","file:///test-voice").put("name","Test voice")
        val model=JSONObject().put("uri","file:///test-model").put("name","Test synthesis").put("decoder","file:///test-decoder")
            .put("voices",org.json.JSONArray().put(voice))
        prefs.edit().clear().putString("models",org.json.JSONArray().put(model).toString())
            .putString("selected","file:///test-model").putString("voice","file:///test-voice").putFloat("speed",1f).commit()
        val library=Library(context); val savedLast=library.lastBook; val savedFeel=library.feel
        val savedCurrent=library.currentBook; val savedQuery=library.query; val savedMode=library.browseMode; val savedPath=library.browsePath
        val savedShelf=library.activeShelf; val savedSection=library.browseSection; val savedView=library.shelfView
        val engine=Audiobook.get(context); val savedFactory=engine.synthesizerFactory
        val generated=java.util.concurrent.atomic.AtomicInteger()
        val closed=java.util.concurrent.atomic.AtomicInteger()
        val preparationObserved=CountDownLatch(1)
        engine.synthesizerFactory={ object: SpeechSynthesizer {
            override fun load(model: NarrationModel,voice: NarrationVoice) {
                // Keep the first load pending until accessibility has observed the preparation state.
                check(preparationObserved.await(45, TimeUnit.SECONDS)) { "Preparation was never observed" }
            }
            override fun speak(text: String): FloatArray { Thread.sleep(350); generated.incrementAndGet(); return FloatArray(44100*8) }
            override fun cancel() {}
            override fun close() { closed.incrementAndGet() }
        } }
        var activity: MainActivity?=null
        try {
            val book=runBlocking { library.scan(Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")) }.first { it.title=="The Quiet Hours" }
            library.lastBook=book.id; library.feel=savedFeel.copy(fullscreen=true); library.savePlace(book.id,Place())
            library.currentBook=book.id; library.query=""; library.browseMode=BrowseMode.ALL; library.browsePath=emptyList()
            library.activeShelf=null; library.browseSection="books"; library.shelfView=false
            activity=runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            await("reader") { surface(activity!!)!=null }; var reader=surface(activity!!)!!
            await("pagination") { runCatching { JSONObject(js(reader,"leaf.snapshot()")).getInt("pages")>2 }.getOrDefault(false) }
            await("reader ready for controls") {
                var ready=false
                runner.runOnMainSync { ready=reader.hasWindowFocus() && runCatching { reader.speechSourceFactory() }.isSuccess }
                if (!ready) find("Got it")?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                ready
            }
            find("Got it")?.performAction(AccessibilityNodeInfo.ACTION_CLICK); runner.waitForIdleSync()
            if (blund) {
                val spot=JSONObject(js(reader,"""(() => {const n=document.querySelector('#leaf-flow p').firstChild,r=document.createRange();r.setStart(n,12);r.setEnd(n,15);const b=r.getBoundingClientRect();return {x:(b.left+b.right)/2,y:(b.top+b.bottom)/2};})()"""))
                val density=context.resources.displayMetrics.density
                point(reader,spot.getDouble("x").toFloat()*density,spot.getDouble("y").toFloat()*density,true)
                await("selection actions") { find("Open in Blund") != null }
                shot("blund-selection")
                tap("Open in Blund")
                await("Blund player") { find("Open Readwings") != null }
                check("Readwings keeps the selected position", (engine.state.value.cursor?.offset ?: 0) > 0)
                preparationObserved.countDown()
                await("audio running in Readwings") { engine.state.value.playback?.playing == true }
                await("Blund pause") { find("Pause") != null }
                shot("blund-player")
                tap("Pause")
                await("Readwings paused") { engine.state.value.paused }
                tap("Play")
                await("Readwings resumed") { engine.state.value.playback?.playing == true }
                check("Resume retains the synthesizer", closed.get() == 0)
                tap("Pause")
                await("Readwings paused again") { engine.state.value.paused }
                runner.runOnMainSync { engine.stop() }
                await("Readwings released") { closed.get() == 1 }
                tap("Play")
                await("Blund can start the saved book without an active narration", 25000) { engine.state.value.playback?.playing == true }
                check("Readwings owns the saved book", engine.state.value.bookId == book.id)
                return passed
            }
            val fullHeight=reader.height
            val insets=androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(activity!!.window.decorView.rootWindowInsets)
            check("Reading starts with both system bars hidden",!insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.statusBars()) && !insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.navigationBars()))
            point(reader,reader.width*.55f,reader.height*.5f); tap("Settings"); tap("Fullscreen reading")
            await("fullscreen preference saved") { !library.feel.fullscreen }
            check("Wheel general settings saves fullscreen immediately",!library.feel.fullscreen)
            tap("Back to reading controls"); tap("Close reading controls")
            await("visible system bars") { activity!!.window.decorView.rootWindowInsets.isVisible(
                android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars()) }
            check("Fullscreen can be disabled while reading",true)
            shot("system-bars-enabled")
            point(reader,reader.width*.55f,reader.height*.5f); tap("Settings"); tap("Fullscreen reading")
            tap("Back to reading controls"); tap("Read aloud")
            await("preparation lamp") { find("Audiobook status")?.stateDescription?.toString()=="Preparing narration" }
            check("Preparation uses the status lamp without visible loading text",engine.state.value.preparing && engine.state.value.message?.let { find(it)==null }==true)
            shot("cleanup-player-loading")
            preparationObserved.countDown()
            await("reading and preload",20000) { engine.state.value.buffered>=2 && !engine.state.value.preparing }
            check("Next two passages prepare during the first playing passage",generated.get()>=3 && engine.state.value.cursor!!.offset<220)
            check("Playing transport has no redundant status label",find("Reading aloud")==null)
            await("moving narration marker") { runCatching { JSONObject(js(reader,"leaf.narrationSnapshot()")).getInt("end")>0 }.getOrDefault(false) }
            val spoken=JSONObject(js(reader,"leaf.narrationSnapshot()"))
            SystemClock.sleep(500)
            val moved=JSONObject(js(reader,"leaf.narrationSnapshot()"))
            check("Narration advances within a clip instead of highlighting the whole passage",moved.getInt("start")>spoken.getInt("start") && moved.getInt("end")-moved.getInt("start")<50)
            val unchanged=js(reader,"""(() => {const e=document.querySelector('#leaf-flow');const before=e.textContent;
                const walker=document.createTreeWalker(e,NodeFilter.SHOW_TEXT,{acceptNode:n=>/^(SCRIPT|STYLE|NOSCRIPT)$/.test(n.parentElement?.tagName)?NodeFilter.FILTER_REJECT:NodeFilter.FILTER_ACCEPT});
                let flat='';while(walker.nextNode())flat+=walker.currentNode.data;
                const at=flat.indexOf('Hours');leaf.notes([{id:'comparison',passage:{start:at,end:at+5,quote:'Hours'}}],true);
                return e.textContent===before && CSS.highlights.get('leaf-notes').size===1 && getComputedStyle(document.querySelector('#leaf-narration')).pointerEvents==='none';})()""")
            check("Moving highlight preserves note anchors and text selection",unchanged=="true")
            shot("narration-following")
            await("reader reserved space") { reader.height<fullHeight-100 }
            val player=Rect(); find("Pause audiobook")!!.getBoundsInScreen(player)
            val origin=IntArray(2); runner.runOnMainSync { reader.getLocationOnScreen(origin) }
            val density=context.resources.displayMetrics.density
            check("Player reserves page height and enlarges the centered control",origin[1]+reader.height<=player.top && player.height()>=83*density)
            check("Player height is reduced to 128 dp",kotlin.math.abs((fullHeight-reader.height)/density-128)<2)
            val power=Rect(); find("Stop audiobook")!!.getBoundsInScreen(power)
            val forward=Rect(); find("Forward about 30 seconds")!!.getBoundsInScreen(forward)
            val cog=Rect(); find("Audiobook settings")!!.getBoundsInScreen(cog)
            check("Power sits at bottom right without overlapping skip",power.right>=reader.width-1 && power.bottom>=player.bottom && !Rect.intersects(power,forward))
            check("Settings keeps its target in the upper right corner",cog.right==power.right && cog.bottom<=power.top && cog.width()>=47*density)
            check("Reading status remains accessible without a visible label",find("Audiobook status")?.stateDescription?.toString()=="Reading aloud" && find("Reading aloud")==null)
            check("Forward and backward controls are present",find("Back about 30 seconds")!=null && find("Forward about 30 seconds")!=null)
            shot("buffered-player-active")
            tap("Pause audiobook"); val cursor=engine.state.value.cursor
            check("Stop remains available when paused",find("Stop audiobook")!=null)
            check("Paused transport has no redundant status label",find("Paused")==null)
            val stopped=JSONObject(js(reader,"leaf.narrationSnapshot()")).getDouble("progress")
            SystemClock.sleep(350)
            check("Pausing freezes the approximate word highlight",kotlin.math.abs(JSONObject(js(reader,"leaf.narrationSnapshot()")).getDouble("progress")-stopped)<.0001)
            val notice=context.getSystemService(android.app.NotificationManager::class.java).activeNotifications.first { it.id==31 }.notification
            check("Media notification omits the redundant paused label",notice.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)==null)
            runner.uiAutomation.executeShellCommand("cmd statusbar expand-notifications").close(); SystemClock.sleep(400)
            shot("cleanup-media-notification")
            runner.uiAutomation.executeShellCommand("cmd statusbar collapse").close(); SystemClock.sleep(300)
            tap("Forward about 30 seconds")
            await("seek forward") { engine.state.value.cursor!=cursor }
            check("Forward seek preserves pause",engine.state.value.paused)
            tap("Back about 30 seconds")
            await("seek back") { engine.state.value.cursor==cursor }
            check("Backward seek reuses cached audio",engine.state.value.paused)
            shot("buffered-player-paused")
            point(reader,reader.width*.55f,reader.height*.5f); tap("Audiobook")
            check("Active wheel shortcut opens audio settings without restarting",find("Audiobook playback speed")!=null && closed.get()==0)
            check("Open audio settings hides its repeated settings shortcut",find("Audiobook settings")==null)
            shot("buffered-player-settings")
            tap("Back to reading controls"); tap("Close reading controls"); tap("Resume audiobook")
            repeat(3) {
                point(reader,reader.width*.55f,reader.height*.5f); tap("Books")
                check("Narration continues in the book collection ${it+1}",engine.state.value.active)
                repeat(6) {
                    if(find(library.info(book).title)?.isVisibleToUser!=true) {
                        nodes().firstOrNull { it.isScrollable && !it.className.toString().contains("Horizontal") }
                            ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                        runner.waitForIdleSync(); SystemClock.sleep(200)
                    }
                }
                tap(library.info(book).title)
                await("reopened book ${it+1}") { find("Pause audiobook")!=null }
                reader=surface(activity!!) ?: error("Reopened reader is unavailable")
                await("reopened narration marker ${it+1}") { runCatching { JSONObject(js(reader,"leaf.narrationSnapshot()")).getInt("end")>0 }.getOrDefault(false) }
            }
            check("Repeated collection returns keep playback and its marker without a crash",engine.state.value.active)
            runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_HOME); SystemClock.sleep(700)
            check("Playback remains active after Home",engine.state.value.active && !engine.state.value.paused)
            runner.uiAutomation.adoptShellPermissionIdentity("android.permission.MEDIA_CONTENT_CONTROL")
            val sessions=context.getSystemService(android.media.session.MediaSessionManager::class.java).getActiveSessions(null)
            val controller=sessions.first { it.packageName==context.packageName }
            runner.uiAutomation.dropShellPermissionIdentity()
            check("Android exposes the book as an active media session",controller.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)==book.title)
            runner.uiAutomation.executeShellCommand("input keyevent 223").close(); SystemClock.sleep(400)
            val before=engine.state.value.cursor
            await("screen-off passage advance",18000) { engine.state.value.cursor!=before }
            check("Narration advances with the screen off",engine.state.value.active && !context.getSystemService(android.os.PowerManager::class.java).isInteractive)
            controller.transportControls.pause(); await("media pause") { engine.state.value.paused }
            check("Lock-screen media controls pause the player",engine.state.value.paused)
            controller.transportControls.play(); await("media resume") { !engine.state.value.paused }
            check("Lock-screen media controls resume the player",engine.state.value.active)
            val resumedCursor=engine.state.value.cursor
            await("resumed screen-off passage",18000) { engine.state.value.cursor!=resumedCursor }
            check("Playback advances after a screen-off resume",engine.state.value.active)
            runner.uiAutomation.executeShellCommand("input keyevent 224").close(); SystemClock.sleep(300)
            runner.runOnMainSync { context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            await("returned reader") { find("Pause audiobook")!=null }
            tap("Pause audiobook"); tap("Stop audiobook")
            await("session stopped") { !engine.state.value.active && closed.get()>0 }
            check("Stop releases synthesis and removes the player",find("Resume audiobook")==null)
            // Stop after narration has moved away from the original chapter and page. Removing
            // the player repaginates this same WebView and must preserve the exact word anchor.
            runner.runOnMainSync { engine.start(book,reader.speechSourceFactory(),SpeechCursor(1,5000)) }
            await("later narrated page") {
                library.place(book.id).chapter==1 && runCatching {
                    JSONObject(js(reader,"leaf.narrationSnapshot()")).getInt("start")>5000
                }.getOrDefault(false)
            }
            runner.runOnMainSync { engine.stop() }
            await("stopped word after player resize") {
                find("Pause audiobook")==null && reader.height==fullHeight && runCatching {
                    val mark=JSONObject(js(reader,"leaf.narrationSnapshot()"))
                    library.place(book.id).offset==mark.getInt("start") && mark.getInt("start")>=5000
                }.getOrDefault(false)
            }
            val stoppedWord=JSONObject(js(reader,"leaf.narrationSnapshot()"))
            val stoppedPlace=library.place(book.id)
            check("Stop retains the narrated chapter and its loaded page",stoppedPlace.chapter==1 && stoppedPlace.page==stoppedWord.getInt("page") && stoppedPlace.page>0)
            check("Stop captures the playback head and freezes its word",engine.state.value.playback?.let { !it.playing && !it.following }==true)
            SystemClock.sleep(600)
            check("Stopped marker stays fixed after layout settles",JSONObject(js(reader,"leaf.narrationSnapshot()")).getInt("start")==stoppedWord.getInt("start") && library.place(book.id)==stoppedPlace)
            shot("stopped-word-retained")
            val stoppedRecreation=runner.addMonitor(MainActivity::class.java.name,null,false)
            runner.runOnMainSync { activity!!.recreate() }
            activity=runner.waitForMonitorWithTimeout(stoppedRecreation,15000) as? MainActivity ?: error("Stopped reader recreation did not finish")
            runner.removeMonitor(stoppedRecreation)
            await("recreated stopped reader") { surface(activity!!)!=null }; reader=surface(activity!!)!!
            await("recreated stopped word") { runCatching { JSONObject(js(reader,"leaf.narrationSnapshot()")).getInt("start")==stoppedWord.getInt("start") }.getOrDefault(false) }
            check("Reopening retains the stopped word without restarting playback",!engine.state.value.active && find("Pause audiobook")==null && library.place(book.id).chapter==1)
            runner.runOnMainSync { reader.turn(1) }
            await("manual reading after stop") { library.place(book.id).page>stoppedPlace.page && engine.state.value.playback==null }
            check("Manual page turns take over from the stopped word",engine.state.value.playback==null && js(reader,"leaf.narrationSnapshot()") == "null")
            runner.runOnMainSync { engine.start(book,reader.speechSourceFactory(),SpeechCursor(2,6500)) }
            await("paused stop passage") { engine.state.value.playback?.chunk?.start?.chapter==2 && runCatching { JSONObject(js(reader,"leaf.narrationSnapshot()")).getInt("start")>=6500 }.getOrDefault(false) }
            runner.runOnMainSync { engine.pause() }
            // The WebView can still show the last moving frame after the engine has paused.
            await("paused stop marker") {
                val playback=engine.state.value.playback ?: return@await false
                !playback.playing && runCatching {
                    val marker=JSONObject(js(reader,"leaf.narrationSnapshot()"))
                    marker.getInt("start")>=6500 &&
                        kotlin.math.abs(marker.getDouble("progress")-playback.frame.toDouble()/playback.frames)<1e-6
                }.getOrDefault(false)
            }
            val pausedWord=JSONObject(js(reader,"leaf.narrationSnapshot()")).getInt("start")
            tap("Stop audiobook")
            await("paused stopped page resized") {
                val place=library.place(book.id)
                reader.height==fullHeight && place.chapter==2 && place.offset==pausedWord
            }
            check("Stopping paused playback keeps the same word across reflow",JSONObject(js(reader,"leaf.narrationSnapshot()")).getInt("start")==pausedWord)
            runner.runOnMainSync { engine.start(book,{
                val delegate=reader.speechSource(); var delivered=false
                object: SpeechSource {
                    override suspend fun next(cursor: SpeechCursor): SpeechChunk? = if(delivered) null else delegate.next(cursor).also { delivered=true }
                    override fun close()=delegate.close()
                }
            },SpeechCursor(2,10000)) }
            await("natural narration completion",20000) { engine.state.value.status=="Finished reading" }
            await("finished last word") { runCatching { JSONObject(js(reader,"leaf.narrationSnapshot()")).getDouble("progress")==1.0 }.getOrDefault(false) }
            val finishedWord=JSONObject(js(reader,"leaf.narrationSnapshot()")).getInt("start")
            tap("Dismiss audiobook message")
            await("finished reader resized") { reader.height==fullHeight && library.place(book.id).offset==finishedWord }
            check("Natural completion and dismissal keep the final word marked",JSONObject(js(reader,"leaf.narrationSnapshot()")).getInt("start")==finishedWord)
            checkReadDeadlines(engine,book)
            runner.runOnMainSync { engine.start(book,reader.speechSourceFactory(),SpeechCursor(0,0)) }
            await("replacement session") { engine.state.value.active && engine.state.value.cursor!=null }
            val recreation=runner.addMonitor(MainActivity::class.java.name,null,false)
            runner.runOnMainSync { activity!!.recreate() }
            activity=runner.waitForMonitorWithTimeout(recreation,15000) as? MainActivity ?: error("Reader recreation did not finish")
            runner.removeMonitor(recreation)
            await("recreated surface") { surface(activity!!)!=null }; reader=surface(activity!!)!!
            await("activity recreation") { find("Pause audiobook")!=null }
            check("Activity recreation retains the playing session",engine.state.value.active)
            runner.runOnMainSync { engine.pause() }
            tap("Stop audiobook")
            val pdfBook=library.books.first { it.format=="pdf" }
            runner.runOnMainSync { context.startActivity(Intent(context,MainActivity::class.java).setAction("dev.kalle.leaf.OPEN_PASSAGE")
                .putExtra("reading_book",pdfBook.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            await("PDF reader") { surface(activity!!)?.book?.id==pdfBook.id }; reader=surface(activity!!)!!
            await("PDF ready") { var ready=false; runner.runOnMainSync { ready=runCatching { reader.speechSourceFactory() }.isSuccess }; ready }
            point(reader,reader.width*.55f,reader.height*.5f); tap("Read aloud")
            await("PDF word marker",20000) {
                var marked=false
                runner.runOnMainSync { for(i in 0 until reader.childCount) (reader.getChildAt(i) as? PdfNotesLayer)?.let {
                    val boxes=PdfNotesLayer::class.java.getDeclaredField("speechBounds").apply { isAccessible=true }.get(it) as List<*>
                    marked=boxes.any { box -> box!=null }
                } }; marked
            }
            check("PDF speech resolves individual words to their document bounds",true)
            shot("narration-pdf")
            tap("Pause audiobook"); tap("Stop audiobook")
            val failure="The selected audiobook model could not be opened. Choose its folder again in Audiobook settings."
            val component=NarrationComponent.MODEL_ACCESS
            runner.runOnMainSync {
                engine.synthesizerFactory={ object: SpeechSynthesizer {
                    override fun load(model: NarrationModel,voice: NarrationVoice) {
                        throw NarrationProblem(component,IllegalStateException(failure))
                    }
                    override fun speak(text: String): FloatArray?=null
                    override fun cancel() {}
                    override fun close() {}
                } }
                engine.start(pdfBook,{ object: SpeechSource {
                    override suspend fun next(cursor: SpeechCursor): SpeechChunk?=null
                    override fun close() {}
                } },SpeechCursor(0,0))
            }
            await("local recovery message") { find(component.explanation)!=null && find("Restore model folder access")!=null }
            val errorBounds=Rect(); find(component.explanation)!!.getBoundsInScreen(errorBounds)
            check("Model recovery text keeps the full player width",errorBounds.width()>context.resources.displayMetrics.widthPixels*.8)
            tap("Details")
            await("original model failure details") { find(failure)!=null }
            tap("Hide details")
            shot("cleanup-player-error")
            tap("Audiobook settings")
            check("Error recovery opens settings without repeating its cog",find("Audiobook model folder")!=null && find("Audiobook settings")==null)
            shot("cleanup-player-error-settings")
            tap("Dismiss audiobook message")
            runner.uiAutomation.dropShellPermissionIdentity()
            return passed
        } finally {
            preparationObserved.countDown()
            runner.runOnMainSync { engine.stop(); engine.synthesizerFactory=savedFactory; activity?.finish() }
            runner.uiAutomation.executeShellCommand("input keyevent 224").close()
            runner.uiAutomation.dropShellPermissionIdentity()
            library.lastBook=savedLast; library.feel=savedFeel
            library.currentBook=savedCurrent; library.query=savedQuery; library.browseMode=savedMode; library.browsePath=savedPath
            library.activeShelf=savedShelf; library.browseSection=savedSection; library.shelfView=savedView
            val restore=prefs.edit().clear()
            saved.forEach { (k,v) -> when(v) { is String -> restore.putString(k,v); is Float -> restore.putFloat(k,v); is Boolean -> restore.putBoolean(k,v); is Int -> restore.putInt(k,v); is Long -> restore.putLong(k,v) } }; restore.commit()
        }
    }
    private fun checkReadDeadlines(engine: Audiobook, book: Book) {
        fun wakeHeld(): Boolean {
            val descriptor = runner.uiAutomation.executeShellCommand("dumpsys power")
            return android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().useLines { lines ->
                lines.any { "PARTIAL_WAKE_LOCK" in it && "Readwing:Audiobook" in it }
            }
        }
        for (scenario in listOf("first chapter", "lookahead", "stop")) {
            val reading = CountDownLatch(1)
            val closed = CountDownLatch(1)
            runner.runOnMainSync {
                engine.start(book, { object : SpeechSource {
                    override suspend fun next(cursor: SpeechCursor): SpeechChunk? {
                        if (scenario == "lookahead" && cursor.chapter == 0)
                            return SpeechChunk("A short passage.", cursor, SpeechCursor(1, 0))
                        reading.countDown()
                        return bookReadDeadline<SpeechChunk>(if (scenario == "stop") 15000 else 1500) { awaitCancellation() }
                    }
                    override fun close() { closed.countDown() }
                } }, SpeechCursor(0, 0))
            }
            check("Read begins during $scenario", reading.await(10, TimeUnit.SECONDS) && wakeHeld())
            if (scenario == "stop") runner.runOnMainSync { engine.stop() }
            check("Pipeline closes during $scenario", closed.await(10, TimeUnit.SECONDS))
            await("wake lock released during $scenario") { !wakeHeld() }
            val state = engine.state.value
            check("Inactive after $scenario", !state.active && !state.preparing && state.buffered == 0 &&
                if (scenario == "stop") state.error == null else state.problem == NarrationComponent.BOOK)
        }
    }

    fun playback(requireContinuity: Boolean=false): Int {
        val service=runner.uiAutomation.serviceInfo
        service.flags=service.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        runner.uiAutomation.serviceInfo=service
        val prefs=context.getSharedPreferences("leaf-audiobook",0); val saved=prefs.all.toMap()
        val folder=File(context.filesDir,"audio-check-models")
        val voice=JSONObject().put("uri",Uri.fromFile(File(folder,"voices/English/Wyatt_en-American_M_1.embedding.npy"))).put("name","Wyatt · American English")
        val real=JSONObject().put("uri",Uri.fromFile(File(folder,"backbone-ptq.gguf"))).put("name","ZONOS3-Mini")
            .put("decoder",Uri.fromFile(File(folder,"zac-keep2.gguf"))).put("voices",org.json.JSONArray().put(voice))
        val missing=JSONObject(real.toString()).put("uri",Uri.fromFile(File(folder,"missing.gguf"))).put("name","Missing test bundle")
        prefs.edit().clear().putString("models",org.json.JSONArray().put(real).put(missing).toString())
            .putString("selected",real.getString("uri")).putString("voice",voice.getString("uri")).putString("folderName","Test model folder").putFloat("speed",1f).commit()
        val library=Library(context); val savedLast=library.lastBook
        var activity: MainActivity?=null
        try {
            val book=runBlocking { library.scan(Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")) }.first { it.title=="The Quiet Hours" }
            library.lastBook=book.id; library.savePlace(book.id,Place())
            activity=runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            await("reader") { surface(activity!!)!=null }; val reader=surface(activity!!)!!
            await("page") { runCatching { JSONObject(js(reader,"leaf.snapshot()")).getInt("pages")>2 }.getOrDefault(false) }
            find("Got it")?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            point(reader,reader.width*.55f,reader.height*.5f); tap("Read aloud")
            await("playback controls") { find("Pause audiobook")!=null }; tap("Pause audiobook")
            check("Narration pauses while a passage is prepared",find("Resume audiobook")!=null)
            tap("Audiobook settings"); shot("player-paused-settings")
            check("Playback controls remain reachable inside settings",find("Resume audiobook")!=null && find("Audiobook model folder")!=null)
            tap("Resume audiobook")
            await("actual model playback",180000) { Audiobook.get(context).state.value.let { it.active && !it.preparing && it.cursor!=null } }
            check("Real model reaches audio playback in the reader",find("Pause audiobook")!=null)
            val underruns=java.util.concurrent.atomic.AtomicInteger()
            val observer=CoroutineScope(Dispatchers.Default).launch {
                var wasPreparing=false
                Audiobook.get(context).state.collect {
                    val preparing=it.active && it.preparing
                    if(preparing && !wasPreparing) underruns.incrementAndGet()
                    wasPreparing=preparing
                }
            }
            try {
                val first=Audiobook.get(context).state.value.cursor
                await("second continuous native passage",90000) { Audiobook.get(context).state.value.cursor!=first }
                val second=Audiobook.get(context).state.value.cursor
                await("third continuous native passage",90000) { Audiobook.get(context).state.value.cursor!=second }
                runner.sendStatus(0,Bundle().apply { putString("stream","Native continuity: ${underruns.get()} preparation gaps across three passages\n") })
                if(requireContinuity) check("Three real native passages play without returning to preparation",underruns.get()==0)
                else check("Real native playback advances and recovers across three passages",Audiobook.get(context).state.value.let { it.active && !it.preparing })
            } finally { observer.cancel() }
            tap("Pause audiobook")
            val before=library.place(book.id); SystemClock.sleep(600)
            check("Paused playback retains its passage",library.place(book.id)==before)
            val speed=nodes().firstOrNull { it.rangeInfo?.min==.5f && it.rangeInfo?.max==2f }
            require(speed?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,1.4f) })==true)
            await("speed") { kotlin.math.abs(AudioModels.get(context).state.value.speed-1.4f)<.001f }
            tap("Resume audiobook"); shot("player-active-settings")
            check("Playback resumes with an updated speed",find("Pause audiobook")!=null)
            tap("Pause audiobook"); tap("Stop audiobook")
            await("stopped") { find("Pause audiobook")==null && find("Resume audiobook")==null }
            check("Stop clears the playback controls without restarting",true)
            tap("Missing test bundle"); tap("Back to reading controls"); tap("Read aloud")
            await("missing model recovery") { find("Dismiss audiobook message")!=null }
            if(find("Audiobook model folder")==null) tap("Audiobook settings")
            shot("player-error-settings")
            check("Missing model error keeps folder recovery and dismissal visible",find("Audiobook model folder")!=null && find("Dismiss audiobook message")!=null)
            tap("Dismiss audiobook message"); tap("ZONOS3-Mini"); tap("Back to reading controls"); tap("Read aloud")
            await("new narration") { find("Pause audiobook")!=null }
            runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_HOME); SystemClock.sleep(700)
            runner.runOnMainSync { context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            await("returned reader") { find("Book page. Tap for reading controls. Swipe left for next page, right for previous page. Pinch to resize.")!=null }
            check("Background playback survives returning to the reader",find("Pause audiobook")!=null || find("Resume audiobook")!=null)
            runner.runOnMainSync { Audiobook.get(context).stop() }
            return passed
        } finally {
            activity?.let { runner.runOnMainSync { it.finish() } }; library.lastBook=savedLast
            val edit=prefs.edit().clear()
            saved.forEach { (k,v) -> when(v) { is String -> edit.putString(k,v); is Float -> edit.putFloat(k,v); is Boolean -> edit.putBoolean(k,v); is Int -> edit.putInt(k,v); is Long -> edit.putLong(k,v) } }
            edit.commit()
        }
    }
    private fun nativeSmoke() {
        val folder=File(context.filesDir,"audio-check-models")
        check("Real ZONOS3 test bundle is present",File(folder,"backbone-ptq.gguf").length()==663150624L)
        val h=ZonosNative.create()
        try {
            android.os.ParcelFileDescriptor.open(File(folder,"backbone-ptq.gguf"),android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { m ->
                android.os.ParcelFileDescriptor.open(File(folder,"zac-keep2.gguf"),android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { d -> ZonosNative.load(h,m.fd,d.fd) }
            }
            check("Real ZONOS3 backbone and decoder load via descriptors",true)
            val voice=readVoice(File(folder,"voices/English/Wyatt_en-American_M_1.embedding.npy").inputStream())
            val audio=ZonosNative.speak(h,"The morning was quiet, and sunlight filled the room. She opened her book and began to read.",voice)!!
            runner.sendStatus(0,Bundle().apply { putString("stream","Native samples=${audio.size} peak=${audio.filter { it.isFinite() }.maxOfOrNull { kotlin.math.abs(it) }} invalid=${audio.count { !it.isFinite() }}\n") })
            check("Real ZONOS3 produces finite non-silent speech",audio.size>4410 && audio.all { it.isFinite() } && audio.any { kotlin.math.abs(it)>.001f })
            val out=File(context.getExternalFilesDir(null),"verification/audiobook/zonos-smoke.wav")
            val pcm=ByteBuffer.allocate(audio.size*2+44).order(ByteOrder.LITTLE_ENDIAN)
            pcm.put("RIFF".toByteArray()); pcm.putInt(audio.size*2+36); pcm.put("WAVEfmt ".toByteArray()); pcm.putInt(16); pcm.putShort(1); pcm.putShort(1)
            pcm.putInt(44100); pcm.putInt(88200); pcm.putShort(2); pcm.putShort(16); pcm.put("data".toByteArray()); pcm.putInt(audio.size*2)
            audio.forEach { pcm.putShort((it.coerceIn(-1f,1f)*32767).toInt().toShort()) }; out.writeBytes(pcm.array())
            repeat(2) {
                val repeated=ZonosNative.speak(h,"The morning was quiet, and sunlight filled the room. She opened her book and began to read.",voice)!!
                check("Repeated native passage ${it+1} retains its samples",repeated.contentEquals(audio))
            }
            val longText="The Quiet Hours\nPassage 0. The room was quiet, and the last of the afternoon light rested on the open book. There was no need to hurry."
            val longAudio=ZonosNative.speak(h,longText,voice)!!
            check("Repeated long native passage retains its samples",ZonosNative.speak(h,longText,voice)!!.contentEquals(longAudio))
            listOf("Each page held a little more of the world, a path that could be found again, even after a long time away. She turned the page and began to read.\nPassage 1.","The room was quiet, and the last of the afternoon light rested on the open book. There was no need to hurry. Each page held a little more of the world, a path that could be found again, even after a long time away.").forEachIndexed { i,text ->
                val clip=ZonosNative.speak(h,text,voice)!!
                check("Long successive native passage ${i+1} remains usable",clip.isNotEmpty() && clip.all { it.isFinite() } && clip.any { kotlin.math.abs(it)>.001f })
            }
            val short=ZonosNative.speak(h,"A quiet morning.",voice)!!
            check("Short passages recover from near-silent generation",short.size>4410 && short.all { it.isFinite() } && short.any { kotlin.math.abs(it)>.001f })
            ZonosNative.cancel(h); check("Cancelled native generation produces no replay",ZonosNative.speak(h,"Do not speak this.",voice)==null)
        } finally { ZonosNative.close(h) }
    }
}

package dev.kalle.leaf

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.util.UUID

/** Bounded book-note workflow using both app processes, real selection and shared persistence. */
internal class BookNotesChecks(private val runner: Instrumentation) {
    private var passed = 0
    private val context get() = runner.targetContext
    private var activePackage = "dev.kalle.leaf"
    private fun check(name: String, condition: Boolean) {
        check(condition) { name }; passed++
        runner.sendStatus(0, Bundle().apply { putString("stream", "PASS $name\n") })
    }
    private fun await(name: String, timeout: Long=12000, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeout
        while (SystemClock.uptimeMillis() < deadline) {
            if (predicate()) return
            SystemClock.sleep(100)
        }
        error("Timed out: $name")
    }
    private fun nodes(): List<AccessibilityNodeInfo> {
        if(Build.VERSION.SDK_INT>=33) runner.uiAutomation.clearCache()
        val service = runner.uiAutomation.serviceInfo
        service.flags = service.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        runner.uiAutomation.serviceInfo = service
        fun walk(n: AccessibilityNodeInfo): List<AccessibilityNodeInfo> = listOf(n) + (0 until n.childCount).flatMap { n.getChild(it)?.let(::walk).orEmpty() }
        return runner.uiAutomation.windows.mapNotNull { it.root }.filter {
            it.packageName?.toString() == activePackage
        }.flatMap(::walk)
    }
    private fun find(label: String) = nodes().firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label }
    private fun tap(label: String) {
        await(label) { find(label)?.isVisibleToUser == true }
        val found = find(label)!!
        var action: AccessibilityNodeInfo? = found
        while (action != null && !action.isClickable) action = action.parent
        if (action?.performAction(AccessibilityNodeInfo.ACTION_CLICK) != true) {
            val r = Rect(); found.getBoundsInScreen(r)
            val t = SystemClock.uptimeMillis()
            runner.uiAutomation.injectInputEvent(MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,r.exactCenterX(),r.exactCenterY(),0),true)
            runner.uiAutomation.injectInputEvent(MotionEvent.obtain(t,t+65,MotionEvent.ACTION_UP,r.exactCenterX(),r.exactCenterY(),0),true)
        }
        runner.waitForIdleSync(); SystemClock.sleep(350)
    }
    private fun text(value: String, label: String? = null) {
        fun field(): AccessibilityNodeInfo? {
            if (label != null) {
                var node = find(label)
                while (node != null && !node.isEditable) node = node.parent
                return node
            }
            return nodes().firstOrNull { it.isEditable && it.isFocused }
        }
        await("Editable field") { field() != null }
        val field = field()!!
        check(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }))
        runner.waitForIdleSync(); SystemClock.sleep(300)
    }
    private lateinit var book: Book
    private fun call(method: String, values: Bundle=Bundle()): Bundle {
        values.putInt("version",1); values.putString("book",book.id); values.putString("title",book.title)
        return context.contentResolver.call(Uri.parse(BookNotesWire.URI),method,null,values)!!
    }
    private fun rows()=BookNotesWire.decode(call("notesRead").getString("items","[]"))
    private fun surface(activity: MainActivity): ReaderSurface? {
        fun walk(v: android.view.View): ReaderSurface? {
            if(v is ReaderSurface) return v
            if(v is android.view.ViewGroup) for(i in 0 until v.childCount) walk(v.getChildAt(i))?.let { return it }
            return null
        }
        var result: ReaderSurface?=null
        runner.runOnMainSync { result=walk(activity.window.decorView) }; return result
    }
    private fun js(reader: ReaderSurface,code: String): String {
        var result="null"; val done=java.util.concurrent.CountDownLatch(1)
        runner.runOnMainSync { (reader.getChildAt(0) as android.webkit.WebView).evaluateJavascript(code) { result=it; done.countDown() } }
        require(done.await(8,java.util.concurrent.TimeUnit.SECONDS)); return result
    }
    private fun point(reader: ReaderSurface,x: Float,y: Float,hold: Boolean=false) {
        val origin=IntArray(2); runner.runOnMainSync { reader.getLocationOnScreen(origin) }
        val t=SystemClock.uptimeMillis()
        runner.uiAutomation.injectInputEvent(MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,origin[0]+x,origin[1]+y,0),true)
        if(hold) SystemClock.sleep(850)
        runner.uiAutomation.injectInputEvent(MotionEvent.obtain(t,SystemClock.uptimeMillis()+60,MotionEvent.ACTION_UP,origin[0]+x,origin[1]+y,0),true)
        runner.waitForIdleSync(); SystemClock.sleep(350)
    }
    private fun shot(name: String) {
        val dir=File(context.getExternalFilesDir(null),"verification/book-notes").apply { mkdirs() }
        runner.uiAutomation.takeScreenshot()?.let { bmp ->
            File(dir,"$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }; bmp.recycle()
        }
    }
    private fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(runner.uiAutomation.executeShellCommand(command))
        .bufferedReader().use { it.readText() }
    private fun key(code: Int) {
        shell("input keyevent $code")
    }
    /** The native WebView can replace its action mode when a handle is released. */
    fun wordActions(): Int {
        require(Build.MODEL.contains("sdk",true) || Build.FINGERPRINT.contains("generic")) { "Dedicated emulator only" }
        runner.uiAutomation.adoptShellPermissionIdentity()
        val library = Library(context)
        val root = Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")
        val fixtures = kotlinx.coroutines.runBlocking { library.scan(root) }.filter { it.root == root.toString() }
        val originalBook = library.lastBook
        val names = listOfNotNull("The Quiet Hours.epub", "Field Notes.pdf".takeIf { Build.VERSION.SDK_INT >= 35 })
        for (name in names) {
            val item = fixtures.first { it.filename == name }
            val oldPlace = library.place(item.id)
            val oldStyle = library.style(item.id)
            library.savePlace(item.id, Place())
            library.saveStyle(item.id, ReadingStyle(dark = item.format == "pdf"))
            library.lastBook = item.id
            val activity = runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            try {
                await("Reader ready") { library.place(item.id).started && surface(activity) != null }
                val reader = surface(activity)!!
                if (item.format == "epub") {
                    await("Pagination") { js(reader,"!!window.leaf && leaf.snapshot().pages > 1") == "true" }
                    val word = org.json.JSONObject(js(reader, """(() => {
                        const node = document.querySelector('#leaf-flow p').firstChild;
                        const start = node.data.indexOf('room'), r = document.createRange();
                        r.setStart(node,start); r.setEnd(node,start + 4);
                        const b = r.getBoundingClientRect();
                        return {x:b.x+b.width/2,y:b.y+b.height/2};
                    })()"""))
                    val d = context.resources.displayMetrics.density
                    point(reader, word.getDouble("x").toFloat()*d, word.getDouble("y").toFloat()*d, true)
                    await("Single word actions") { find("Comment") != null }
                    val rect = org.json.JSONObject(js(reader, "getSelection().getRangeAt(0).getBoundingClientRect().toJSON()"))
                    val origin = IntArray(2)
                    runner.runOnMainSync { reader.getLocationOnScreen(origin) }
                    val x = origin[0] + ((rect.getDouble("right")+10)*d).toInt()
                    val y = origin[1] + ((rect.getDouble("bottom")+10)*d).toInt()
                    shell("input swipe $x $y ${x+(50*d).toInt()} $y 650")
                    await("Extended selection") { js(reader, "getSelection().toString().trim().length>4") == "true" }
                    runner.waitForIdleSync()
                    SystemClock.sleep(400)
                } else {
                    val scale = minOf(reader.width/420f, reader.height/600f)
                    point(reader, (reader.width-420*scale)/2+60*scale, (reader.height-600*scale)/2+50*scale, true)
                }
                await("Selection actions") { find("Comment") != null && find("Search") != null }
                check("$name shows all six actions", SelectionAction.entries.all { find(it.label) != null })
                shot("word-actions-${item.format}")
                tap("Define")
                await("Definition sheet") { find("Close definition") != null }
                tap("Close definition")
                await("Menu dismissed") { find("Close definition") == null && find("Comment") == null }
                check("$name stays on the page", library.place(item.id).page == 0 && find("Close reading controls") == null)
            } finally {
                runner.runOnMainSync { activity.finish() }
                runner.waitForIdleSync()
                library.savePlace(item.id, oldPlace)
                library.saveStyle(item.id, oldStyle)
                library.lastBook = originalBook
            }
        }
        return passed
    }
    fun wholeBookPages(): Int {
        runner.uiAutomation.adoptShellPermissionIdentity()
        val library=Library(context)
        val books=kotlinx.coroutines.runBlocking { library.scan(Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")) }
        book=books.first { it.title=="The Quiet Hours" }
        check("EPUB 3 navigation overrides repeated document titles",Epub.open(context,book).chapters.map { it.title }==listOf("Chapter 1","Chapter 2","Chapter 3"))
        val other=books.first { it.format=="epub" && it.id!=book.id && !it.filename.startsWith("Broken") }
        check("EPUB 2 NCX navigation titles are read",Epub.open(context,other).chapters.map { it.title }==listOf("Chapter 1","Chapter 2"))
        val original=rows()
        call("notesApply",Bundle().apply { putString("token",UUID.randomUUID().toString()); putString("before",BookNotesWire.encode(original)); putString("after","[]") })
        library.savePlace(book.id,Place()); library.saveStyle(book.id,ReadingStyle(dark=false)); library.lastBook=book.id
        val activity=runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            await("Measured whole book",30000) { surface(activity)?.bookPages()?.ready==true || surface(activity)?.bookPages()?.error!=null }
            val reader=surface(activity)!!; val measured=reader.bookPages()
            check("All unequal sections are counted without navigating the reader",measured.ready && measured.sectionPages.distinct().size>1 && library.place(book.id).chapter==0)
            check("Total includes every section",measured.total==measured.sectionPages.sum())
            runner.runOnMainSync { reader.jumpBookPage(measured.sectionPages.first()+2) }
            await("Global page destination") { library.place(book.id).chapter==1 && library.place(book.id).page==2 }
            check("Whole-book page navigates to the correct section and local page",true)
            runner.runOnMainSync { reader.jumpChapter(1) }
            await("Second section loaded") { library.place(book.id).chapter==1 && library.place(book.id).page==0 }
            val j=org.json.JSONObject(js(reader,"""(() => {const s=getSelection(),r=document.createRange(),n=document.querySelector('#leaf-flow p').firstChild;r.setStart(n,0);r.setEnd(n,7);s.removeAllRanges();s.addRange(r);const p=leaf.selection();s.removeAllRanges();return p;})()"""))
            val passage=BookNotesWire.Passage(1,j.getInt("start"),j.getInt("end"),j.getString("quote"),1,library.place(book.id).fraction*100.0)
            val entry=BookNotesWire.Entry(UUID.randomUUID().toString(),"Keep my thought",passage)
            val client=BookNotesLink.get(context,book)
            client.put(entry)
            val expected=measured.sectionPages.first()+1
            await("Old note page corrected",30000) { rows().any { it.id==entry.id && it.passage?.bookPage==expected } }
            val corrected=rows().first { it.id==entry.id }
            check("Existing section-page references become whole-book pages",corrected.passage!!.pageNumber==expected && expected>corrected.passage!!.page)
            check("Page correction preserves thought, quote and text anchor",corrected.text==entry.text && corrected.passage!!.copy(bookPage=null,percent=entry.passage!!.percent)==entry.passage)
            client.open(entry.id); activePackage="dev.kalle.aichat"
            await("Sir Knote whole-book page") { find("Page $expected, ${"%.1f".format(java.util.Locale.US,corrected.passage!!.percent)} percent. Open passage in Readwing")!=null }
            check("Sir Knote shows the whole-book page in its reference column",find(expected.toString())!=null)
            shot("whole-book-sir-knote")
            tap("Page $expected, ${"%.1f".format(java.util.Locale.US,corrected.passage!!.percent)} percent. Open passage in Readwing"); activePackage="dev.kalle.leaf"
            await("Whole-book reference returns to its passage") { runner.uiAutomation.rootInActiveWindow?.packageName=="dev.kalle.leaf" && library.place(book.id).chapter==1 }
            val returned=surface(activity)!!
            runner.runOnMainSync { returned.changeStyle(library.style(book.id).copy(textSp=30f)) }
            await("Recount after reflow",30000) { returned.bookPages().ready && returned.bookPages().sectionPages.first()>measured.sectionPages.first() }
            val resized=returned.bookPages().sectionPages.first()+1
            await("Reflow updates saved note page",30000) { rows().firstOrNull { it.id==entry.id }?.passage?.bookPage==resized }
            check("Font changes recalculate the book page without moving the note anchor",rows().first { it.id==entry.id }.passage!!.start==passage.start)
            runner.runOnMainSync { returned.changeStyle(library.style(book.id).copy(textSp=21f)) }
            await("Original pagination restored",30000) { returned.bookPages().ready && returned.bookPages().sectionPages==measured.sectionPages }
        } finally {
            runner.runOnMainSync { activity.finish() }
            val current=rows()
            call("notesApply",Bundle().apply { putString("token",UUID.randomUUID().toString()); putString("before",BookNotesWire.encode(current)); putString("after",BookNotesWire.encode(original)) })
        }
        return passed
    }
    fun prioryPages(): Int {
        runner.uiAutomation.adoptShellPermissionIdentity()
        val file=File(context.getExternalFilesDir(null),"priory-check.epub")
        require(file.exists()) { "Push the private Priory check EPUB to the dedicated emulator first" }
        val library=Library(context); val last=library.lastBook
        book=Book("priory-whole-pages-check",Uri.fromFile(file).toString(),"private-check",file.name,"The Priory of the Orange Tree",format="epub",modified=file.lastModified(),size=file.length())
        val disk=File(context.filesDir,"library.json"); val saved=disk.takeIf { it.exists() }?.readBytes()
        Library::class.java.getDeclaredMethod("persist",List::class.java).apply { isAccessible=true }.invoke(library,library.books+book)
        library.saveStyle(book.id,ReadingStyle(dark=false)); library.savePlace(book.id,Place()); library.lastBook=book.id
        val activity=runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            await("Priory metadata",30000) { surface(activity)?.chapterTitles()?.size==100 }
            val reader=surface(activity)!!
            val titles=reader.chapterTitles()
            check("Priory's 100 sections use its authored navigation names",titles.containsAll(listOf("Maps","One","Two","I: Stories of Old")))
            await("Priory whole-book pagination",120000) { reader.bookPages().ready || reader.bookPages().error!=null }
            val pages=reader.bookPages()
            check("Priory is paginated across all 100 sections",pages.ready && pages.sectionPages.size==100)
            runner.sendStatus(0,Bundle().apply { putString("stream","Priory: ${pages.total} book pages at 21sp; ${pages.sectionPages.size} sections.\n") })
            val chapter=titles.indexOf("One")
            runner.runOnMainSync { reader.jumpChapter(chapter) }
            await("Priory chapter One") { library.place(book.id).chapter==chapter && library.place(book.id).page==0 }
            point(reader,reader.width*.5f,reader.height*.6f); tap("Chapters")
            await("Numbered Priory section") { find("One, page ${pages.page(chapter,0)}")!=null }
            check("Priory Contents shows section numbers beside real titles",find("One")!=null && find("Book page number")!=null)
            shot("priory-numbered-sections")
        } finally {
            runner.runOnMainSync { activity.finish() }
            if(saved!=null) disk.writeBytes(saved) else disk.delete()
            library.lastBook=last
        }
        return passed
    }
    fun gallery(): Int {
        runner.uiAutomation.adoptShellPermissionIdentity()
        val library=Library(context)
        book=kotlinx.coroutines.runBlocking { library.scan(Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")) }.first { it.title=="The Quiet Hours" }
        val entries=rows(); require(entries.size>=2)
        val entry=entries.first()
        library.lastBook=book.id
        val activity=runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            await("Gallery reader") { surface(activity)!=null && library.place(book.id).started }
            BookNotesLink.get(context,book).open(entry.id); activePackage="dev.kalle.aichat"
            await("Two thoughts in Sir Knote") { find(entry.text)!=null }
            tap(entry.text)
            shot("sir-knote-two-comments-active")
            check("Two book comments remain visible beside page references",find(entries[1].text)!=null)
            key(KeyEvent.KEYCODE_BACK)
            tap("Page ${entry.passage!!.page}, ${"%.1f".format(java.util.Locale.US,entry.passage!!.percent)} percent. Open passage in Readwing")
            activePackage="dev.kalle.leaf"
            await("Gallery return") { runner.uiAutomation.rootInActiveWindow?.packageName=="dev.kalle.leaf" && find("Book page. Tap for reading controls. Swipe left for next page, right for previous page. Pinch to resize.")!=null && surface(activity)!=null }
            val reader=surface(activity)!!
            await("Gallery highlight") { js(reader,"CSS.highlights.get('leaf-notes')?.size > 0")=="true" }
            val spot=org.json.JSONObject(js(reader,"""(() => { const r=[...[...CSS.highlights.get('leaf-notes')][0].getClientRects()].find(r=>r.width>1&&r.height>1); return {x:r.left+4,y:r.top+r.height/2}; })()"""))
            val density=context.resources.displayMetrics.density
            point(reader,spot.getDouble("x").toFloat()*density,spot.getDouble("y").toFloat()*density)
            await("Gallery popup") { find("Passage comment")!=null }
            tap("Passage comment")
            shot("reading-comment-keyboard")
            tap("Comment options"); shot("comment-options-keyboard")
            tap("Delete comment")
            await("Deletion recovery") { find("Undo")!=null }
            tap("Undo")
            await("Comment restored") { rows().any { it.id==entry.id } && find("Passage comment")!=null }
            check("Reading comment deletion has local Undo",rows().any { it.id==entry.id })
        } finally { runner.runOnMainSync { activity.finish() } }
        return passed
    }
    @android.annotation.SuppressLint("NewApi")
    fun runPdf(): Int {
        require(Build.VERSION.SDK_INT>=35)
        runner.uiAutomation.adoptShellPermissionIdentity()
        val library=Library(context)
        book=kotlinx.coroutines.runBlocking { library.scan(Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")) }.first { it.format=="pdf" }
        library.savePlace(book.id,Place()); library.saveStyle(book.id,ReadingStyle(dark=false)); library.lastBook=book.id
        val activity=runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            await("PDF ready") { library.place(book.id).started && surface(activity)!=null }
            val reader=surface(activity)!!
            runner.waitForIdleSync(); SystemClock.sleep(700)
            // FixtureProvider draws the PDF title at (32,60) on a 420x600 page.
            val scale=minOf(reader.width/420f,reader.height/600f)
            val location=Pair((reader.width-420*scale)/2+60*scale,(reader.height-600*scale)/2+50*scale)
            point(reader,location.first,location.second,true)
            try { await("PDF text selection actions") { find("Define")!=null && find("Search")!=null } } catch(e: Exception) {
                shot("pdf-selection-failed")
                fun field(target: Any,name: String): Any? = target.javaClass.getDeclaredField(name).apply { isAccessible=true }.get(target)
                val layer=reader.getChildAt(1)
                error("PDF selection at $location, reader=${reader.width}x${reader.height}, held=${field(reader,"pdfHeld")}, dragged=${field(reader,"dragged")}, touch=${field(reader,"touchX")},${field(reader,"touchY")}, selected=${field(layer,"selected")}, pdf=${field(layer,"pdfWidth")}x${field(layer,"pdfHeight")}, zoom=${field(layer,"zoom")}")
            }
            check("PDF holding selects embedded text",find("Close reading controls")==null)
            shot("pdf-selection")
            tap("Copy")
            await("PDF clipboard") { context.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.isNotBlank()==true }
            check("PDF Copy puts selected text on the clipboard",true)
            point(reader,location.first,location.second,true); tap("Comment")
            await("PDF comment editor") { find("Passage comment")!=null }
            text("A PDF thought","Passage comment")
            await("PDF shared comment") { rows().any { it.text=="A PDF thought" } }
            val entry=rows().first { it.text=="A PDF thought" }
            check("PDF comment captures actual document page and quote",entry.passage?.page==1 && entry.passage!!.quote.isNotBlank())
            shot("pdf-comment")
            key(KeyEvent.KEYCODE_BACK); SystemClock.sleep(400); tap("Close comment")
            SystemClock.sleep(500)
            point(reader,location.first,location.second)
            await("PDF saved highlight") { find("Passage comment")!=null }
            check("PDF highlight opens its saved thought",find("A PDF thought")!=null)
        } finally { runner.runOnMainSync { activity.finish() } }
        return passed
    }
    fun run(): Int {
        require(Build.MODEL.contains("sdk",true) || Build.FINGERPRINT.contains("generic")) { "Dedicated emulator only" }
        runner.uiAutomation.adoptShellPermissionIdentity()
        val library=Library(context)
        book=kotlinx.coroutines.runBlocking { library.scan(Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")) }.first { it.title=="The Quiet Hours" }
        library.savePlace(book.id,Place()); library.saveStyle(book.id,ReadingStyle(dark=false)); library.lastBook=book.id
        val initial=rows()
        call("notesApply",Bundle().apply { putString("token",UUID.randomUUID().toString()); putString("before",BookNotesWire.encode(initial)); putString("after","[]") })
        val prefs=context.getSharedPreferences("leaf-book-notes",0); prefs.edit().clear().commit()
        val activity=runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            await("EPUB loaded") { library.place(book.id).started && surface(activity)!=null }
            val reader=surface(activity)!!
            await("WebView layout") { js(reader,"!!window.leaf && window.leaf.snapshot().pages > 1")=="true" }
            val noteTitle=call("notesRead").getString("title")!!
            val chooserTitle="Existing reading note ${UUID.randomUUID().toString().take(6)}"
            val note=call("notesRead").getString("note")
            check("One book has one stable Sir Knote note",note==call("notesRead").getString("note"))
            point(reader,reader.width*.5f,reader.height*.6f)
            await("Tap opens wheel") { find("Notes")!=null }
            check("Ordinary taps retain the reading wheel",find("Settings")!=null)
            tap("Close reading controls")
            val spot=org.json.JSONObject(js(reader,"""(() => {
                const node=[...document.querySelectorAll('#leaf-flow p')].find(p=>p.textContent.trim().length>20).firstChild;
                const r=document.createRange(); r.setStart(node,1); r.setEnd(node,5); const b=r.getBoundingClientRect();
                return {x:(b.left+b.right)/2,y:(b.top+b.bottom)/2};
            })()"""))
            val density=context.resources.displayMetrics.density
            point(reader,spot.getDouble("x").toFloat()*density,spot.getDouble("y").toFloat()*density,true)
            await("Long press selects text") { js(reader,"!window.getSelection().isCollapsed")=="true" }
            await("Word actions") { find("Define") != null && find("Search") != null }
            shot("selection-before-check")
            check("Holding text does not open the wheel",find("Close reading controls")==null)
            check("Selection exposes Define and Search",find("Define")!=null && find("Search")!=null)
            shot("selection")
            val copied=js(reader,"getSelection().toString()")
            tap("Copy")
            check("EPUB Copy preserves selected text",context.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()==org.json.JSONTokener(copied).nextValue())
            point(reader,spot.getDouble("x").toFloat()*density,spot.getDouble("y").toFloat()*density,true)
            tap("Comment")
            await("Comment editor") { find("Passage comment")!=null }
            await("New comment receives typing focus") { nodes().any { it.isEditable && it.isFocused } }
            runner.sendStringSync("A thought worth keeping")
            runner.waitForIdleSync()
            check("Typing starts immediately in the new comment",find("A thought worth keeping")!=null)
            await("Automatic cross-app save") { rows().any { it.text=="A thought worth keeping" } }
            val entry=rows().first { it.text=="A thought worth keeping" }
            check("Comment retains the selected quote and text anchor",entry.passage!!.end>entry.passage!!.start && entry.passage!!.quote.isNotBlank())
            shot("reading-comment")
            key(KeyEvent.KEYCODE_BACK); SystemClock.sleep(300)
            tap("Close comment")
            await("Highlight painted") { js(reader,"CSS.highlights.get('leaf-notes').size > 0")=="true" }
            check("Highlights stay out of publication text",js(reader,"document.querySelectorAll('#leaf-flow mark').length")=="0")
            val bounds=org.json.JSONObject(js(reader,"""(() => { const r=[...[...CSS.highlights.get('leaf-notes')][0].getClientRects()].find(r=>r.width>1&&r.height>1); return {x:r.left+4,y:r.top+r.height/2}; })()"""))
            point(reader,bounds.getDouble("x").toFloat()*density,bounds.getDouble("y").toFloat()*density)
            try { await("Tap highlight") { find("Passage comment")!=null } } catch(e: Exception) {
                shot("highlight-failed")
                error("Highlight tap: " + js(reader,"JSON.stringify({selected:!getSelection().isCollapsed,hit:leaf.hit(${bounds.getDouble("x")},${bounds.getDouble("y")}),snapshot:leaf.snapshot()})")+" labels="+nodes().mapNotNull { it.contentDescription ?: it.text })
            }
            check("Tapping a faint highlight opens its comment",find("A thought worth keeping")!=null)
            tap("Open book note in Sir Knote"); activePackage="dev.kalle.aichat"
            await("Sir Knote book editor") { find("A thought worth keeping")!=null }
            check("Sir Knote displays page and percentage with quote",find(entry.passage!!.page.toString())!=null && find("“${entry.passage!!.quote}”")!=null)
            shot("sir-knote")
            text("Edited in Sir Knote","A thought worth keeping")
            await("Sir Knote edits shared note") { rows().any { it.text=="Edited in Sir Knote" } }
            check("Editing in Sir Knote preserves the passage",rows().first().passage==entry.passage)
            tap("Save and return to notes")
            tap("New note")
            await("New text note") { nodes().count { it.isEditable }>=2 }
            text(chooserTitle,"Title")
            text("Earlier thoughts","Write…")
            tap("Save and return to notes")
            tap(noteTitle)
            val label="Page ${entry.passage!!.page}, ${"%.1f".format(java.util.Locale.US,entry.passage!!.percent)} percent. Open passage in Readwing"
            tap(label); activePackage="dev.kalle.leaf"
            await("Return to passage") { find("Book page. Tap for reading controls. Swipe left for next page, right for previous page. Pinch to resize.")!=null }
            await("Shared editor refresh") { BookNotesLink.get(context,book).state.value.entries.any { it.text=="Edited in Sir Knote" } }
            check("Page link returns to the same book",library.lastBook==book.id && library.place(book.id).chapter==entry.passage!!.chapter)
            val client=BookNotesLink.get(context,book)
            val other=entry.copy(id=UUID.randomUUID().toString(),text="Second thought")
            val before=rows()
            val op=Bundle().apply { putString("token","receipt-check-${UUID.randomUUID()}"); putString("before",BookNotesWire.encode(before)); putString("after",BookNotesWire.encode(before+other)) }
            call("notesApply",op); call("notesApply",op)
            check("Receipt prevents duplicate comment replay",rows().count { it.id==other.id }==1)
            await("Reader receives the extra comment") { client.state.value.entries.any { it.id==other.id } }
            shell("pm disable-user --user 0 dev.kalle.aichat")
            client.refresh()
            await("Sir Knote is unavailable") { client.state.value.error!=null }
            client.put(other.copy(text="Offline thought"))
            await("Durable offline queue") { client.state.value.error!=null && prefs.getString("${book.id}:queue","[]")!="[]" }
            check("Unavailable Sir Knote retains editable local comments",client.state.value.entries.any { it.text=="Offline thought" })
            shell("pm enable dev.kalle.aichat"); client.refresh()
            await("Offline replay") { client.state.value.error==null && !client.state.value.pending }
            check("Reconnection saves offline edits once",rows().count { it.text=="Offline thought" }==1)
            val returned=surface(activity)!!
            point(returned,returned.width*.5f,returned.height*.65f); tap("Notes")
            tap("Show book comments")
            await("Hide highlights") { js(returned,"CSS.highlights.get('leaf-notes').size")=="0" }
            check("Wheel can hide comments without deleting them",rows().size==2)
            tap("Show book comments")
            await("Show highlights") { js(returned,"CSS.highlights.get('leaf-notes').size > 0")=="true" }
            shot("wheel-notes")
            check("Wheel exposes note linking",find("Link an existing Sir Knote note…")!=null)
            tap("Link an existing Sir Knote note…")
            await("Existing note selection") { find("Find a note")!=null }
            shot("note-selection")
            tap("Close note selection")
            check("Cancelling note selection preserves the link",client.state.value.noteId==note)
            tap("Link an existing Sir Knote note…")
            text(chooserTitle,"Find a note")
            tap("Link note $chooserTitle")
            await("Selected note linked") { client.state.value.noteId!=note && client.state.value.title==chooserTitle }
            check("Wheel links the selected existing note and retains book comments",rows().size==2)
            shot("returned-to-reading")
        } finally {
            shell("pm enable dev.kalle.aichat")
            runner.runOnMainSync { activity.finish() }
        }
        return passed
    }
}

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

/** Runs only on the dedicated emulator; uses the actual two app processes and their public UI. */
internal class BooksLinkChecks(private val runner: Instrumentation) {
    private var passed = 0
    private val context get() = runner.targetContext
    private var activePackage = "dev.kalle.leaf"
    private fun check(name: String, condition: Boolean) {
        check(condition) { name }; passed++
        runner.sendStatus(0, Bundle().apply { putString("stream", "PASS $name\n") })
    }
    private fun await(name: String, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 12000
        while (SystemClock.uptimeMillis() < deadline) {
            if (predicate()) return
            SystemClock.sleep(100)
        }
        error("Timed out: $name")
    }
    private fun nodes(): List<AccessibilityNodeInfo> {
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
    private fun call(method: String, values: Bundle = Bundle()): List<BooksWire.Row> {
        values.putInt("version",1)
        val result = context.contentResolver.call(Uri.parse(BooksWire.URI),method,null,values)!!
        return BooksWire.decode(result.getString("items","[]"))
    }
    private fun apply(before: List<BooksWire.Row>, after: List<BooksWire.Row>) = call("apply", Bundle().apply {
        putString("token",UUID.randomUUID().toString()); putString("before",BooksWire.encode(before)); putString("after",BooksWire.encode(after))
    })
    private fun shot(name: String) {
        val dir=File(context.getExternalFilesDir(null),"verification/books-link").apply { mkdirs() }
        runner.uiAutomation.takeScreenshot()?.let { bmp ->
            File(dir,"$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }; bmp.recycle()
        }
    }
    private fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(runner.uiAutomation.executeShellCommand(command))
        .bufferedReader().use { it.readText() }
    private fun key(code: Int) {
        shell("input keyevent $code")
    }
    fun run(): Int {
        require(Build.MODEL.contains("sdk",true) || Build.FINGERPRINT.contains("generic")) { "Use the dedicated emulator" }
        var activity: MainActivity? = null
        try {
            val remote = call("read")
            apply(remote,emptyList())
            val prefs=context.getSharedPreferences("leaf-state",0)
            val editor=prefs.edit()
            prefs.all.keys.filter { it.startsWith("books-link-") }.forEach { editor.remove(it) }
            val initial=listOf(ReadingWish("bridge-a","From Readwing"),ReadingWish("bridge-b","Already got this",true))
            editor.putString("books-to-get",BooksWire.encode(initial.wire())).commit()
            val library=Library(context); library.lastBook=null
            val link=library.bookListLink
            await("Initial local migration") { link.state.value.connected && call("read").map { it.id } == initial.map { it.id } }
            check("Existing Readwing items migrate with their IDs and checkmarks",call("read")==initial.wire())
            call("connect",Bundle().apply { putString("token",prefs.getString("books-link-token",null)); putString("items",BooksWire.encode(initial.wire())) })
            check("Reconnecting does not duplicate migrated occurrences",call("read").size==2)
            activity=runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            tap("Settings")
            for (label in listOf("Books to get", "Add book")) {
                repeat(5) {
                    if (find(label)?.isVisibleToUser != true) {
                        nodes().firstOrNull { it.isScrollable && it.className == "android.widget.ScrollView" }
                            ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                        runner.waitForIdleSync(); SystemClock.sleep(300)
                    }
                }
                tap(label)
            }
            text("Added in Readwing")
            key(KeyEvent.KEYCODE_ENTER); runner.waitForIdleSync(); SystemClock.sleep(300)
            await("Readwing UI save") { call("read").any { it.text=="Added in Readwing" } }
            check("Typing in Readwing writes through the real provider",call("read").any { it.text=="Added in Readwing" })
            key(KeyEvent.KEYCODE_BACK); SystemClock.sleep(300)
            shot("readwing")

            activePackage = "dev.kalle.aichat"
            context.startActivity(Intent(Intent.ACTION_MAIN).setClassName("dev.kalle.aichat","dev.kalle.aichat.MainActivity")
                .addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            await("Linked note overview") { find("Books to get") != null || find("Reading wishlist") != null }
            tap(if (find("Reading wishlist") != null) "Reading wishlist" else "Books to get")
            await("Sir Knote items") { find("Added in Readwing")!=null }
            check("Sir Knote opens the same real list",find("From Readwing")!=null)
            text("Reading wishlist","Title")
            tap("Note options")
            await("Pin options") { find("Pin") != null || find("Unpin") != null }
            if (find("Pin")!=null) tap("Pin") else key(KeyEvent.KEYCODE_BACK)
            tap("Books"); tap("Note color 3"); shot("sir-knote-color")
            key(KeyEvent.KEYCODE_BACK); SystemClock.sleep(350)
            tap("Add checklist item"); text("Added in Sir Knote")
            key(KeyEvent.KEYCODE_ENTER); SystemClock.sleep(350)
            await("Sir Knote UI save") { link.state.value.items.any { it.text=="Added in Sir Knote" } }
            check("Sir Knote UI edits notify the Readwing client",link.state.value.items.any { it.text=="Added in Sir Knote" })
            key(KeyEvent.KEYCODE_BACK); SystemClock.sleep(350)
            val before=link.state.value.items
            link.edit(before,before.map { if(it.id=="bridge-a") it.copy(text="Changed from Readwing") else it })
            await("Visible Sir Knote refresh") { find("Changed from Readwing")!=null }
            check("An open Sir Knote editor updates without reopening",find("Changed from Readwing")!=null)
            check("Readwing edits preserve Sir Knote's title",find("Reading wishlist")!=null)
            tap("Note options"); check("Readwing edits preserve the pinned state",find("Unpin")!=null)
            key(KeyEvent.KEYCODE_BACK); tap("Books")
            await("Note color choices") { find("Note color 3") != null }
            val color = find("Note color 3")!!
            check("Readwing edits preserve the chosen note color",color.isSelected || color.isChecked || color.parent?.isChecked == true)
            key(KeyEvent.KEYCODE_BACK); SystemClock.sleep(350); shot("sir-knote")

            activePackage = "dev.kalle.leaf"
            context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            await("Readwing return") { find("Settings")!=null && find("Added in Sir Knote")!=null }
            check("Readwing shows items without Sir Knote title or metadata",find("Reading wishlist")==null && find("Added in Sir Knote")!=null)
            tap("Got Added in Sir Knote")
            await("Readwing check") { call("read").first { it.text=="Added in Sir Knote" }.checked }
            check("Checking in Readwing updates the shared item",call("read").first { it.text=="Added in Sir Knote" }.checked)
            shot("readwing-return")

            shell("pm disable-user --user 0 dev.kalle.aichat")
            link.refresh(); await("Unavailable Sir Knote") { link.state.value.error!=null }
            val offline=link.state.value.items
            val queued=ReadingWish("offline-add","Queued while Sir Knote is unavailable")
            link.edit(offline,offline+queued)
            await("Durable queue") { org.json.JSONArray(prefs.getString("books-link-pending","[]")).length()>0 }
            check("Unavailable Sir Knote retains local edits and their durable queue",Library(context).booksToGet.any { it.id==queued.id })
            shell("pm enable dev.kalle.aichat"); link.refresh()
            await("Queued edits replay") { link.state.value.connected && call("read").count { it.id==queued.id }==1 && org.json.JSONArray(prefs.getString("books-link-pending","[]")).length()==0 }
            check("Reconnection sends queued edits exactly once",call("read").count { it.id==queued.id }==1)
            check("Readwing never acquired a network permission",context.packageManager.checkPermission("android.permission.INTERNET",context.packageName)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
        } catch(e: Throwable) { shot("failure"); throw e }
        finally { shell("pm enable dev.kalle.aichat"); runner.runOnMainSync { activity?.finish() } }
        return passed
    }
}

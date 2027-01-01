package dev.kalle.leaf

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class BookNotesState(val entries: List<BookNotesWire.Entry> = emptyList(), val noteId: String? = null,
    val title: String = "", val error: String? = null, val pending: Boolean = false,
    val candidates: List<Pair<String,String>>? = null, val recoveryNotice: String? = null,
    val localOnly: Boolean = false)

private class MissingCompanion : IllegalStateException("Install or update Sir Knote to sync comments.")

/** Local cache and durable operations, replayed with per-operation receipts in Sir Knote. */
internal class BookNotesLink private constructor(private val context: Context, private val book: Book) {
    private val prefs=context.getSharedPreferences("leaf-book-notes",0)
    private val key=book.id
    private val gate=Any()
    private val histories = mutableMapOf<String, CommentEditHistory>()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val requests=Channel<Unit>(Channel.CONFLATED)
    private val uri=Uri.parse(BookNotesWire.URI)
    private var observing=false
    private val mutable=MutableStateFlow(BookNotesState(BookNotesWire.decode(prefs.getString("$key:items","[]")!!),
        prefs.getString("$key:note",null), prefs.getString("$key:title",book.title)!!, pending=queue().length()>0))
    val state=mutable.asStateFlow()
    private val observer=object: ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(selfChange: Boolean) { refresh() } }
    init {
        scope.launch { for(ignored in requests) try { synchronize() } catch(e: Exception) { failed(e, automatic = true) } }
        refresh()
    }
    private fun failed(e: Exception, automatic: Boolean = false) = synchronized(gate) {
        val current = mutable.value
        // A background probe must not replace a failed save, transfer or explicit connection attempt.
        if (automatic && e is MissingCompanion && current.error != null && !current.localOnly) return@synchronized
        mutable.value = current.copy(error = "${book.title} notes: ${e.localizedMessage ?: "could not connect to Sir Knote"}",
            localOnly = automatic && e is MissingCompanion && current.noteId == null)
    }
    fun refresh() { requests.trySend(Unit) }
    fun retry() { scope.launch { try { synchronize() } catch (e: Exception) { failed(e) } } }
    private fun queue()=JSONArray(prefs.getString("$key:queue","[]"))
    fun edit(before: List<BookNotesWire.Entry>, after: List<BookNotesWire.Entry>, historyEdit: Boolean = false) {
        if(before==after) return
        synchronized(gate) {
            val queue=queue().put(JSONObject().put("id",UUID.randomUUID().toString())
                .put("before",BookNotesWire.encode(before)).put("after",BookNotesWire.encode(after)).put("history",historyEdit))
            val next=BookNotesWire.merge(mutable.value.entries,before,after)
            val saved=prefs.edit().putString("$key:queue",queue.toString()).putString("$key:items",BookNotesWire.encode(next)).commit()
            mutable.value=mutable.value.copy(entries=next,pending=true,localOnly=saved && mutable.value.localOnly,
                error=if(saved) mutable.value.error else "Book notes could not be saved on this device")
        }
        refresh()
    }
    fun put(entry: BookNotesWire.Entry) = synchronized(gate) {
        val before=state.value.entries
        edit(before,if(before.any { it.id==entry.id }) before.map { if(it.id==entry.id) entry else it } else before+entry)
    }
    private fun history(id: String) = histories.getOrPut(id) { CommentEditHistory() }
    fun canUndo(id: String) = synchronized(gate) { state.value.entries.firstOrNull { it.id==id }?.let { history(id).canUndo(it.text) } ?: false }
    fun canRedo(id: String) = synchronized(gate) { state.value.entries.firstOrNull { it.id==id }?.let { history(id).canRedo(it.text) } ?: false }
    fun editText(id: String, expected: String, text: String) = synchronized(gate) {
        val row=state.value.entries.firstOrNull { it.id==id } ?: return@synchronized
        // A stale editor must not overwrite a newer sync result or resurrect a deletion.
        if(row.text!=expected) return@synchronized
        history(id).record(row.text,text,android.os.SystemClock.elapsedRealtime())
        put(row.copy(text=text))
    }
    fun undoText(id: String) = changeHistory(id,false)
    fun redoText(id: String) = changeHistory(id,true)
    private fun changeHistory(id: String, redo: Boolean) = synchronized(gate) {
        val row=state.value.entries.firstOrNull { it.id==id } ?: return@synchronized
        val text=if(redo) history(id).redo(row.text) else history(id).undo(row.text)
        if(text!=null) {
            val before=state.value.entries
            edit(before,before.map { if(it.id==id) it.copy(text=text) else it },historyEdit=true)
        } // Copy the current anchor, never an old entry snapshot.
    }
    fun resolveBookPages(pages: Map<String,Int>, total: Int?) = synchronized(gate) {
        val before=state.value.entries
        val after=before.map { row ->
            val page=pages[row.id]; val passage=row.passage
            val percent=if(page!=null && total!=null && total>0) page.toDouble()/total*100 else null
            if(page!=null && percent!=null && passage!=null && passage.pdfPoints==null && (passage.bookPage!=page || passage.percent!=percent))
                row.copy(passage=passage.copy(bookPage=page,percent=percent)) else row
        }
        edit(before,after)
    }
    fun remove(id: String) = synchronized(gate) { val before=state.value.entries; edit(before,before.filterNot { it.id==id }) }
    private fun trusted() {
        val pm=context.packageManager
        @Suppress("DEPRECATION") val provider=pm.resolveContentProvider(BooksWire.AUTHORITY,0) ?: throw MissingCompanion()
        val digest="3A32107D1F3BAB4FB5E230E59A922D6DE23AB9EB6117CF9DFF526EA5BA722078".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        check(provider.packageName=="dev.kalle.aichat" && pm.hasSigningCertificate(provider.packageName,digest,PackageManager.CERT_INPUT_SHA256)) { "Sir Knote signing identity is not recognized" }
    }
    private fun call(method: String, extra: Bundle=Bundle()): Bundle {
        trusted()
        extra.putInt("version",1); extra.putString("book",key); extra.putString("title",book.title)
        val reply=context.contentResolver.call(uri,method,null,extra) ?: error("Sir Knote did not respond")
        require(reply.getInt("version")==1) { "Update both apps to connect book notes" }; return reply
    }
    private fun accept(reply: Bundle, completed: String?=null, rejected: Set<String> = emptySet()) = synchronized(gate) {
        var rows=BookNotesWire.decode(reply.getString("items","[]")); val remaining=JSONArray(); val queue=queue()
        for(i in 0 until queue.length()) {
            val op=queue.getJSONObject(i); if(op.getString("id")==completed || (rejected.isNotEmpty() && changedCommentIds(op).any { it in rejected })) continue
            remaining.put(op); rows=BookNotesWire.merge(rows,BookNotesWire.decode(op.getString("before")),BookNotesWire.decode(op.getString("after")))
        }
        check(prefs.edit().putString("$key:queue",remaining.toString()).putString("$key:items",BookNotesWire.encode(rows))
            .putString("$key:note",reply.getString("note")).putString("$key:title",reply.getString("title")).commit()) { "Could not save book-note checkpoint" }
        histories.keys.retainAll(rows.map { it.id }.toSet())
        rows.forEach { row -> histories[row.id]?.observe(row.text) }
        mutable.value=mutable.value.copy(entries=rows,noteId=reply.getString("note"),title=reply.getString("title",book.title),error=null,localOnly=false,pending=remaining.length()>0)
    }
    private val syncGate=kotlinx.coroutines.sync.Mutex()
    private suspend fun synchronize() { syncGate.lock(); try {
        trusted()
        if(!observing) { context.contentResolver.registerContentObserver(uri,false,observer); observing=true }
        var remote = call("notesRead")
        while(true) {
            val pending = synchronized(gate) { queue() }
            if (pending.length() == 0) break
            val op = pending.getJSONObject(0)
            val token = op.getString("id")
            val changed = changedCommentIds(op)
            val action = replayAction(remote.getBoolean("checkedText"), pending)
            val skip = action == null
            if (!skip) {
                remote = call(requireNotNull(action), Bundle().apply {
                    putString("token",token); putString("before",op.getString("before")); putString("after",op.getString("after"))
                })
            }
            synchronized(gate) {
                if (skip || remote.getBoolean("conflict")) {
                    changed.forEach { histories.remove(it) }
                    mutable.value = mutable.value.copy(recoveryNotice = if (skip) "Update Sir Knote to sync passage Undo. Its current comment was kept."
                        else "The comment changed in Sir Knote. Its newer text was kept.")
                }
                accept(remote,token, if (skip || remote.getBoolean("conflict")) changed else emptySet())
            }
        }
        accept(call("notesRead"))
    } finally { syncGate.unlock() } }
    fun candidates() { scope.launch { try {
        val list=JSONArray(call("notesCandidates").getString("candidates","[]"))
        synchronized(gate) { mutable.value=mutable.value.copy(candidates=List(list.length()) { i -> list.getJSONObject(i).let { it.getString("id") to it.getString("title") } },error=null,localOnly=false) }
    } catch(e: Exception) { failed(e) } } }
    fun dismissRecoveryNotice() = synchronized(gate) { mutable.value = mutable.value.copy(recoveryNotice = null) }
    fun clearCandidates() { synchronized(gate) { mutable.value=mutable.value.copy(candidates=null) } }
    fun link(id: String) { scope.launch { try {
        synchronize()
        syncGate.lock(); try { accept(call("notesLink",Bundle().apply { putString("note",id) })); clearCandidates() } finally { syncGate.unlock() }
    } catch(e: Exception) { failed(e) } } }
    fun open(commentId: String? = null) { scope.launch { try {
        synchronize()
        syncGate.lock()
        try { if(state.value.noteId==null) accept(call("notesEnsure")) } finally { syncGate.unlock() }
        val id=state.value.noteId ?: error("Could not create the book note")
        withContext(Dispatchers.Main) {
            context.startActivity(Intent().setClassName("dev.kalle.aichat","dev.kalle.aichat.MainActivity")
                .setAction("dev.kalle.aichat.OPEN_BOOK_NOTE").putExtra("book_note",id).putExtra("book_comment",commentId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
    } catch(e: Exception) { failed(e) } } }
    companion object {
        private val instances=mutableMapOf<String,BookNotesLink>()
        fun get(context: Context,book: Book): BookNotesLink = synchronized(instances) {
            instances.getOrPut(book.id) { BookNotesLink(context.applicationContext,book) }
        }
    }
}

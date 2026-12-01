package dev.kalle.leaf

import android.content.Context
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

internal data class BookLinkState(val items: List<ReadingWish>, val connected: Boolean = false, val error: String? = null)

/** Durable outgoing changes plus a local cache; all IPC and observer refreshes run away from the UI thread. */
internal class BookListLink private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("leaf-state", Context.MODE_PRIVATE)
    private val gate = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val uri = Uri.parse(BooksWire.URI)
    private var observing = false
    private val mutable = MutableStateFlow(BookLinkState(BooksWire.decode(prefs.getString("books-to-get", "[]")!!).wishes()))
    val state = mutable.asStateFlow()
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { refresh() }
    }
    init {
        synchronized(gate) {
            if (!prefs.contains("books-link-token")) prefs.edit()
                .putString("books-link-token", UUID.randomUUID().toString())
                .putString("books-link-legacy", prefs.getString("books-to-get", "[]"))
                .commit()
        }
        scope.launch {
            for (ignored in requests) {
                try { synchronize() }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    synchronized(gate) {
                        mutable.value = mutable.value.copy(connected = false,
                            error = "Sir Knote: ${e.localizedMessage ?: "could not connect"}")
                    }
                }
            }
        }
        refresh()
    }
    fun refresh() { requests.trySend(Unit) }
    fun edit(before: List<ReadingWish>, after: List<ReadingWish>) {
        val base = before.filter { it.text.isNotBlank() }.wire()
        val next = after.filter { it.text.isNotBlank() }.wire()
        if (base == next) return
        synchronized(gate) {
            val pending = pending()
            pending.put(JSONObject().put("id", UUID.randomUUID().toString())
                .put("before", BooksWire.encode(base)).put("after", BooksWire.encode(next)))
            val items = BooksWire.merge(mutable.value.items.wire(), base, next).wishes()
            val saved = prefs.edit().putString("books-link-pending", pending.toString())
                .putString("books-to-get", BooksWire.encode(items.wire())).commit()
            mutable.value = mutable.value.copy(items = items,
                error = if (saved) mutable.value.error else "Books to get could not be saved")
        }
        refresh()
    }
    private fun pending() = JSONArray(prefs.getString("books-link-pending", "[]"))
    private fun trustedProvider() {
        val manager = context.packageManager
        @Suppress("DEPRECATION")
        val provider = manager.resolveContentProvider(BooksWire.AUTHORITY, 0)
            ?: error("install or update Sir Knote to connect")
        val digest = "3A32107D1F3BAB4FB5E230E59A922D6DE23AB9EB6117CF9DFF526EA5BA722078"
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        check(provider.packageName == "dev.kalle.aichat" &&
            manager.hasSigningCertificate(provider.packageName, digest, PackageManager.CERT_INPUT_SHA256)) {
            "the installed app's signing identity is not recognized"
        }
    }
    private fun call(method: String, data: Bundle = Bundle()): List<BooksWire.Row> {
        data.putInt("version", 1)
        val result = context.contentResolver.call(uri, method, null, data) ?: error("Sir Knote did not respond")
        require(result.getInt("version") == 1) { "update both apps to use the same connection version" }
        return BooksWire.decode(result.getString("items", "[]"))
    }
    private fun accept(remote: List<BooksWire.Row>, completed: String? = null) = synchronized(gate) {
        val queue = pending()
        val remaining = JSONArray()
        var display = remote
        for (i in 0 until queue.length()) {
            val change = queue.getJSONObject(i)
            if (change.getString("id") == completed) continue
            remaining.put(change)
            display = BooksWire.merge(display, BooksWire.decode(change.getString("before")), BooksWire.decode(change.getString("after")))
        }
        check(prefs.edit().putString("books-link-pending", remaining.toString())
            .putString("books-to-get", BooksWire.encode(display)).commit()) { "could not save the book-list checkpoint" }
        mutable.value = BookLinkState(display.wishes(), connected = true)
    }
    private fun synchronize() {
        trustedProvider()
        if (!observing) {
            context.contentResolver.registerContentObserver(uri, false, observer)
            observing = true
        }
        if (!prefs.getBoolean("books-link-migrated", false)) {
            val snapshot = call("connect", Bundle().apply {
                putString("token", prefs.getString("books-link-token", null))
                putString("items", prefs.getString("books-link-legacy", "[]"))
            })
            check(prefs.edit().putBoolean("books-link-migrated", true).commit()) { "could not save the book-list connection" }
            accept(snapshot)
        }
        while (true) {
            val change = synchronized(gate) { pending().let { if (it.length() > 0) it.getJSONObject(0) else null } } ?: break
            val snapshot = call("apply", Bundle().apply {
                putString("token", change.getString("id")); putString("before", change.getString("before")); putString("after", change.getString("after"))
            })
            accept(snapshot, change.getString("id"))
        }
        accept(call("read"))
    }
    companion object {
        @Volatile private var instance: BookListLink? = null
        fun get(context: Context): BookListLink = instance ?: synchronized(this) {
            instance ?: BookListLink(context.applicationContext).also { instance = it }
        }
    }
}

internal fun List<ReadingWish>.wire() = map { BooksWire.Row(it.id, it.text, it.checked) }
internal fun List<BooksWire.Row>.wishes() = map { ReadingWish(it.id, it.text, it.checked) }

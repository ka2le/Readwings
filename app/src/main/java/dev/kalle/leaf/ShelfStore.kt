package dev.kalle.leaf

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class ShelfStore(context: Context) {
    private val disk = AtomicFile(File(context.filesDir, "shelves.json"))
    var error: String? = null
        private set
    var layout = LibraryLayout().withMainShelves()
        private set
    private var previous: LibraryLayout? = null
    val canUndo get() = previous != null
    init {
        if (disk.baseFile.exists()) runCatching {
            val j = disk.openRead().bufferedReader().use { JSONObject(it.readText()) }
            layout = decode(j.getJSONObject("current")).withMainShelves(); previous = j.optJSONObject("undo")?.let(::decode)
        }.onFailure { error = "Saved shelves could not be read. The original file has been kept; restart Readwing after restoring it." }
    }
    fun update(value: LibraryLayout) { val next = value.withMainShelves(); if (next != layout) write(next, layout) }
    fun undo() { previous?.let { write(it.withMainShelves(), null) } }
    private fun write(value: LibraryLayout, undo: LibraryLayout?) {
        check(error == null) { error!! }
        val raw = JSONObject().put("current", encode(value)).put("undo", undo?.let(::encode) ?: JSONObject.NULL).toString()
        val stream = disk.startWrite()
        try { stream.write(raw.toByteArray()); disk.finishWrite(stream) }
        catch (e: Exception) { disk.failWrite(stream); throw e }
        layout = value; previous = undo
    }
    private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) }
    private fun decode(j: JSONObject): LibraryLayout {
        val shelves = j.optJSONArray("shelves") ?: JSONArray()
        val merged = j.optJSONArray("merged") ?: JSONArray()
        val orders = j.optJSONObject("orders") ?: JSONObject()
        return LibraryLayout((0 until shelves.length()).map { shelves.getJSONObject(it).let { s ->
            BookShelfRecord(s.getString("id"), s.getString("name"), s.optBoolean("folder", true), strings(s.optJSONArray("members")),
                s.optBoolean("hidden"), s.optString("rule"), s.optString("value"))
        } }, strings(j.optJSONArray("pinned")).toSet(), strings(j.optJSONArray("favourites")).toSet(),
            strings(j.optJSONArray("hidden")).toSet(), strings(j.optJSONArray("removed")).toSet(),
            (0 until merged.length()).map { strings(merged.getJSONArray(it)) },
            orders.keys().asSequence().associateWith { strings(orders.getJSONArray(it)) }, j.optBoolean("groupCopies", true), j.optJSONObject("shelfSort")?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } }.orEmpty())
    }
    private fun encode(value: LibraryLayout) = JSONObject().apply {
        put("shelves", JSONArray().apply { value.shelves.forEach { s -> put(JSONObject().put("id", s.id).put("name", s.name)
            .put("folder", s.folder).put("members", JSONArray(s.members)).put("hidden", s.hidden).put("rule", s.rule).put("value", s.value)) } })
        put("pinned", JSONArray(value.pinned.toList())); put("favourites", JSONArray(value.favourites.toList()))
        put("hidden", JSONArray(value.hidden.toList())); put("removed", JSONArray(value.removed.toList()))
        put("merged", JSONArray().apply { value.merged.forEach { put(JSONArray(it)) } })
        put("orders", JSONObject().apply { value.orders.forEach { (key, ids) -> put(key, JSONArray(ids)) } })
        put("groupCopies", value.groupCopies)
        put("shelfSort", JSONObject(value.shelfSort))
    }
}

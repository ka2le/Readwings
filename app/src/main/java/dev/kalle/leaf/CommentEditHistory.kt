package dev.kalle.leaf

import org.json.JSONArray
import org.json.JSONObject

/** Text-only, bounded local history. A different remote text establishes a new baseline. */
internal class CommentEditHistory {
    private data class Edit(val before: String, val after: String, val time: Long, val typing: Boolean)
    private val undo = ArrayDeque<Edit>()
    private val redo = ArrayDeque<Edit>()
    private var expected: String? = null
    fun observe(text: String) {
        if (expected != null && expected != text) { undo.clear(); redo.clear() }
        expected = text
    }
    fun record(before: String, after: String, time: Long) {
        observe(before)
        if (before == after) return
        val typing = kotlin.math.abs(after.length - before.length) == 1 &&
            (before.startsWith(after) || after.startsWith(before) || singleChange(before, after))
        val last = undo.lastOrNull()
        if (redo.isEmpty() && typing && last?.typing == true && last.after == before && time - last.time in 0..750)
            { if(last.before==after) undo.removeLast() else undo[undo.lastIndex] = last.copy(after = after, time = time) }
        else undo.addLast(Edit(before, after, time, typing))
        while (undo.size > 80) undo.removeFirst()
        redo.clear(); expected = after
    }
    private fun singleChange(a: String, b: String): Boolean {
        val short = if (a.length < b.length) a else b
        val long = if (a.length < b.length) b else a
        val i = short.indices.firstOrNull { short[it] != long[it] } ?: short.length
        return short.substring(i) == long.substring(i + 1)
    }
    fun canUndo(text: String): Boolean { observe(text); return undo.isNotEmpty() }
    fun canRedo(text: String): Boolean { observe(text); return redo.isNotEmpty() }
    fun undo(text: String): String? {
        observe(text); val edit = undo.removeLastOrNull() ?: return null
        redo.addLast(edit); expected = edit.before; return edit.before
    }
    fun redo(text: String): String? {
        observe(text); val edit = redo.removeLastOrNull() ?: return null
        undo.addLast(edit); expected = edit.after; return edit.after
    }
}

internal fun changedCommentIds(operation: JSONObject): Set<String> {
    val before = BookNotesWire.decode(operation.getString("before")).associateBy { it.id }
    return BookNotesWire.decode(operation.getString("after"))
        .filter { before[it.id]?.text != it.text }.map { it.id }.toSet()
}

/** Old providers ignore unknown extras on ordinary writes. Never send guarded text that way. */
internal fun replayAction(checkedText: Boolean, pending: JSONArray): String? {
    val op = pending.getJSONObject(0)
    val changed = changedCommentIds(op)
    if (changed.isEmpty()) return "notesApply"
    if (checkedText) return "notesApplyChecked"
    // Insert-only deltas already preserve existing remote rows on legacy providers.
    val existing = BookNotesWire.decode(op.getString("before")).map { it.id }.toSet()
    val guarded = changed.intersect(existing)
    return if ((0 until pending.length()).map { pending.getJSONObject(it) }.any { later ->
        later.optBoolean("history") && changedCommentIds(later).any { it in guarded }
    }) null else "notesApply"
}

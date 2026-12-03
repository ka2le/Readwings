package dev.kalle.leaf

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

/** Only the comment's text is a precondition: newer page references remain valid. */
internal fun commentRecoveryApplies(current: List<BookNotesWire.Entry>, before: List<BookNotesWire.Entry>, after: List<BookNotesWire.Entry>): Boolean {
    val next=after.associateBy { it.id }; val remote=current.associateBy { it.id }
    return before.filter { it.text!=next[it.id]?.text }.all { remote[it.id]?.text==it.text }
}

/** Check recovery chains before replaying their preceding autosaves on reconnection. */
internal fun conflictingCommentRecoveries(remote: List<BookNotesWire.Entry>, operations: List<Triple<List<BookNotesWire.Entry>,List<BookNotesWire.Entry>,Boolean>>): Set<String> {
    val ids=operations.filter { it.third }.flatMap { (before,after,_) ->
        val next=after.associateBy { it.id }; before.filter { it.text!=next[it.id]?.text }.map { it.id }
    }.toSet()
    return ids.filter { id ->
        val edits=operations.filter { (b,a,_) -> b.firstOrNull { it.id==id }!=a.firstOrNull { it.id==id } }
        val baseline=edits.firstOrNull()?.first?.firstOrNull { it.id==id }?.text
        val known=edits.flatMap { (b,a,_) -> listOf(b.firstOrNull { it.id==id }?.text,a.firstOrNull { it.id==id }?.text) }.toSet()
        val text=remote.firstOrNull { it.id==id }?.text
        if(text==null) baseline!=null else text !in known
    }.toSet()
}

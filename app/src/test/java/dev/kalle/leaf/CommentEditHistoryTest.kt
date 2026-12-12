package dev.kalle.leaf

import org.junit.Assert.*
import org.junit.Test

class CommentEditHistoryTest {
    @Test fun replacementUndoRedoAndBranch() {
        val h=CommentEditHistory()
        h.record("original thought","replacement",0)
        assertEquals("original thought",h.undo("replacement"))
        assertEquals("replacement",h.redo("original thought"))
        h.undo("replacement")
        h.record("original thought","another thought",2000)
        assertFalse(h.canRedo("another thought"))
    }
    @Test fun typingIsCoalescedButSeparateBurstsRemainRecoverable() {
        val h=CommentEditHistory()
        h.record("","a",0); h.record("a","ab",100); h.record("ab","abc",200)
        h.record("abc","abcd",1500)
        assertEquals("abc",h.undo("abcd")); assertEquals("",h.undo("abc"))
    }
    @Test fun newerRemoteTextInvalidatesBothDirections() {
        val h=CommentEditHistory()
        h.record("old","local",0)
        assertFalse(h.canUndo("Sir Knote edit"))
        assertNull(h.undo("Sir Knote edit"))
        h.record("Sir Knote edit","new local edit",1000)
        assertEquals("Sir Knote edit",h.undo("new local edit"))
        assertFalse(h.canRedo("newer remote edit"))
    }
    @Test fun reconnectGuardsPendingTypingAndUndoButAllowsIndependentLegacyWork() {
        val a = BookNotesWire.Entry("id","original")
        fun op(row: BookNotesWire.Entry, next: String, history: Boolean) = org.json.JSONObject()
            .put("before",BookNotesWire.encode(listOf(row)))
            .put("after",BookNotesWire.encode(listOf(row.copy(text=next))))
            .put("history",history)
        val edit = op(a,"typed",false)
        val undo = op(a.copy(text="typed"),"original",true)
        val independent = op(a.copy(id="other"),"separate",false)
        for (queue in listOf(listOf(edit,undo),listOf(undo))) {
            assertEquals("notesApplyChecked",replayAction(true,org.json.JSONArray(queue)))
            assertNull(replayAction(false,org.json.JSONArray(queue)))
        }
        assertEquals("notesApply",replayAction(false,org.json.JSONArray(listOf(independent,undo))))
    }
    @Test fun historiesAreScopedToOneComment() {
        val a=CommentEditHistory(); val b=CommentEditHistory()
        a.record("a","changed a",0); b.record("b","changed b",0)
        assertEquals("a",a.undo("changed a")); assertTrue(b.canUndo("changed b"))
    }
    @Test fun pageReferenceUpdateDoesNotReplaceAnchorOnRecovery() {
        val passage=BookNotesWire.Passage(2,100,150,"quote",4,12.0)
        val original=BookNotesWire.Entry("id","thought",passage)
        val h=CommentEditHistory(); h.record(original.text,"changed",0)
        val latest=original.copy(text="changed",passage=passage.copy(bookPage=24,percent=19.0))
        val undone=latest.copy(text=h.undo(latest.text)!!)
        assertEquals("thought",undone.text); assertEquals(latest.passage,undone.passage)
    }
}

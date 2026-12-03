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
    @Test fun offlineRecoveryRejectsNewerRemoteTextAndDeletionButKeepsNewPageReferences() {
        val row=BookNotesWire.Entry("id","local",BookNotesWire.Passage(0,20,30,"quote",1,10.0))
        val undo=row.copy(text="before")
        assertFalse(commentRecoveryApplies(listOf(row.copy(text="Sir Knote")),listOf(row),listOf(undo)))
        assertFalse(commentRecoveryApplies(emptyList(),listOf(row),listOf(undo)))
        assertTrue(commentRecoveryApplies(listOf(row.copy(passage=row.passage!!.copy(bookPage=5))),listOf(row),listOf(undo)))
    }
    @Test fun offlineAutosavesBeforeUndoCannotOverwriteANewerRemoteEdit() {
        val a=BookNotesWire.Entry("id","original"); val b=a.copy(text="local")
        val operations=listOf(Triple(listOf(a),listOf(b),false),Triple(listOf(b),listOf(a),true))
        assertEquals(setOf("id"),conflictingCommentRecoveries(listOf(a.copy(text="new remote")),operations))
        assertEquals(setOf("id"),conflictingCommentRecoveries(emptyList(),operations))
        assertTrue(conflictingCommentRecoveries(listOf(a),operations).isEmpty())
        assertTrue(conflictingCommentRecoveries(listOf(b),operations).isEmpty())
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

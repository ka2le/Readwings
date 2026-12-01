package dev.kalle.leaf

import org.junit.Assert.*
import org.junit.Test

class SpeechWordsTest {
    @Test fun progressIsMonotonicAndKeepsUnicodeWordBoundaries() {
        val text="A quiet morning. Unhurried sunlight, and a bird 🐦."
        val timing=SpeechWords(text)
        assertTrue(timing.words.size>5)
        var previous=0.0
        for(i in 0..100) { val p=timing.position(i/100.0); assertTrue(p>=previous); previous=p }
        timing.words.forEach { assertTrue(it.end>it.start); assertTrue(text.substring(it.start,it.end).any(Char::isLetterOrDigit)) }
        assertEquals(0.0,timing.position(-1.0),0.0001)
        assertEquals(timing.words.size.toDouble(),timing.position(2.0),0.0001)
    }
    @Test fun pausesContributeToApproximationAndEmptyTextIsSafe() {
        assertTrue(SpeechWords("Hello. World!").weight>SpeechWords("Hello World").weight)
        assertEquals(0.0,SpeechWords("  🐦  ").position(.5),0.0001)
    }
}

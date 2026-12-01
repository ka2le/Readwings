package dev.kalle.leaf

import org.junit.Assert.*
import org.junit.Test

class NarrationTimelineTest {
    private fun chunk(i: Int)=SpeechChunk("A sentence to read aloud.",SpeechCursor(0,i*25),SpeechCursor(0,(i+1)*25))
    @Test fun pcmHistoryIsBoundedWhileTextAnchorsSurvive() {
        val timeline=NarrationTimeline()
        repeat(30) { i -> timeline.add(chunk(i)); timeline.passages[i].apply { frames=44100*10; samples=floatArrayOf(i.toFloat()) } }
        timeline.retain(20)
        assertNull(timeline.passages[10].samples)
        assertNotNull(timeline.passages[11].samples)
        assertNotNull(timeline.passages[19].samples)
        assertNotNull(timeline.passages[23].samples)
        assertNull(timeline.passages[24].samples)
        assertEquals(chunk(0),timeline.passages[0].chunk)
        assertEquals(441000,timeline.passages[0].frames)
    }
    @Test fun skipEstimatesUseWordsAndKeepEmptyPassagesFinite() {
        assertEquals(44100,NarrationTimeline.estimateFrames(""))
        assertEquals(44100*4,NarrationTimeline.estimateFrames("word ".repeat(10)))
        assertEquals(NarrationTimeline.estimateFrames("word ".repeat(10)),NarrationTimeline.estimateFrames("word\n\t".repeat(10)))
    }
}

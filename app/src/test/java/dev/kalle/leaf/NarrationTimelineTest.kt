package dev.kalle.leaf

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class NarrationTimelineTest {
    @Test fun chapterAndLookaheadDeadlinesFailTheSessionAndReleaseWaitingPlayback() = runBlocking {
        val transport = NarrationTransport { false }
        for (lookahead in listOf(false, true)) {
            val failure = runCatching {
                withTimeout(2000) {
                    coroutineScope {
                        suspend fun read() = bookReadDeadline<Unit>(25) { awaitCancellation() }
                        if (!lookahead) read()
                        launch { read() }
                        transport.awaitPlayback(NarrationTimeline.Passage(chunk(1)))
                    }
                }
            }.exceptionOrNull()
            assertEquals(NarrationComponent.BOOK, (failure as? NarrationProblem)?.component)
            assertEquals(chunk(0), bookReadDeadline(2000) { chunk(0) })
        }
    }
    @Test fun stoppingOrCancellingAnOuterScopeIsNotABookFailure() = runBlocking {
        val reading = launch(start = CoroutineStart.UNDISPATCHED) {
            bookReadDeadline<Unit>(10000) { awaitCancellation() }
        }
        reading.cancelAndJoin()
        assertTrue(reading.isCancelled)
        val result = withTimeoutOrNull(25) { bookReadDeadline<Unit>(10000) { awaitCancellation() } }
        assertNull(result)
    }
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
    @Test fun preparationSleepsUntilTheRequestedPassageIsReady() = runBlocking {
        val passage=NarrationTimeline.Passage(chunk(0))
        var checks=0
        val transport=NarrationTransport { checks++; false }
        val waiting=launch(start=CoroutineStart.UNDISPATCHED) { transport.awaitPlayback(passage) }
        delay(150)
        assertEquals(1,checks)
        transport.wake() // An unrelated lookahead passage finished.
        yield()
        assertFalse(waiting.isCompleted)
        passage.samples=floatArrayOf(1f)
        transport.wake()
        withTimeout(2000) { waiting.join() }
    }
    @Test fun pausedOutputAndPreparedPassagesWaitForResume() = runBlocking {
        for(passage in listOf(null,NarrationTimeline.Passage(chunk(0)))) {
            var paused=true
            var checks=0
            val transport=NarrationTransport { checks++; paused }
            val waiting=launch(start=CoroutineStart.UNDISPATCHED) { transport.awaitPlayback(passage) }
            delay(150)
            assertEquals(1,checks)
            passage?.samples=floatArrayOf(1f)
            transport.wake()
            yield()
            assertFalse(waiting.isCompleted)
            paused=false
            transport.wake()
            withTimeout(2000) { waiting.join() }
        }
    }
    @Test fun seeksInterruptPausedOutputAndMissingAudioEvenBeforeSubscription() = runBlocking {
        val transport=NarrationTransport { true }
        val passage=NarrationTimeline.Passage(chunk(0))
        transport.seek(30)
        transport.seek(30)
        withTimeout(2000) { transport.awaitPlayback(passage) }
        assertEquals(60,transport.takeSeekSeconds())
        assertFalse(transport.seeking)
        for(target in listOf(null,passage)) {
            val waiting=launch(start=CoroutineStart.UNDISPATCHED) { transport.awaitPlayback(target) }
            assertFalse(waiting.isCompleted)
            transport.seek(-30)
            withTimeout(2000) { waiting.join() }
            assertEquals(-30,transport.takeSeekSeconds())
        }
    }
    @Test fun cancellingAnIdleWaitDoesNotBlockLaterPlayback() = runBlocking {
        var paused=true
        val transport=NarrationTransport { paused }
        val waiting=launch(start=CoroutineStart.UNDISPATCHED) { transport.awaitPlayback() }
        waiting.cancelAndJoin()
        assertTrue(waiting.isCancelled)
        paused=false
        transport.wake()
        withTimeout(2000) { transport.awaitPlayback() }
    }
}

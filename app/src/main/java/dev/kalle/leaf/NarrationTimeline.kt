package dev.kalle.leaf

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** One consumer alternates between waiting for a passage on Main and a paused AudioTrack on IO. */
internal class NarrationTransport(private val paused: () -> Boolean) {
    private val pendingSeconds = AtomicInteger()
    private val changes = MutableStateFlow(0L)

    val seeking get() = pendingSeconds.get() != 0
    fun takeSeekSeconds() = pendingSeconds.getAndSet(0)
    fun seek(seconds: Int) {
        pendingSeconds.addAndGet(seconds)
        wake()
    }

    fun wake() { changes.update { it + 1 } }

    suspend fun awaitPlayback(passage: NarrationTimeline.Passage? = null) {
        // StateFlow checks current conditions on subscription too, even if a wake raced the wait.
        changes.first { seeking || (!paused() && (passage == null || passage.samples != null)) }
    }
}

/** Text anchors remain cheap; only a bounded window keeps decoded PCM in memory. */
internal class NarrationTimeline {
    class Passage(val chunk: SpeechChunk) {
        var samples: FloatArray? = null
        var frames: Int = estimateFrames(chunk.text)
    }
    val passages = mutableListOf<Passage>()
    var ended = false
    fun add(chunk: SpeechChunk) { passages.add(Passage(chunk)) }
    fun retain(around: Int) {
        var history = 0L
        for (i in around - 1 downTo 0) {
            history += passages[i].frames
            if (history > SAMPLE_RATE * 90L) passages[i].samples = null
        }
        for (i in around + 4 until passages.size) passages[i].samples = null
    }
    companion object {
        const val SAMPLE_RATE = 44100
        // Used only to jump over speech that has not been generated. Rendering quality is unchanged.
        fun estimateFrames(text: String): Int =
            (text.trim().split(Regex("\\s+")).count { it.isNotBlank() }.coerceAtLeast(1) * SAMPLE_RATE * .4).toInt().coerceAtLeast(SAMPLE_RATE)
    }
}

package dev.kalle.leaf

import kotlinx.coroutines.withTimeoutOrNull

internal enum class NarrationComponent(val explanation: String) {
    MODEL_ACCESS("ZONOS3 model files are unavailable. Restore access to the model folder."),
    VOICE("The selected ZONOS3 voice could not be loaded. Check the voice in Audiobook settings."),
    RUNTIME("The ZONOS3 runtime could not generate narration. Check its details before trying again."),
    AUDIO("Audio playback is unavailable. Check your audio output, then try narration again."),
    BOOK("The book text could not be prepared for narration.")
}
internal class NarrationProblem(val component: NarrationComponent, cause: Throwable): RuntimeException(cause.message, cause)
internal inline fun <T> narrationStep(component: NarrationComponent, action: () -> T): T = try { action() }
catch(e: kotlinx.coroutines.CancellationException) { throw e }
catch(e: NarrationProblem) { throw e }
catch(e: Exception) { throw NarrationProblem(component,e) }

// Only our own deadline is a book failure. Stop and outer cancellations must still propagate.
internal suspend fun <T : Any> bookReadDeadline(timeoutMs: Long, read: suspend () -> T): T =
    withTimeoutOrNull(timeoutMs) { read() }
        ?: throw NarrationProblem(NarrationComponent.BOOK, IllegalStateException("Reading the book text timed out. Try narration again."))

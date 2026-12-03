package dev.kalle.leaf

import org.junit.Assert.*
import org.junit.Test

class NarrationProblemTest {
    @Test fun accessCauseSurvivesRuntimeLoadBoundary() {
        val failure=runCatching { narrationStep(NarrationComponent.RUNTIME) {
            narrationStep(NarrationComponent.MODEL_ACCESS) { throw SecurityException("grant lost") }
        } }.exceptionOrNull() as NarrationProblem
        assertEquals(NarrationComponent.MODEL_ACCESS,failure.component)
        assertEquals("grant lost",failure.message)
    }
    @Test fun invalidVoiceAndAudioDoNotBecomeFolderRepairs() {
        for(component in listOf(NarrationComponent.VOICE,NarrationComponent.RUNTIME,NarrationComponent.AUDIO)) {
            val failure=runCatching { narrationStep(component) { error("raw details") } }.exceptionOrNull() as NarrationProblem
            assertEquals(component,failure.component); assertEquals("raw details",failure.message)
        }
    }
    @Test fun cancellationRemainsCancellation() {
        val failure=runCatching { narrationStep(NarrationComponent.MODEL_ACCESS) { throw kotlinx.coroutines.CancellationException("cancel") } }.exceptionOrNull()
        assertTrue(failure is kotlinx.coroutines.CancellationException)
    }
}

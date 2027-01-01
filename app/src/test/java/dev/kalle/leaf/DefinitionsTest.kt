package dev.kalle.leaf

import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DefinitionsTest {
    private val first = GemmaModel("folder/one", GEMMA_FILE, true, true, true, false, false)
    private val second = first.copy(uri = "folder/two", name = "Gemma-4-E4B.litertlm")

    @Test fun onlyWholeBookPagesAreDisplayed() {
        val place = Place(chapter = 1, page = 2, pages = 3, chapters = 3, started = true)
        assertEquals("Page 3 of 3", place.progressLabel("pdf", false))
        assertEquals("Page 1 of 3", place.copy(page = 0).progressLabel("pdf", false))
        assertNull(place.copy(page = 3).readingPages("pdf"))
        assertTrue(place.progressLabel("epub", false).startsWith("≈"))
        val measured = place.copy(bookPage = 15, bookPages = 42)
        assertEquals("Page 15 of 42", measured.progressLabel("epub", false))
        assertEquals("Read · Page 15 of 42", measured.progressLabel("epub", true))
        assertNull(measured.copy(bookPage = null).readingPages("epub"))
        assertNull(measured.copy(bookPage = 43).readingPages("epub"))
        assertEquals("Not started", Place().progressLabel("pdf", false))
    }

    @Test fun wordAndLanguageAreKeptAndLongSelectionsAreNeverSilentlyTruncated() {
        assertEquals("ångström", lookupTerm("  ångström\n"))
        assertEquals("can't wait", lookupTerm("can't\n  wait"))
        assertNull(lookupTerm("  "))
        assertNull(lookupTerm("x".repeat(161)))
        assertTrue(definitionPrompt("röst", "sv").contains("Swedish"))
        assertTrue(definitionPrompt("röst", "en").endsWith("\"röst\""))
        assertTrue(definitionPrompt("a\"b", "en").endsWith("\"a\\\"b\""))
    }

    @Test fun switchingAndRescanningPreserveExplicitChoices() {
        assertTrue(isGemmaBundle(GEMMA_FILE))
        assertTrue(isGemmaBundle("GEMMA-4-E4B.LITERTLM"))
        listOf("small.gguf", "model.litertlm", "gemma.litertlm.partial", "assistant-gemma.litertlm")
            .forEach { assertFalse(it, isGemmaBundle(it)) }
        val empty = GemmaLibrary()
        assertEquals(first, empty.scanned("folder", listOf(first)) { true }.model)
        val both = empty.scanned("folder", listOf(first, second)) { true }
        assertNull(both.model)
        val saved = both.select(second).select(first).select(second)
        assertEquals(2, saved.models.size)
        assertEquals(saved, GemmaLibrary.read(saved.json()))
        assertEquals(second, saved.scanned("elsewhere", emptyList()) { false }.model)
        assertNull(saved.scanned("folder", listOf(first)) { true }.model)
        assertEquals(second, second.withPreferences(second, preferGpu = true))
        assertTrue(first.withPreferences(null, preferGpu = true).mtp)
        val cpuOnly = first.copy(gpu = false, supportsMtp = false)
        assertEquals(cpuOnly, cpuOnly.withPreferences(first.copy(useGpu = true, mtp = true), true))
    }

    @Test fun failureClassificationKeepsTheCauseAndRespectsCancellation() {
        val lost = FileNotFoundException()
        val failure = assertThrows(GemmaFailure::class.java) { gemmaStep(GemmaProblem.BUNDLE) { throw lost } }
        assertEquals(GemmaProblem.ACCESS, failure.problem)
        assertSame(lost, failure.cause)
        assertEquals(GemmaProblem.RUNTIME, assertThrows(GemmaFailure::class.java) {
            gemmaStep(GemmaProblem.LOAD) { throw UnsatisfiedLinkError() }
        }.problem)
        assertThrows(CancellationException::class.java) {
            gemmaStep(GemmaProblem.GENERATE) { throw CancellationException() }
        }
        (GemmaProblem.entries.map { it.label } + SelectionAction.entries.map { it.label } +
            listOf("Page @1 of @2", "of @1", "Close definition", "Gemma definitions")).forEach {
            assertTrue(it, swedishLabels.containsKey(it))
        }
    }

    @Test fun downloadRejectsTruncationExtraBytesAndWrongDigest() {
        val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        fun checkStream(data: String) = runBlocking {
            val sink = ByteArrayOutputStream()
            verifyGemmaStream(data.byteInputStream(), sink, 3, digest) {}
            sink.toString()
        }
        assertEquals("abc", checkStream("abc"))
        for (invalid in listOf("ab", "abcd", "xyz"))
            assertThrows(IllegalStateException::class.java) { checkStream(invalid) }
    }
}

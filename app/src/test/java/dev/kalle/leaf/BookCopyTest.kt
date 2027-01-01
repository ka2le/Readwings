package dev.kalle.leaf

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class BookCopyTest {
    @Test fun onlyACompleteListingCanReplaceSavedBooks() {
        assertThrows(IncompleteListing::class.java) { requireCompleteListing(true, null) }
        assertThrows(IncompleteListing::class.java) { requireCompleteListing(false, "") }
        val error = assertThrows(IncompleteListing::class.java) { requireCompleteListing(false, "Provider unavailable") }
        assertTrue(error.message!!.contains("Provider unavailable"))
        requireCompleteListing(false, null)
    }

    @Test fun missingMetadataCanUseDescriptorLengthButNeverOverridesAdvertisedSize() {
        assertEquals(BookSource(70, 5), resolveBookSource(null, 5) { 70 })
        assertEquals(BookSource(70, 6), resolveBookSource(-1, 6) { 70 })
        assertEquals(BookSource(100, 5), resolveBookSource(100, 5) { error("Unnecessary descriptor") })
        assertThrows(IllegalStateException::class.java) { resolveBookSource(0, 5) { 70 } }
        assertThrows(IllegalStateException::class.java) { resolveBookSource(null, 5) { 0 } }
        assertNull(resolveBookSource(null, 5) { -1 })
    }

    @Test fun unknownLengthExportsStillVerifyNonemptyBytes() = runBlocking {
        val source = resolveBookSource(null, 5) { -1 }
        val bytes = ByteArray(66000) { it.toByte() }
        val destination = ByteArrayOutputStream()
        val digest = digestBook(bytes.inputStream(), source, destination)
        assertArrayEquals(bytes, destination.toByteArray())
        assertArrayEquals(digest, digestBook(destination.toByteArray().inputStream(), source))
        assertFalse(digest.contentEquals(digestBook(bytes.copyOf(20).inputStream(), source)))
        assertTrue(runCatching { digestBook(byteArrayOf().inputStream(), source) }.isFailure)
    }

    @Test fun emptyUnknownShortAndOverlongSourcesFailVerification() = runBlocking {
        for (size in listOf(-1L, 0L)) {
            assertThrows(IllegalStateException::class.java) { BookSource(size, 0) }
        }
        val source = BookSource(65537, 1)
        for (size in listOf(0, 7, 65536, 65538)) {
            val failure = runCatching {
                digestBook(ByteArray(size).inputStream(), source, ByteArrayOutputStream())
            }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
        }
    }

    @Test fun verifiedCopyChecksBothLengthAndContentsAcrossBuffers() = runBlocking {
        val bytes = ByteArray(65537) { it.toByte() }
        val source = BookSource(bytes.size.toLong(), 1)
        val destination = ByteArrayOutputStream()
        val digest = digestBook(bytes.inputStream(), source, destination)
        assertArrayEquals(bytes, destination.toByteArray())
        assertArrayEquals(digest, digestBook(destination.toByteArray().inputStream(), source))
        bytes[65536]++
        assertFalse(digest.contentEquals(digestBook(bytes.inputStream(), source)))
    }
}

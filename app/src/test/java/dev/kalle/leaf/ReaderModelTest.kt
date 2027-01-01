package dev.kalle.leaf

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ReaderModelTest {
    @Test fun epubFontSnapshotCopiesOnlyTypographyAndKeepsPublisherChoice() {
        val source = ReadingStyle(dark = false, textSp = 23f, readerFont = "literata")
        val base = ReadingStyle(ink = .5f, brightness = .6f, pdfZoom = 2f, publisherFont = true)
        val next = base.withFont(source.epubFont)
        assertEquals(base.copy(textSp = 23f, readerFont = "literata", publisherFont = false), next)
        assertEquals("book", next.withFont(base.epubFont).fontChoice)
        assertEquals(base.textSp, next.withFont(base.epubFont).textSp)
        assertEquals("literata", next.withFont(base.epubFont).readerFont)
    }

    @Test fun styleBoundsProtectTextAndScreenLegibility() {
        val s = ReadingStyle(ink = -1f, brightness = 0f, textSp = 200f, pdfZoom = 20f).normalized()
        assertEquals(.3f, s.ink); assertEquals(.01f, s.brightness)
        assertEquals(48f, s.textSp); assertEquals(4f, s.pdfZoom)
    }
    @Test fun progressIncludesTheCurrentPageAndHandlesEmptyLegacyCounts() {
        assertEquals(.5f, Place(chapter = 1, page = 1, pages = 2, chapters = 4).fraction)
        assertEquals(0f, Place(page = 0, pages = 0, chapters = 0).fraction)
        assertEquals(1f, Place(chapter = 3, page = 4, pages = 5, chapters = 4).fraction)
    }
    @Test fun narrationBeforeOpeningTheReaderKeepsTheCursorWithoutFinishingTheBook() {
        val epub = JSONObject().apply { recordNarration("epub", SpeechCursor(2, 45)) }
        val pdf = JSONObject().apply { recordNarration("pdf", SpeechCursor(3, 92)) }
        val passage = JSONObject(epub.toString()).readPlace()
        val page = JSONObject(pdf.toString()).readPlace()
        assertEquals(2, passage.chapter)
        assertEquals(45, passage.offset)
        assertEquals(3, page.page)
        assertEquals(92, pdf.getInt("speechOffset"))
        for (place in listOf(passage, page, JSONObject("""{"started":true,"chapter":0,"offset":12}""").readPlace())) {
            assertTrue(place.started)
            assertFalse(place.finished)
            assertEquals(0f, place.fraction)
        }
        assertTrue(page.copy(pages = 4, chapters = 1).finished)
        assertTrue(Place(pages = 1, chapters = 1, started = true).finished)
    }

    @Test fun narrationEnteringTheLastChapterDoesNotReuseThePreviousPageCount() {
        val saved = JSONObject("""{"chapter":0,"chapters":2,"page":0,"pages":1,"bookPage":1,"bookPages":9}""")
        saved.recordNarration("epub", SpeechCursor(1, 0))
        val place = saved.readPlace()
        assertFalse(place.finished)
        assertNull(place.bookPage)
        assertEquals(.5f, place.fraction)
        assertTrue(place.copy(page = 7, pages = 8).finished)
    }
    @Test fun identityIsStableForEachDocumentRatherThanFilename() {
        assertEquals(stableId("provider:one"), stableId("provider:one"))
        assertNotEquals(stableId("provider:one"), stableId("provider:two"))
    }
    @Test fun archivePathsCannotEscapePublication() {
        val root = Files.createTempDirectory("leaf-safe").toFile()
        try {
            assertEquals(File(root, "book/chapter.xhtml").canonicalFile, Epub.safeFile(root, "book/./chapter.xhtml"))
            assertThrows(IllegalArgumentException::class.java) { Epub.safeFile(root, "../outside") }
            assertThrows(IllegalArgumentException::class.java) { Epub.safeFile(root, "book/../../outside") }
        } finally { root.deleteRecursively() }
    }
    @Test fun extractionRejectsTraversalWithoutWritingOutside() {
        val root = Files.createTempDirectory("leaf-zip").toFile()
        try {
            val zip = File(root, "book.epub")
            ZipOutputStream(zip.outputStream()).use {
                it.putNextEntry(ZipEntry("../escaped.txt")); it.write("unsafe".toByteArray()); it.closeEntry()
            }
            assertThrows(IllegalArgumentException::class.java) { Epub.extract(zip, File(root, "publication")) }
            assertFalse(File(root, "escaped.txt").exists())
        } finally { root.deleteRecursively() }
    }
}

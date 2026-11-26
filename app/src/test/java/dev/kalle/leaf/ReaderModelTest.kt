package dev.kalle.leaf

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ReaderModelTest {
    @Test fun styleBoundsProtectTextAndScreenLegibility() {
        val s = ReadingStyle(ink = -1f, brightness = 0f, textSp = 200f, pdfZoom = 20f).normalized()
        assertEquals(.3f, s.ink); assertEquals(.01f, s.brightness)
        assertEquals(48f, s.textSp); assertEquals(4f, s.pdfZoom)
    }
    @Test fun progressIncludesTheCurrentPageAndHandlesEmptyLegacyCounts() {
        assertEquals(.5f, Place(chapter = 1, page = 1, pages = 2, chapters = 4).fraction)
        assertEquals(1f, Place(page = 0, pages = 0, chapters = 0).fraction)
        assertEquals(1f, Place(chapter = 3, page = 4, pages = 5, chapters = 4).fraction)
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

package dev.kalle.leaf

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class AppLanguageTest {
    @Test fun englishDefaultAndOpaqueBookTitles() {
        assertEquals(Locale.ENGLISH, AppLanguage.locale)
        assertEquals("Settings", "Settings".ui())
        assertEquals("Read @1, Åsa", ui("Read @1", "@1, Åsa"))
        assertEquals("Inställningar", swedishLabels["Settings"])
        assertEquals("Ljudboksuppspelning", swedishLabels["Audiobook playback"])
    }

    @Test fun translatedTemplatesKeepAllArgumentsAndNoBlankLabels() {
        val slot = Regex("@[1-9]")
        fun slots(text: String) = slot.findAll(text).map { it.value }.sorted().toList()
        swedishLabels.forEach { (key, value) ->
            assertTrue(key, value.isNotBlank())
            assertEquals(key, slots(key), slots(value))
        }
    }

    @Test fun incompleteEpubKeepsTheDiagnosticAndOtherFailuresKeepTheirOwnRecovery() {
        val detail = "zip END header not found"
        val failure = java.util.zip.ZipException(detail)
        val guidance = "This EPUB may be incomplete or damaged. Try a fresh copy."
        assertEquals("$guidance\n\n$detail", bookOpenMessage("epub", failure))
        assertTrue(swedishLabels.containsKey(guidance))
        assertEquals(detail, bookOpenMessage("pdf", failure))
        assertEquals("Permission denied", bookOpenMessage("epub", SecurityException("Permission denied")))
        assertEquals("Unsupported compression", bookOpenMessage("epub", java.util.zip.ZipException("Unsupported compression")))
        assertEquals("This book could not be opened.", bookOpenMessage("epub", Exception()))
    }

    @Test fun readingControlsAndRecoveryLabelsAreTranslated() {
        val labels = TurnStyle.entries.flatMap { listOf(it.label, it.blurb) } +
            NarrationComponent.entries.map { it.explanation } + BrowseMode.entries.map { it.label } +
            listOf("Return to page @1", "Go to page", "Font for this book", "No matching copies for “@1”.",
                "@1 added to @2", "@1 removed from @2", "@1 moved to @2", "Library views", "Add a folder · EPUB & PDF",
                "Install or update Sir Knote to sync comments.", "Saved here", "On this device", "New EPUBs · @1 · @2 sp",
                "Use this font and size for new EPUBs", "Use the last font and size for new EPUBs") +
            mainShelfRecords().map { it.name }
        assertEquals(emptyList<String>(), labels.filterNot(swedishLabels::containsKey))
    }
}

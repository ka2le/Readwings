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

    @Test fun readingControlsAndRecoveryLabelsAreTranslated() {
        val labels = TurnStyle.entries.flatMap { listOf(it.label, it.blurb) } +
            NarrationComponent.entries.map { it.explanation } + BrowseMode.entries.map { it.label } +
            mainShelfRecords().map { it.name }
        assertEquals(emptyList<String>(), labels.filterNot(swedishLabels::containsKey))
    }
}

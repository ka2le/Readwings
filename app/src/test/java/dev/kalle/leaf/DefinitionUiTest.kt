package dev.kalle.leaf

import android.app.SearchManager
import android.content.Intent
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import android.graphics.Canvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DefinitionUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun capture(activity: ComponentActivity, name: String) {
        val dir = System.getenv("READWINGS_RENDER") ?: return
        val image = compose.runOnIdle {
            val view = activity.findViewById<android.view.View>(android.R.id.content)
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun shortActionsSurroundTheWordAndMoveWithSelection() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        var anchor by mutableStateOf(SelectionAnchor(.5f, .47f, .51f, true))
        var compact by mutableStateOf(false)
        val clicks = mutableListOf<SelectionAction>()
        activity.setContent {
            MaterialTheme(colorScheme = if (compact) DayScheme else NightScheme, typography = LeafType) {
                CompositionLocalProvider(LocalDensity provides Density(1f, if (compact) 1.5f else 1f)) {
                    Surface(Modifier.size(if (compact) 280.dp else 360.dp, if (compact) 310.dp else 620.dp)) {
                        SelectionMenu(anchor, !compact) { clicks += it }
                    }
                }
            }
        }
        fun bounds(title: String) = compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot
        assertTrue(bounds("Comment").bottom < 620 * .47f)
        assertTrue(bounds("Search").top > 620 * .51f)
        capture(activity, "word-menu")
        for (action in SelectionAction.entries) {
            compose.onNodeWithText(action.caption).assertIsDisplayed().assertHasClickAction().performClick()
        }
        compose.runOnIdle {
            assertEquals(SelectionAction.entries, clicks)
            compact = true
            anchor = SelectionAnchor(.98f, .01f, .08f, true)
        }
        for (action in SelectionAction.entries) compose.onNodeWithText(action.caption).assertIsDisplayed()
        assertTrue(bounds("Read").top > 310 * .08f)
        assertTrue(bounds("Blund").right <= 280)
        assertTrue("Keep Comment on one line", bounds("Comment").height < 100f)
        capture(activity, "word-menu-edge")
        compose.runOnIdle { anchor = SelectionAnchor(.02f, .91f, .97f, true) }
        assertTrue(bounds("Define").left >= 0)
        assertTrue(bounds("Blund").bottom < 310 * .91f)
        compose.runOnIdle { anchor = SelectionAnchor(.5f, .15f, .74f, false) }
        compose.onNodeWithText("Define").assertDoesNotExist()
        compose.onNodeWithText("Search").assertDoesNotExist()
        compose.onNodeWithText("Comment").assertIsDisplayed()
        compose.onNodeWithText("Copy").assertIsDisplayed()
        controller.pause().stop().destroy()
    }

    @Test fun selectionAndMissingModelRecoveryKeepTheWordAndSearchAvailable() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        var term by mutableStateOf<String?>(null)
        var compact by mutableStateOf(false)
        activity.lookup(SelectionAction.DEFINE, "  spire ", true) { word, above ->
            assertTrue(above)
            term = word
        }
        activity.setContent {
            MaterialTheme(colorScheme = DayScheme, typography = LeafType) {
                CompositionLocalProvider(LocalDensity provides Density(1f, if (compact) 1.5f else 1f)) {
                    Surface(Modifier.size(if (compact) 280.dp else 360.dp, if (compact) 270.dp else 620.dp)) {
                        Text("The tall spire stood above a row of houses on the far side of the water.",
                            Modifier.padding(start = 24.dp, end = 24.dp, top = 280.dp), style = MaterialTheme.typography.titleLarge)
                        term?.let { DefinitionOverlay(it, above = true) { term = null } }
                    }
                }
            }
        }
        compose.onNodeWithText("spire").assertIsDisplayed()
        compose.onNodeWithText("Choose model folder").assertIsDisplayed()
        compose.onNodeWithText("Open model file").assertIsDisplayed()
        capture(activity, "definition")
        compose.runOnIdle { compact = true }
        compose.onNodeWithText("Open model file").performScrollTo().assertIsDisplayed()
        capture(activity, "definition-compact")
        compose.onNodeWithText("Search").assertIsDisplayed().performClick()
        compose.runOnIdle {
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(Intent.ACTION_WEB_SEARCH, intent.action)
            assertEquals("spire", intent.getStringExtra(SearchManager.QUERY))
        }
        compose.onNodeWithText("Open model file").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, shadowOf(activity).nextStartedActivity.action)
            assertEquals("spire", term)
        }
        compose.onNodeWithContentDescription("Close definition").performClick()
        compose.onNodeWithText("spire").assertDoesNotExist()
        controller.pause().stop().destroy()
    }

    @Test fun missingSavedFileOffersRepairAndUnavailableSearchLeavesSelectionIntact() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val missing = object : ContextWrapper(activity) {
            override fun startActivity(intent: Intent) { throw ActivityNotFoundException() }
        }
        assertFalse(missing.lookup(SelectionAction.SEARCH, "spire", false) { _, _ -> fail() })
        val model = GemmaModel("file:///nonexistent/gemma.litertlm", GEMMA_FILE, true, true, true, false, true)
        val store = GemmaStore(activity)
        store.save(GemmaLibrary().select(model))
        activity.setContent {
            MaterialTheme(colorScheme = NightScheme, typography = LeafType) {
                DefinitionOverlay("spire", above = false) {}
            }
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText(GemmaProblem.ACCESS.label).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Open model file").assertIsDisplayed()
        compose.onNodeWithText("Search").assertIsDisplayed()
        compose.onNodeWithText("Use GPU").assertDoesNotExist()
        capture(activity, "definition-recovery")
        assertEquals(model, GemmaStore(activity).restore().model)
        controller.pause().stop().destroy()
    }

    @Test fun wheelUpdatesWhenMeasuredCountsArriveAndKeepsItsCloseAction() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val haptics = Haptics(activity) { false }
        var place by mutableStateOf(Place(page = 2, pages = 7, chapters = 2, started = true))
        var closed = false
        activity.setContent {
            MaterialTheme(colorScheme = NightScheme, typography = LeafType) {
                SettingsWheel(Modifier.size(318.dp), ReadingStyle(), "epub", place, haptics, false,
                    onClose = { closed = true }, onLibrary = {}, onTheme = {}, onNarrate = {}, onPanel = {})
            }
        }
        val center = compose.onNodeWithContentDescription("Close reading controls")
        center.assertIsDisplayed()
        compose.runOnIdle { place = place.copy(bookPage = 128, bookPages = 547) }
        center.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Page 128 of 547 · 23%"))
        capture(activity, "progress")
        center.performClick()
        compose.runOnIdle { assertTrue(closed) }
        controller.pause().stop().destroy()
    }
}

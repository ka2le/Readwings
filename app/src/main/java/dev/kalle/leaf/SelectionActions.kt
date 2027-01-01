package dev.kalle.leaf

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.widget.Toast

/** Viewport fractions keep WebView CSS pixels and zoomed PDF page coordinates out of Compose. */
internal data class SelectionAnchor(val centerX: Float, val top: Float, val bottom: Float, val short: Boolean)

internal enum class SelectionAction(val label: String, val accent: Int) {
    NARRATE("Read aloud from here", 3),
    NOTE("Comment", 4),
    COPY("Copy", 5),
    DEFINE("Define", 1),
    SEARCH("Search", 2),
    BLUND("Open in Blund", 0);

    val caption get() = when (this) {
        NARRATE -> if (AppLanguage.locale.language == "sv") "Läs" else "Read"
        BLUND -> "Blund"
        else -> label.ui()
    }

    val icon get() = when (this) {
        NARRATE -> LeafIcons.Audio
        NOTE -> LeafIcons.Comment
        COPY -> LeafIcons.Copy
        DEFINE -> LeafIcons.Book
        SEARCH -> LeafIcons.Search
        BLUND -> LeafIcons.Moon
    }
}

internal fun lookupTerm(quote: String): String? =
    quote.trim().replace(Regex("\\s+"), " ").takeIf { it.length in 1..160 }

internal fun Context.searchWord(term: String): Boolean = try {
    startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, term))
    true
} catch (_: android.content.ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

/** Keep the selection and Copy available if Android can't handle a search. */
internal fun Context.lookup(action: SelectionAction, quote: String, lowerHalf: Boolean,
    define: (String, Boolean) -> Unit): Boolean {
    val term = lookupTerm(quote)
    val error = when {
        term == null -> "Select a word or short phrase."
        action == SelectionAction.DEFINE -> { define(term, lowerHalf); return true }
        searchWord(term) -> return true
        else -> "No web search app available. Copy the text to search elsewhere."
    }
    Toast.makeText(this, error.ui(), Toast.LENGTH_LONG).show()
    return false
}

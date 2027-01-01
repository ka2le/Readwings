package dev.kalle.leaf

import java.math.BigDecimal
import kotlin.math.ceil

internal data class ReadingPages(val current: Int, val total: Int) {
    val label get() = ui("Page @1 of @2", current, total)
}

/** EPUB's page/pages are local to the section, even while the book is being counted. */
internal fun Place.readingPages(format: String): ReadingPages? = when {
    format == "pdf" && page in 0 until pages -> ReadingPages(page + 1, pages)
    format == "epub" && bookPage != null && bookPages != null && bookPage in 1..bookPages ->
        ReadingPages(bookPage, bookPages)
    else -> null
}

internal fun Place.progressLabel(format: String, read: Boolean): String {
    val pages = if (started) readingPages(format) else null
    return when {
        read -> if (pages == null) "Read".ui() else "Read".ui() + " · " + pages.label
        !started -> "Not started".ui()
        pages != null -> pages.label
        else -> "≈${(fraction * 100).toInt()}%"
    }
}

/** Reading progress counts the page just reached. An exact boundary is the previous page. */
internal fun progressPageIndex(fraction: Float, total: Int): Int =
    (ceil(fraction.coerceIn(0f, 1f) * total).toInt() - 1).coerceAtLeast(0)

/** First printable percentage inside the starting page. Increase precision for long books
 * or when converting through the percentage field's Float would cross a page boundary. */
internal fun chapterStartPercent(startIndex: Int, total: Int): String {
    if (startIndex == 0) return "0"
    var steps = 1000L
    for (digits in 1..6) {
        val first = startIndex * steps / total + 1
        // A decimal just above a boundary can round back onto it as a Float.
        // Try the adjacent tick too before adding another decimal place.
        for (tick in first..first + 1) {
            val percent = BigDecimal.valueOf(tick, digits).stripTrailingZeros()
            val page = progressPageIndex(percent.toFloat() / 100, total)
            if (page == startIndex) return percent.toPlainString()
            if (page > startIndex) break
        }
        steps *= 10
    }
    return ((startIndex + .5) * 100 / total).toString()
}

/** Complete, measured section counts. No estimate is presented as a book page. */
internal data class BookPages(val sectionPages: List<Int> = emptyList(), val notePages: Map<String,Int> = emptyMap(),
    val error: String? = null) {
    val ready get() = sectionPages.isNotEmpty() && sectionPages.all { it > 0 }
    val total: Int? get() = if(ready) sectionPages.sum() else null
    val counted get() = sectionPages.count { it > 0 }
    fun page(chapter: Int, localPage: Int): Int? = if(ready && chapter in sectionPages.indices)
        sectionPages.take(chapter).sum()+localPage.coerceIn(0,sectionPages[chapter]-1)+1 else null
    fun destination(page: Int): Pair<Int,Int>? {
        if(!ready || page !in 0 until sectionPages.sum()) return null
        var remaining=page
        sectionPages.forEachIndexed { chapter,count -> if(remaining<count) return chapter to remaining; remaining-=count }
        return null
    }
}

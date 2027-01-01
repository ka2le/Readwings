package dev.kalle.leaf

import java.text.BreakIterator

internal data class TitleDifference(val shared: Int, val word: IntRange)

/** Sorted neighbours include the title with the longest matching prefix, even on an author-sorted shelf. */
internal fun titleDifferences(titles: List<String>): Map<String, TitleDifference> {
    val ordered = titles.distinct().sorted()
    val words = Regex("""[\p{L}\p{M}\p{N}]+(?:[-'’][\p{L}\p{M}\p{N}]+)*""")
    return buildMap {
        ordered.forEachIndexed { index, title ->
            val neighbour = listOfNotNull(ordered.getOrNull(index - 1), ordered.getOrNull(index + 1))
                .maxByOrNull { title.commonPrefixWith(it).length } ?: return@forEachIndexed
            val shared = title.commonPrefixWith(neighbour).length
            if (shared == 0) return@forEachIndexed
            // In "Volume 1 Edition" versus "Volume 12 Edition" the shorter number ends exactly at the split.
            val word = words.findAll(title).firstOrNull {
                it.range.last >= shared || (it.range.last + 1 == shared && neighbour.getOrNull(shared)?.isLetterOrDigit() == true)
            } ?: return@forEachIndexed
            if (word.range.first > 0) put(title, TitleDifference(shared, word.range))
        }
    }
}

/** Keep the usual ellipsis if it leaves the distinguishing part visible. */
internal fun editionLabel(title: String, difference: TitleDifference, middleEllipsis: Boolean = false,
    fits: (String) -> Boolean): String {
    if (fits(title)) return title
    val start = title.take(difference.shared + 1)
    if (middleEllipsis) {
        // The compact card divides its one line between the start and end.
        val end = title.substring(difference.word.first)
        if (fits("$start…$start") || fits("$end…$end")) return title
    } else if (fits("$start…")) return title
    val prefix = title.take(difference.word.first).trim().takeWhile { !it.isWhitespace() }
    val word = title.substring(difference.word)
    if (fits("$prefix…$word")) return "$prefix…$word"
    if (fits("$prefix…\n$word")) return "$prefix…\n$word"
    // At large type a thin binding may have room for only part of the prefix.
    val characters = BreakIterator.getCharacterInstance().apply { setText(prefix) }
    var best = if (fits(word)) word else return title
    var end = characters.next()
    while (end != BreakIterator.DONE && end < prefix.length) {
        val label = prefix.take(end) + "…" + word
        if (!fits(label)) break
        best = label
        end = characters.next()
    }
    return best
}

/** Keep the usual full ending whenever the last line can already show the differing word. */
internal fun cardLastLine(title: String, start: Int, difference: TitleDifference?, fits: (String) -> Boolean): String {
    val tail = title.substring(start).replace('\n', ' ')
    if (difference == null || difference.word.first < start || fits(tail) ||
        fits("…" + title.substring(difference.word.first))) return tail
    val word = title.substring(difference.word)
    return when {
        fits("…$word") -> "…$word"
        fits(word) -> word
        else -> tail
    }
}

package dev.kalle.leaf

import org.junit.Assert.*
import org.junit.Test

class CollectionViewTest {
    private fun book(id: String) = Book(id, "content://local/$id", "root", "$id.epub", id)
    @Test fun subseriesAndFractionalBookNumbersUseNumericOrder() {
        val a = book("four"); val b = book("twoPointFive"); val c = book("ten")
        val infos = mapOf(a.id to BookInfo("Four", seriesPath = listOf(SeriesPart("World"), SeriesPart("Second", 2.0)), bookNumber = 4.0),
            b.id to BookInfo("Two and a half", seriesPath = listOf(SeriesPart("World"), SeriesPart("First", 1.0)), bookNumber = 2.5),
            c.id to BookInfo("Ten", seriesPath = listOf(SeriesPart("World"), SeriesPart("Second", 2.0)), bookNumber = 10.0))
        val all = listOf(c, a, b)
        assertEquals(listOf("First", "Second"), collectionView(all, { infos.getValue(it.id) }, BrowseMode.SERIES, listOf("World"), "").groups.map { it.name })
        assertEquals(listOf(a, c), collectionView(all, { infos.getValue(it.id) }, BrowseMode.SERIES, listOf("World", "Second"), "").books)
        assertEquals("World › 2. Second · Book 4", infos.getValue(a.id).seriesLabel())
        assertEquals("2.5", seriesNumber(2.5))
    }
    @Test fun coauthorsAndGenresRemainIndependentMemberships() {
        val book = book("shared")
        val info = BookInfo("Shared", listOf("A", "B"), listOf("Fantasy", "Adventure"))
        assertEquals(listOf("A", "B"), collectionView(listOf(book), { info }, BrowseMode.AUTHORS, emptyList(), "").groups.map { it.name })
        assertEquals(listOf(book), collectionView(listOf(book), { info }, BrowseMode.GENRES, listOf("Fantasy"), "").books)
        assertEquals(listOf(book), collectionView(listOf(book), { info }, BrowseMode.AUTHORS, listOf("B"), "").books)
    }
    @Test fun unknownMetadataDoesNotHideBooksAndSearchIncludesOrganization() {
        val a = book("known"); val b = book("unknown")
        val known = BookInfo("Known", listOf("Writer"), listOf("Science fiction"), listOf(SeriesPart("Universe")), 4.0)
        val lookup: (Book) -> BookInfo = { if (it == a) known else BookInfo("Unknown") }
        val view = collectionView(listOf(a, b), lookup, BrowseMode.SERIES, emptyList(), "")
        assertEquals(listOf(b), view.books); assertEquals("Universe", view.groups.single().name)
        assertEquals(listOf(a), collectionView(listOf(a, b), lookup, BrowseMode.ALL, emptyList(), "science fiction").books)
    }
    @Test fun editionsWithTheSameTitleRemainSeparateBooks() {
        val a = book("edition1"); val b = book("edition2")
        assertEquals(2, collectionView(listOf(a, b), { BookInfo("Same title") }, BrowseMode.ALL, emptyList(), "Same").books.size)
    }
}

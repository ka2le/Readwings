package dev.kalle.leaf

import org.junit.Assert.*
import org.junit.Test

class LibraryLayoutTest {
    private val dune = Book("dune", "uri:dune", "root", "Dune.epub", "Dune")
    private val copy = Book("copy", "uri:copy", "other", "Dune2.epub", "Dune")
    private val other = Book("other", "uri:other", "root", "Other.epub", "Other")
    private val books = listOf(dune, copy, other)
    private fun info(b: Book) = BookInfo(b.title, listOf(if (b == other) "Other author" else "Frank Herbert"),
        listOf("Science fiction"), if (b == other) emptyList() else listOf(SeriesPart("Dune")))

    @Test fun hidingAFolderHidesItsBooksAndLinkedCopiesEverywhere() {
        val state = LibraryLayout(shelves = listOf(BookShelfRecord("folder", "Dune", members = listOf(dune.id), hidden = true)))
        val visible = books.filter { it.id !in state.hiddenIds(books, ::info) }
        assertEquals(listOf(other), visible)
        assertEquals(listOf(other), collectionView(visible, ::info, BrowseMode.GENRES, listOf("Science fiction"), "").books)
        assertEquals(emptySet<String>(), state.copy(shelves = state.shelves.map { it.copy(hidden = false) }).hiddenIds(books, ::info))
    }
    @Test fun movingFoldersPreservesOverlappingTags() {
        val state = LibraryLayout(shelves = listOf(BookShelfRecord("a", "First", members = listOf(dune.id)),
            BookShelfRecord("b", "Second"), BookShelfRecord("tag", "Science fiction", false, listOf(dune.id))))
        val moved = state.assign(setOf(dune.id), "b")
        assertTrue(moved.shelves[0].members.isEmpty()); assertEquals(listOf(dune.id), moved.shelves[1].members)
        assertEquals(listOf(dune.id), moved.shelves[2].members)
        assertEquals(moved, moved.assign(setOf(dune.id), "b"))
        assertEquals("Dune moved to Second", moved.changeSummary(state) { dune.title })
    }
    @Test fun undoNamesTheSavedMembershipChangeRatherThanTheWholeSelection() {
        val tag = BookShelfRecord("tag", "Club @1", folder = false)
        val start = LibraryLayout()
        val three = start.copy(shelves = listOf(tag)).assign(books.map { it.id }.toSet(), tag.id)
        fun title(id: String) = books.first { it.id == id }.title
        assertEquals("3 added to Club @1", three.changeSummary(start, ::title))
        val two = three.copy(shelves = listOf(tag.copy(members = listOf(dune.id, copy.id))))
        assertEquals("Other removed from Club @1", two.changeSummary(three, ::title))
        assertEquals("Other added to Club @1", three.changeSummary(two, ::title))
    }
    @Test fun duplicateSuggestionsNeedAuthorsAndKeepEditionsIndependent() {
        assertEquals(listOf(listOf(dune, copy)), duplicateCandidates(books, ::info))
        assertTrue(duplicateCandidates(books) { BookInfo(it.title) }.isEmpty())
        assertEquals(2, LibraryLayout().copies(books, ::info).size)
        assertEquals(3, LibraryLayout(groupCopies = false).copies(books, ::info).size)
        assertNotEquals(duplicateKey(BookInfo("Dune", listOf("Frank Herbert"))), duplicateKey(BookInfo("Dune Messiah", listOf("Frank Herbert"))))
    }
    @Test fun mergingOverlappingGroupsIsTransitiveAndReversible() {
        val state = LibraryLayout(groupCopies = false).merge(setOf(dune.id, copy.id)).merge(setOf(copy.id, other.id))
        assertEquals(1, state.merged.size); assertEquals(books.toSet(), state.copies(books, ::info).single().toSet())
        assertEquals(3, state.copy(merged = emptyList()).copies(books, ::info).size)
    }
    @Test fun ruleShelvesAlsoHideNewBooksAndPinnedOrderIsStable() {
        val state = LibraryLayout(shelves = listOf(BookShelfRecord("series", "Dune", false, hidden = true, rule = "series", value = "Dune")),
            pinned = setOf(other.id), orders = mapOf("all" to listOf(copy.id, dune.id)))
        assertEquals(setOf(dune.id, copy.id), state.hiddenIds(books, ::info))
        assertEquals(listOf(other, copy, dune), state.ordered(books, "all"))
    }

    @Test fun mainShelvesStayCoarseAndExplicitFolderMovesOverrideCategories() {
        val state = LibraryLayout().withMainShelves()
        assertEquals(6, state.shelves.size)
        assertEquals("Sci fi", mainCategory(info(dune)))
        val fantasy = state.shelves.first { it.name == "Fantasy" }
        val moved = state.assign(setOf(dune.id), fantasy.id)
        assertEquals(listOf(dune), moved.members(fantasy, books, ::info))
        assertFalse(moved.members(state.shelves.first { it.name == "Sci fi" }, books, ::info).contains(dune))
        assertEquals("Novels", mainCategory(BookInfo("A Gentleman in Moscow", genres = listOf("Historical fiction"))))
        assertEquals("Non-fiction", mainCategory(BookInfo("A life", genres = listOf("Biography", "Memoir"))))
    }
    @Test fun physicalFoldersFollowShelfAuthorAndSeriesAndNamesCannotEscapeTarget() {
        val value = BookInfo("Dune", listOf("Frank Herbert"), listOf("Science fiction"), listOf(SeriesPart("Dune"), SeriesPart("Subseries")), 2.5)
        val state = LibraryLayout().withMainShelves()
        assertEquals(listOf("Sci fi", "Frank Herbert", "Dune", "Subseries"), destinationFolders(dune, value, state))
        assertEquals(listOf("Sci fi", "Dune", "Subseries"), destinationFolders(dune, value, state.copy(shelfSort = mapOf("category:Sci fi" to "title"))))
        assertFalse(safeFolderName("../../Dune\\books").contains('/'))
        assertTrue(destinationFilename(dune, value).startsWith("02.5 - Dune"))
    }
}

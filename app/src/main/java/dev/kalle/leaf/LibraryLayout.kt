package dev.kalle.leaf

import java.text.Normalizer
import java.util.Locale

/** Folders have exclusive membership; tags can overlap. Neither changes a source file. */
data class BookShelfRecord(val id: String, val name: String, val folder: Boolean = true,
    val members: List<String> = emptyList(), val hidden: Boolean = false,
    val rule: String = "", val value: String = "") {
    fun contains(book: Book, info: BookInfo): Boolean = book.id in members || when (rule) {
        "source" -> book.sourceFolder == value
        "series" -> info.seriesPath.any { it.name == value }
        "genre" -> value in info.genres
        "author" -> value in info.authors
        "category" -> mainCategory(info) == value
        else -> false
    }
}

data class LibraryLayout(val shelves: List<BookShelfRecord> = emptyList(), val pinned: Set<String> = emptySet(),
    val favourites: Set<String> = emptySet(), val hidden: Set<String> = emptySet(), val removed: Set<String> = emptySet(),
    val merged: List<List<String>> = emptyList(), val orders: Map<String, List<String>> = emptyMap(),
    val groupCopies: Boolean = true, val shelfSort: Map<String, String> = emptyMap())

fun duplicateKey(info: BookInfo): String? {
    fun clean(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    val title = clean(info.title)
    val authors = info.authors.map(::clean).filter { it.isNotBlank() }.sorted()
    return if (title.isBlank() || authors.isEmpty()) null else "$title|${authors.joinToString("|")}"
}

fun duplicateCandidates(books: List<Book>, info: (Book) -> BookInfo): List<List<Book>> = books
    .groupBy { duplicateKey(info(it)) ?: "id:${it.id}" }.values.filter { it.size > 1 }

fun LibraryLayout.folderFor(book: Book, info: BookInfo): BookShelfRecord? = shelves.firstOrNull { it.folder && book.id in it.members }
    ?: shelves.firstOrNull { it.folder && it.contains(book, info) }

fun LibraryLayout.members(shelf: BookShelfRecord, books: List<Book>, info: (Book) -> BookInfo): List<Book> =
    books.filter { b -> if (shelf.folder) folderFor(b, info(b))?.id == shelf.id else shelf.contains(b, info(b)) }

fun LibraryLayout.withMainShelves(): LibraryLayout = copy(shelves = shelves + mainShelfRecords().filter { d -> shelves.none { it.id == d.id } })

fun mainCategory(info: BookInfo): String {
    val genres = info.genres.joinToString(" ").lowercase(Locale.ROOT).replace('-', ' ')
    return when {
        Regex("non ?fiction|biograph|memoir|history|science(?! fiction)|philosoph|self help|business|travel|religion|psycholog|cook|essay").containsMatchIn(genres) -> "Non-fiction"
        Regex("fantasy|myth|fairy").containsMatchIn(genres) -> "Fantasy"
        Regex("science fiction|sci ?fi|space opera|cyberpunk|dystopia").containsMatchIn(genres) -> "Sci fi"
        Regex("classic").containsMatchIn(genres) -> "Classics"
        !genres.contains("speculative fiction") && Regex("novel|literary|historical fiction|contemporary fiction|romance|mystery|thriller|crime|horror|fiction").containsMatchIn(genres) -> "Novels"
        else -> "Other"
    }
}

fun mainShelfRecords(): List<BookShelfRecord> = listOf("Fantasy", "Sci fi", "Classics", "Novels", "Non-fiction", "Other").map {
    BookShelfRecord("category:$it", it, folder = true, rule = "category", value = it)
}

/** Series remain contiguous within the author/title order, with numeric book order inside a run. */
fun orderBooksOnShelf(books: List<Book>, info: (Book) -> BookInfo, sort: String): List<Book> {
    fun group(b: Book): String = info(b).seriesPath.firstOrNull()?.name ?: info(b).title
    return books.sortedWith(compareBy<Book> { if (sort == "author") info(it).authors.firstOrNull().orEmpty().lowercase(Locale.ROOT) else "" }
        .thenBy { group(it).lowercase(Locale.ROOT) }
        .thenBy { info(it).seriesPath.joinToString("|") { p -> (p.number?.let { n -> "%012.3f".format(Locale.ROOT, n) } ?: "~") + p.name.lowercase(Locale.ROOT) } }
        .thenBy { info(it).bookNumber ?: Double.MAX_VALUE }.thenBy { info(it).title.lowercase(Locale.ROOT) })
}

fun LibraryLayout.copies(books: List<Book>, info: (Book) -> BookInfo): List<List<Book>> {
    val parent = books.associate { it.id to it.id }.toMutableMap()
    fun root(id: String): String { var r = id; while (parent[r] != r) r = parent.getValue(r); return r }
    fun join(ids: List<String>) { val present = ids.filter { it in parent }; val first = present.firstOrNull() ?: return
        present.drop(1).forEach { parent[root(it)] = root(first) } }
    merged.forEach(::join)
    if (groupCopies) duplicateCandidates(books, info).forEach { join(it.map(Book::id)) }
    return books.groupBy { root(it.id) }.values.toList()
}

/** Hiding any shelf hides its books in every other view, including linked editions. */
fun LibraryLayout.hiddenIds(books: List<Book>, info: (Book) -> BookInfo): Set<String> {
    val ids = hidden + shelves.filter { it.hidden }.flatMap { members(it, books, info) }.map { it.id }
    return copies(books, info).filter { group -> group.any { it.id in ids } }.flatten().map { it.id }.toSet()
}

fun LibraryLayout.assign(ids: Set<String>, target: String): LibraryLayout {
    val destination = shelves.firstOrNull { it.id == target } ?: return this
    return copy(shelves = shelves.map { shelf -> when {
        shelf.id == target -> shelf.copy(members = (shelf.members + ids).distinct())
        destination.folder && shelf.folder -> shelf.copy(members = shelf.members - ids)
        else -> shelf
    } })
}

fun LibraryLayout.merge(ids: Set<String>): LibraryLayout {
    if (ids.size < 2) return this
    val joined = ids + merged.filter { group -> group.any { it in ids } }.flatten()
    return copy(merged = merged.filterNot { group -> group.any { it in joined } } + listOf(joined.toList()))
}

fun LibraryLayout.ordered(books: List<Book>, key: String): List<Book> {
    val order = orders[key].orEmpty().withIndex().associate { it.value to it.index }
    return books.sortedWith(compareBy<Book> { if (it.id in pinned) 0 else 1 }.thenBy { order[it.id] ?: Int.MAX_VALUE })
}

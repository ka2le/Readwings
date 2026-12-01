package dev.kalle.leaf

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.security.MessageDigest

 data class MoveResult(val moved: Int, val originalsKept: Int)

internal fun safeFolderName(value: String): String = value.replace(Regex("[\\\\/\\p{Cntrl}:*?\"<>|]"), "_")
    .trim().trim('.').take(100).ifBlank { "Unsorted" }

internal fun destinationFolders(book: Book, info: BookInfo, layout: LibraryLayout): List<String> {
    val folder = layout.withMainShelves().folderFor(book, info)
    val series = info.seriesPath.map { it.name }
    val category = folder?.name ?: mainCategory(info)
    val inside = if (layout.shelfSort[folder?.id] == "title") series.ifEmpty { emptyList() }
        else listOf(info.authors.firstOrNull() ?: "Unknown author") + series
    return (listOf(category) + inside.filterNot { it.equals(category, true) }).map(::safeFolderName)
}

internal fun destinationFilename(book: Book, info: BookInfo): String {
    val number = info.bookNumber?.let { seriesNumber(it).substringBefore('.').padStart(2, '0') +
        (if (it % 1.0 == 0.0) "" else "." + seriesNumber(it).substringAfter('.')) + " - " }.orEmpty()
    return number + safeFolderName(info.title).take(110) + "-${book.id.take(12)}.${book.format}"
}

internal fun ensureBookDirectories(context: Context, tree: Uri, names: List<String>): Uri {
    var parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    for (name in names) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent))
        val found = context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
            var uri: Uri? = null
            while (c.moveToNext()) if (c.getString(1) == name && c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR)
                uri = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
            uri
        }
        parent = found ?: DocumentsContract.createDocument(context.contentResolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, name)
            ?: error("Could not create folder $name.")
    }
    return parent
}

internal suspend fun verifiedBookCopy(context: Context, book: Book, parent: Uri, name: String): Uri {
    val resolver = context.contentResolver
    val destination = DocumentsContract.createDocument(resolver, parent,
        if (book.format == "pdf") "application/pdf" else "application/epub+zip", name)
        ?: error("Could not create a destination file.")
    try {
        val digest = MessageDigest.getInstance("SHA-256")
        resolver.openInputStream(Uri.parse(book.uri))?.use { input ->
            resolver.openOutputStream(destination, "w")?.use { output ->
                val buffer = ByteArray(65536)
                while (true) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n); output.write(buffer, 0, n)
                }
            } ?: error("Cannot write destination.")
        } ?: error("Cannot read source. Restore source folder access first.")
        val actual = MessageDigest.getInstance("SHA-256")
        resolver.openInputStream(destination)?.use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val n = input.read(buffer); if (n < 0) break; actual.update(buffer, 0, n)
            }
        } ?: error("Cannot verify destination.")
        check(digest.digest().contentEquals(actual.digest())) { "The destination did not verify. Source was kept." }
        return destination
    } catch (e: Exception) {
        runCatching { DocumentsContract.deleteDocument(resolver, destination) }
        throw e
    }
}

/** Kept as a non-destructive primitive for export and copy verification. */
suspend fun copyBooksToFolder(context: Context, books: List<Book>, tree: Uri, progress: (Int) -> Unit): Int = withContext(Dispatchers.IO) {
    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    books.forEachIndexed { index, book ->
        verifiedBookCopy(context, book, parent, destinationFilename(book, BookInfo(book.title)))
        progress(index + 1)
    }
    books.size
}

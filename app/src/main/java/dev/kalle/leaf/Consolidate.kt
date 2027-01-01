package dev.kalle.leaf

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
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
        val cursor = context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)
            ?: error("The folder could not be read. Select it again to restore access.")
        val found = cursor.use { c ->
            c.requireCompleteListing()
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

internal class IncompleteListing(detail: String?) : IllegalStateException(
    "The folder listing is incomplete. Your saved books have been kept." +
        (detail?.takeIf { it.isNotBlank() }?.let { "\n$it" } ?: "")
)

internal fun Cursor.requireCompleteListing() {
    val status = extras
    requireCompleteListing(status.getBoolean(DocumentsContract.EXTRA_LOADING), status.getString(DocumentsContract.EXTRA_ERROR))
}

internal fun requireCompleteListing(loading: Boolean, error: String?) {
    if (loading || error != null) throw IncompleteListing(error)
}

internal data class BookSource(val size: Long, val modified: Long) {
    init { check(size > 0) { "Cannot verify the original file size. Source was kept." } }
}

private fun sourceMetadata(context: Context, uri: Uri, descriptorLength: () -> Long?): BookSource? {
    if (uri.scheme == "file") {
        val file = File(requireNotNull(uri.path))
        return BookSource(file.length(), file.lastModified())
    }
    val size = DocumentsContract.Document.COLUMN_SIZE
    val modified = DocumentsContract.Document.COLUMN_LAST_MODIFIED
    var modifiedTime = 0L
    val reportedSize = context.contentResolver.query(uri, arrayOf(size, modified), null, null, null)?.use { c ->
        c.requireCompleteListing()
        if (!c.moveToFirst()) return@use null
        val dateColumn = c.getColumnIndex(modified)
        if (dateColumn >= 0 && !c.isNull(dateColumn)) modifiedTime = c.getLong(dateColumn)
        val sizeColumn = c.getColumnIndex(size)
        if (sizeColumn < 0 || c.isNull(sizeColumn)) null else c.getLong(sizeColumn)
    }
    return resolveBookSource(reportedSize, modifiedTime, descriptorLength)
}

internal fun resolveBookSource(reportedSize: Long?, modified: Long, descriptorLength: () -> Long?): BookSource? {
    val size = reportedSize?.takeIf { it >= 0 } ?: descriptorLength()?.takeIf { it >= 0 } ?: return null
    return BookSource(size, modified)
}

// Moves must verify a fresh length independently of the bytes returned by the stream.
internal fun bookSource(context: Context, uri: Uri): BookSource = sourceMetadata(context, uri) {
    // AssetFileDescriptor.length uses the declared asset range, or fstat for an entire file.
    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
} ?: error("Cannot verify the original file size. Source was kept.")

internal suspend fun digestBook(input: InputStream, source: BookSource?, output: OutputStream? = null): ByteArray {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(65536)
    var count = 0L
    while (true) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val n = input.read(buffer)
        if (n < 0) break
        count += n
        check(n > 0 && (source == null || count <= source.size)) { "The file size did not match. Source was kept." }
        digest.update(buffer, 0, n)
        output?.write(buffer, 0, n)
    }
    check(count > 0 && (source == null || count == source.size)) { "The file size did not match. Source was kept." }
    return digest.digest()
}

internal suspend fun verifiedBookCopy(context: Context, book: Book, parent: Uri, name: String,
    source: BookSource? = null): Uri {
    val resolver = context.contentResolver
    val original = Uri.parse(book.uri)
    val destination = DocumentsContract.createDocument(resolver, parent,
        if (book.format == "pdf") "application/pdf" else "application/epub+zip", name)
        ?: error("Could not create a destination file.")
    check(original.authority != destination.authority ||
        DocumentsContract.getDocumentId(original) != DocumentsContract.getDocumentId(destination)) {
        "The destination did not verify. Source was kept."
    }
    try {
        // Exports can safely copy an unknown-length stream. Use its open descriptor so pipes are read once.
        val (expected, digest) = resolver.openAssetFileDescriptor(original, "r")?.use { asset ->
            val metadata = source ?: sourceMetadata(context, original) { asset.length }
            check(metadata == null || book.size <= 0 || metadata.size == book.size) {
                "The original file changed. Refresh your books and try again."
            }
            val expected = metadata ?: book.size.takeIf { it > 0 }?.let { BookSource(it, book.modified) }
            expected to asset.createInputStream().use { input ->
                resolver.openOutputStream(destination, "w")?.use { output ->
                    digestBook(input, expected, output)
                } ?: error("Cannot write destination.")
            }
        } ?: error("Cannot read source. Restore source folder access first.")
        val actual = resolver.openInputStream(destination)?.use { input ->
            digestBook(input, expected)
        } ?: error("Cannot verify destination.")
        check(digest.contentEquals(actual)) { "The destination did not verify. Source was kept." }
        if (source != null) check(source == bookSource(context, original)) {
            "The original file changed. Refresh your books and try again."
        }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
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

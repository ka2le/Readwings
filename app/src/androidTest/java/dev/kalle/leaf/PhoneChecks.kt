package dev.kalle.leaf

import android.content.Context
import android.net.Uri
import android.os.Environment
import kotlinx.coroutines.runBlocking
import java.io.File

fun checkPhoneDiscovery(context: Context, check: (String, Boolean) -> Unit) {
    check("Phone search has actual All files access", PhoneDiscovery.hasAccess(context))
    val root = Environment.getExternalStorageDirectory().canonicalFile
    val directory = File(root, "LeafReaderChecks-${System.nanoTime()}")
    require(directory.mkdir())
    val nested = File(directory, "Nested").apply { mkdir() }
    val one = File(directory, "First.epub"); val two = File(nested, "Second.EPUB"); val pdf = File(directory, "Ignored.pdf")
    val store = Library(context)
    try {
        val source = store.books.first { it.filename == "The Quiet Hours.epub" }
        listOf(one, two).forEach { file -> context.contentResolver.openInputStream(Uri.parse(source.uri))!!.use { input -> file.outputStream().use { input.copyTo(it) } } }
        pdf.writeText("not a book to discover")
        val found = runBlocking { store.scanPhone() }
        val discovered = store.books.filter { it.devicePath.startsWith(directory.path + "/") }
        check("Whole-phone search finds EPUBs in multiple nested directories", discovered.size == 2 && found.files.any { it.second == two })
        check("Whole-phone search excludes PDFs", discovered.none { it.format == "pdf" } && store.books.none { it.devicePath == pdf.path })
        val book = discovered.first { it.filename == "First.epub" }
        check("Discovered file URI opens as a real EPUB", Epub.open(context, book).title == "The Quiet Hours")
        val place = Place(offset = 400, page = 1, pages = 10, chapters = 3, started = true)
        store.savePlace(book.id, place)
        runBlocking { store.scanPhone() }
        check("Repeated phone search preserves identities without duplicates", store.books.count { it.id == book.id } == 1 && store.place(book.id) == place)
        val export = store.exportCollection()
        check("Phone discoveries participate in metadata JSON export", export.contains(book.id) && !export.contains("file://"))
        one.delete()
        runBlocking { store.scanPhone() }
        check("Successful rescan reconciles removed EPUB without clearing its saved position", store.books.none { it.id == book.id } && store.place(book.id) == place)
    } finally {
        one.delete(); two.delete(); pdf.delete(); nested.delete(); directory.delete()
        runBlocking { store.scanPhone() }
    }
}

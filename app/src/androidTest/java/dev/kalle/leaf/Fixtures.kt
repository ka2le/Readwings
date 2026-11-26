package dev.kalle.leaf

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.database.Cursor
import android.database.MatrixCursor
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Test-only document provider exercises the real recursive folder scanner. */
class FixtureProvider : DocumentsProvider() {
    private lateinit var folder: File
    override fun onCreate(): Boolean {
        folder = File(context!!.filesDir, "fixtures").apply { mkdirs() }
        writeEpub(File(folder, "The Quiet Hours.epub"), "The Quiet Hours", 3)
        writeEpub(File(folder, "A Long Title About Finding Your Way Back to a Book.epub"), "A Long Title About Finding Your Way Back to a Book", 2)
        File(folder, "ignored.txt").writeText("Not a book")
        File(folder, "Broken.epub").writeText("broken archive")
        val pdf = PdfDocument()
        for (i in 0..2) {
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(420, 600, i + 1).create())
            page.canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 24f }
            page.canvas.drawText("The Field Notes", 32f, 60f, paint)
            paint.textSize = 14f
            page.canvas.drawText("Page ${i + 1}", 32f, 90f, paint)
            for (line in 0..18) page.canvas.drawText("A small observation, carefully kept.", 32f, 140f + line * 20, paint)
            pdf.finishPage(page)
        }
        File(folder, "Field Notes.pdf").outputStream().use { pdf.writeTo(it) }; pdf.close()
        return true
    }
    private val cols get() = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_FLAGS)
    private fun row(id: String): Array<Any> {
        if (id == "root" || id == "nested") return arrayOf(id, if (id == "root") "Reader checks" else "Nested books",
            DocumentsContract.Document.MIME_TYPE_DIR, 0L, 0L, DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE)
        val f = File(folder, id)
        return arrayOf(id, f.name, if (f.extension == "pdf") "application/pdf" else if (f.extension == "epub") "application/epub+zip" else "text/plain",
            f.lastModified(), f.length(), 0)
    }
    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(arrayOf(
        DocumentsContract.Root.COLUMN_ROOT_ID, DocumentsContract.Root.COLUMN_DOCUMENT_ID,
        DocumentsContract.Root.COLUMN_TITLE, DocumentsContract.Root.COLUMN_FLAGS)).apply {
        addRow(arrayOf("root", "root", "Reader checks", DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD))
    }
    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor = MatrixCursor(cols).apply { addRow(row(documentId)) }
    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor = MatrixCursor(cols).apply {
        if (parentDocumentId == "root") { addRow(row("nested")); addRow(row("Field Notes.pdf")); addRow(row("ignored.txt")); addRow(row("Broken.epub")) }
        else if (parentDocumentId == "nested") {
            addRow(row("The Quiet Hours.epub")); addRow(row("A Long Title About Finding Your Way Back to a Book.epub"))
        }
    }
    override fun openDocument(documentId: String, mode: String, signal: android.os.CancellationSignal?): ParcelFileDescriptor =
        ParcelFileDescriptor.open(File(folder, documentId), ParcelFileDescriptor.MODE_READ_ONLY)
    override fun isChildDocument(parentDocumentId: String, documentId: String) = parentDocumentId == "root" || parentDocumentId == "nested"
}

fun writeEpub(file: File, title: String, chapters: Int) {
    ZipOutputStream(file.outputStream()).use { zip ->
        fun entry(name: String, text: String) {
            zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
        }
        entry("mimetype", "application/epub+zip")
        entry("META-INF/container.xml", """<?xml version="1.0"?><container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
        entry("OEBPS/book.opf", """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>$title</dc:title><dc:creator>Alex Rowan</dc:creator><dc:identifier id="id">leaf-check</dc:identifier></metadata><manifest>${(0 until chapters).joinToString("") { "<item id='c$it' href='chapter$it.xhtml' media-type='application/xhtml+xml'/>" }}</manifest><spine>${(0 until chapters).joinToString("") { "<itemref idref='c$it'/>" }}</spine></package>""")
        for (i in 0 until chapters) {
            val paragraphs = (0..70).joinToString("") { p -> "<p>Passage $p. The room was quiet, and the last of the afternoon light rested on the open book. There was no need to hurry. Each page held a little more of the world, a path that could be found again, even after a long time away. She turned the page and began to read.</p>" }
            entry("OEBPS/chapter$i.xhtml", """<!DOCTYPE html><html xmlns="http://www.w3.org/1999/xhtml"><head><title>Section ${i + 1}</title><style>body { font-family:serif; } p {margin:0 0 1em;} h1{font-weight:normal;}</style><script>window.untrustedRan=true;</script></head><body><h1>Chapter ${i + 1}</h1>$paragraphs</body></html>""")
        }
    }
}

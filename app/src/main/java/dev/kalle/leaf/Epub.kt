package dev.kalle.leaf

import android.content.Context
import android.net.Uri
import org.w3c.dom.Element
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

data class Chapter(val path: String, val title: String)
data class Epub(val directory: File, val chapters: List<Chapter>, val title: String,
    val author: String, val cover: File?, val catalog: BookInfo = BookInfo()) {
    companion object {
        fun open(context: Context, book: Book): Epub {
            // Android aliases /data/user/0 and /data/data. Keep relative manifest paths
            // on the same canonical root as safeFile's returned paths.
            val dir = File(context.filesDir, "publications/${book.id}-${book.modified}-${book.size}").canonicalFile
            val marker = File(dir, ".complete")
            if (!marker.exists()) {
                dir.mkdirs()
                val source = File(context.cacheDir, "${book.id}.epub")
                try {
                    context.contentResolver.openInputStream(Uri.parse(book.uri))?.use { input ->
                        source.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("${book.filename} could not be opened.")
                    extract(source, dir)
                    marker.writeText("ok")
                } catch (e: Exception) { dir.deleteRecursively(); throw e }
                finally { source.delete() }
            }
            val container = xml(File(dir, "META-INF/container.xml").inputStream())
            val packagePath = container.getElementsByTagNameNS("*", "rootfile").item(0)
                ?.let { (it as Element).getAttribute("full-path") } ?: error("This EPUB has no package document.")
            val packageFile = safeFile(dir, packagePath)
            val pkg = xml(packageFile.inputStream())
            val itemNodes = pkg.getElementsByTagNameNS("*", "item")
            val items = (0 until itemNodes.length).map { itemNodes.item(it) as Element }.associateBy { it.getAttribute("id") }
            val refs = pkg.getElementsByTagNameNS("*", "itemref")
            val chapters = (0 until refs.length).mapNotNull { i ->
                val ref = refs.item(i) as Element
                if (ref.getAttribute("linear") == "no") return@mapNotNull null
                val item = items[ref.getAttribute("idref")] ?: return@mapNotNull null
                if (!item.getAttribute("media-type").contains("html")) return@mapNotNull null
                val file = safeFile(dir, packageFile.parentFile!!.relativeTo(dir).path + "/" +
                    Uri.decode(item.getAttribute("href").substringBefore('#')))
                val text = runCatching {
                    val d = xml(file.inputStream())
                    listOf("h1", "h2", "title").firstNotNullOfOrNull { tag ->
                        d.getElementsByTagNameNS("*", tag).item(0)?.textContent?.trim()?.takeIf { it.isNotBlank() }
                    }
                }.getOrNull()
                Chapter(file.relativeTo(dir).invariantSeparatorsPath, text ?: "Section ${i + 1}")
            }
            require(chapters.isNotEmpty()) { "This EPUB has no readable chapters. Fixed-layout or protected EPUBs may need another edition." }
            val metadata = pkg.getElementsByTagNameNS("*", "meta")
            val coverId = (0 until metadata.length).map { metadata.item(it) as Element }
                .find { it.getAttribute("name") == "cover" }?.getAttribute("content")
            val coverItem = items.values.find { it.getAttribute("properties").split(' ').contains("cover-image") }
                ?: items[coverId]
            val cover = coverItem?.let { item -> runCatching { safeFile(dir,
                packageFile.parentFile!!.relativeTo(dir).path + "/" + Uri.decode(item.getAttribute("href"))) }.getOrNull() }
            fun values(tag: String): List<String> {
                val nodes = pkg.getElementsByTagNameNS("*", tag)
                return (0 until nodes.length).map { nodes.item(it).textContent.trim() }.filter { it.isNotEmpty() }.distinct()
            }
            val authors = values("creator").map { it.take(300) }.take(50)
            val title = values("title").firstOrNull().orEmpty().take(1000)
            val metas = (0 until metadata.length).map { metadata.item(it) as Element }
            val calibre = metas.firstOrNull { it.getAttribute("name") == "calibre:series" }?.getAttribute("content")?.trim().orEmpty()
            val collection = metas.firstOrNull { item -> item.getAttribute("property") == "belongs-to-collection" &&
                metas.any { it.getAttribute("refines") == "#${item.getAttribute("id")}" &&
                    it.getAttribute("property") == "collection-type" && it.textContent.trim() == "series" } }
            val series = calibre.ifBlank { collection?.textContent?.trim().orEmpty() }.take(300)
            val number = (if (calibre.isNotBlank()) metas.firstOrNull { it.getAttribute("name") == "calibre:series_index" }?.getAttribute("content")
                else collection?.let { item -> metas.firstOrNull { it.getAttribute("refines") == "#${item.getAttribute("id")}" &&
                    it.getAttribute("property") == "group-position" }?.textContent })?.trim()?.toDoubleOrNull()
                ?.takeIf { it.isFinite() && it >= 0 && it < 1_000_000 }
            val catalog = BookInfo(title, authors, values("subject").map { it.take(300) }.take(50),
                if (series.isBlank()) emptyList() else listOf(SeriesPart(series)), if (series.isBlank()) null else number)
            return Epub(dir, chapters, title, authors.joinToString(", "), cover, catalog)
        }

        fun safeFile(root: File, path: String): File {
            val file = File(root, path).canonicalFile
            require(file.toPath().startsWith(root.canonicalFile.toPath())) { "This EPUB contains an invalid file path." }
            return file
        }

        fun extract(source: File, destination: File) {
            var total = 0L
            ZipFile(source).use { zip ->
                val entries = zip.entries()
                var count = 0
                while (entries.hasMoreElements()) {
                    require(++count <= 20000) { "This EPUB has too many files." }
                    val entry = entries.nextElement()
                    val target = safeFile(destination, entry.name)
                    if (entry.isDirectory) { target.mkdirs(); continue }
                    target.parentFile!!.mkdirs()
                    zip.getInputStream(entry).use { input -> target.outputStream().use { output ->
                        val buffer = ByteArray(32768)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= 700L * 1024 * 1024) { "This EPUB is too large to unpack (700 MB)." }
                            output.write(buffer, 0, n)
                        }
                    } }
                }
            }
        }

        private fun xml(input: InputStream) = input.use {
            DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                // Android and desktop XML implementations expose different optional features.
                // The empty entity resolver below is enforced on both implementations.
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }.newDocumentBuilder().apply {
                setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) }
            }.parse(it)
        }
    }
}

package dev.kalle.leaf

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class Book(val id: String, val uri: String, val root: String, val filename: String,
    val title: String, val author: String = "", val format: String = "epub", val cover: String = "",
    val modified: Long = 0, val size: Long = 0, val sourceFolder: String = "",
    val catalog: BookInfo = BookInfo(), val metadataVersion: Int = 0,
    val phoneDiscovered: Boolean = false, val devicePath: String = "")

data class Place(val chapter: Int = 0, val offset: Int = 0, val page: Int = 0,
    val pages: Int = 1, val chapters: Int = 1, val started: Boolean = false) {
    val fraction: Float get() = ((chapter + (page + 1f) / pages.coerceAtLeast(1)) / chapters.coerceAtLeast(1)).coerceIn(0f, 1f)
}

data class ReadingStyle(val dark: Boolean = true, val ink: Float = .87f,
    val brightness: Float = .4f, val textSp: Float = 21f, val publisherFont: Boolean = false,
    val pdfZoom: Float = 1f) {
    fun normalized() = copy(ink = ink.coerceIn(.3f, 1f), brightness = brightness.coerceIn(.01f, 1f),
        textSp = textSp.coerceIn(12f, 48f), pdfZoom = pdfZoom.coerceIn(1f, 4f))
}

fun stableId(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

class Library(val context: Context) {
    private val prefs = context.getSharedPreferences("leaf-state", Context.MODE_PRIVATE)
    private val disk = AtomicFile(File(context.filesDir, "library.json"))
    private val organizationFile = AtomicFile(File(context.filesDir, "organization.json"))
    private val lock = Mutex()
    var loadError: String? = null
    var books: List<Book> = readBooks()
        private set
    private var organization: Map<String, BookInfo> = emptyMap()
    private var undoOrganization: Map<String, BookInfo>? = null
    init {
        if (!prefs.getBoolean("browse-scroll-migrated", false)) {
            val key = "ALL:[]:" + prefs.getString("query", "").orEmpty()
            prefs.edit().putInt("index:$key", prefs.getInt("scroll-index", 0))
                .putInt("offset:$key", prefs.getInt("scroll-offset", 0))
                .putBoolean("browse-scroll-migrated", true).apply()
        }
        if (organizationFile.baseFile.exists()) runCatching {
            val json = organizationFile.openRead().bufferedReader().use { JSONObject(it.readText()) }
            organization = readOrganization(json.getJSONObject("current"))
            undoOrganization = json.optJSONObject("undo")?.let(::readOrganization)
        }.onFailure { loadError = "Saved book organization could not be read. The collection file has been kept for recovery." }
    }
    val canUndoOrganization: Boolean get() = undoOrganization != null
    fun info(book: Book): BookInfo = organization[book.id] ?: book.catalog.copy(
        title = book.catalog.title.ifBlank { book.title },
        authors = book.catalog.authors.ifEmpty { listOf(book.author).filter { it.isNotBlank() } })
    fun readingBook(book: Book): Book = info(book).let { book.copy(title = it.title, author = it.authors.joinToString(", ")) }
    var browseMode: BrowseMode
        get() = runCatching { BrowseMode.valueOf(prefs.getString("browse-mode", "ALL")!!) }.getOrDefault(BrowseMode.ALL)
        set(value) { prefs.edit().putString("browse-mode", value.name).apply() }
    var browsePath: List<String>
        get() = readStrings(prefs.getString("browse-path", "[]"))
        set(value) { prefs.edit().putString("browse-path", JSONArray(value).toString()).apply() }
    fun browseScroll(key: String): Pair<Int, Int> = prefs.getInt("index:$key", 0) to prefs.getInt("offset:$key", 0)
    fun saveBrowseScroll(key: String, index: Int, offset: Int) { prefs.edit().putInt("index:$key", index).putInt("offset:$key", offset).apply() }
    var importDraft: String
        get() = prefs.getString("import-draft", "").orEmpty()
        set(value) { prefs.edit().putString("import-draft", value).apply() }
    val phoneSearchEnabled: Boolean get() = prefs.getBoolean("phone-search", false)

    suspend fun scanPhone(progress: (Int, Int?) -> Unit = { _, _ -> }): PhoneInventory = withContext(Dispatchers.IO) {
        lock.withLock {
            check(PhoneDiscovery.hasAccess(context)) { "Phone search needs All files access." }
            val volumes = PhoneDiscovery.volumes(context)
            require(volumes.isNotEmpty()) { "No shared storage is currently available." }
            var lastTick = 0L
            val scanContext = kotlinx.coroutines.currentCoroutineContext()
            val inventory = PhoneDiscovery.inventory(volumes) { count ->
                scanContext.ensureActive()
                val now = System.currentTimeMillis()
                if (now - lastTick > 300) { lastTick = now; progress(count, null) }
            }
            check(PhoneDiscovery.hasAccess(context)) { "Phone search needs All files access." }
            val oldById = books.associateBy { it.id }
            val found = inventory.files.sortedBy { it.second.name.lowercase() }.mapIndexed { index, (volume, file) ->
                scanContext.ensureActive()
                val id = PhoneDiscovery.id(volume, file)
                val previous = oldById[id]
                val book = if (previous != null && previous.modified == file.lastModified() && previous.size == file.length()) previous
                else Book(id, Uri.fromFile(file).toString(), "phone:${volume.id}", file.name, file.nameWithoutExtension,
                    modified = file.lastModified(), size = file.length())
                val discovered = enrich(book.copy(uri = Uri.fromFile(file).toString(), root = "phone:${volume.id}",
                    sourceFolder = file.parentFile!!.relativeTo(volume.directory).invariantSeparatorsPath,
                    phoneDiscovered = true, devicePath = file.path))
                progress(inventory.files.size, index + 1)
                discovered
            }
            check(PhoneDiscovery.hasAccess(context)) { "Phone search needs All files access." }
            val stillMounted = PhoneDiscovery.volumes(context).map { it.directory.path }.toSet()
            val reconciled = inventory.copy(volumes = inventory.volumes.filter { it.directory.path in stillMounted })
            val byId = found.associateBy { it.id }
            scanContext.ensureActive()
            val merged = books.mapNotNull { old -> byId[old.id] ?: old.takeUnless {
                it.phoneDiscovered && PhoneDiscovery.canReconcile(it.devicePath, reconciled)
            } } + found.filter { it.id !in oldById }
            persist(merged); books = merged
            prefs.edit().putBoolean("phone-search", true).commit()
            inventory
        }
    }

    private fun enrich(book: Book): Book = if (book.format != "epub" || book.metadataVersion >= 1) book else runCatching {
        val epub = Epub.open(context, book)
        book.copy(title = epub.title.ifBlank { book.title }, author = epub.author,
            cover = epub.cover?.absolutePath.orEmpty(), catalog = epub.catalog, metadataVersion = 1)
    }.getOrDefault(book)

    fun exportCollection(): String = CollectionJson.export(books, ::info)
    fun previewCollection(raw: String): CollectionImport = CollectionJson.parse(raw, books, ::info)
    suspend fun importCollection(raw: String): Int = withContext(Dispatchers.IO) { lock.withLock {
        val parsed = previewCollection(raw)
        if (parsed.changed > 0) writeOrganization(organization + parsed.values, organization)
        parsed.changed
    } }
    suspend fun undoCollectionImport() = withContext(Dispatchers.IO) { lock.withLock {
        val previous = undoOrganization ?: return@withLock
        writeOrganization(previous, null)
    } }
    private fun readOrganization(json: JSONObject): Map<String, BookInfo> = json.keys().asSequence()
        .associateWith { id -> CollectionJson.readInfo(json.getJSONObject(id)) }
    private fun writeOrganization(next: Map<String, BookInfo>, undo: Map<String, BookInfo>?) {
        fun encode(map: Map<String, BookInfo>) = JSONObject().apply { map.forEach { (id, value) -> put(id, CollectionJson.infoJson(value)) } }
        val json = JSONObject().put("current", encode(next)).put("undo", undo?.let(::encode) ?: JSONObject.NULL)
        val output = organizationFile.startWrite()
        try { output.write(json.toString().toByteArray()); organizationFile.finishWrite(output) }
        catch (e: Exception) { organizationFile.failWrite(output); throw e }
        organization = next; undoOrganization = undo
    }
    var roots: List<String> = readStrings(prefs.getString("roots", "[]"))
        private set
    var lastBook: String?
        get() = prefs.getString("last-book", null)
        set(value) { prefs.edit().putString("last-book", value).commit() }
    var query: String
        get() = prefs.getString("query", "").orEmpty()
        set(value) { prefs.edit().putString("query", value).apply() }
    var scrollIndex: Int
        get() = prefs.getInt("scroll-index", 0)
        set(value) { prefs.edit().putInt("scroll-index", value).apply() }
    var scrollOffset: Int
        get() = prefs.getInt("scroll-offset", 0)
        set(value) { prefs.edit().putInt("scroll-offset", value).apply() }

    fun place(id: String): Place = runCatching {
        val j = JSONObject(prefs.getString("place:$id", "{}")!!)
        Place(j.optInt("chapter"), j.optInt("offset"), j.optInt("page"), j.optInt("pages", 1),
            j.optInt("chapters", 1), j.optBoolean("started"))
    }.getOrDefault(Place())

    fun savePlace(id: String, p: Place) {
        prefs.edit().putString("place:$id", JSONObject().put("chapter", p.chapter).put("offset", p.offset)
            .put("page", p.page).put("pages", p.pages).put("chapters", p.chapters).put("started", p.started).toString()).commit()
    }

    fun style(id: String? = null): ReadingStyle = runCatching {
        val j = JSONObject(prefs.getString(id?.let { "style:$it" } ?: "style", null)
            ?: prefs.getString("style", "{}")!!)
        ReadingStyle(j.optBoolean("dark", true), j.optDouble("ink", .87).toFloat(),
            j.optDouble("brightness", .4).toFloat(), j.optDouble("textSp", 21.0).toFloat(),
            j.optBoolean("publisherFont"), j.optDouble("pdfZoom", 1.0).toFloat()).normalized()
    }.getOrDefault(ReadingStyle())

    fun saveStyle(id: String?, style: ReadingStyle) {
        val s = style.normalized()
        val raw = JSONObject().put("dark", s.dark).put("ink", s.ink).put("brightness", s.brightness)
            .put("textSp", s.textSp).put("publisherFont", s.publisherFont).put("pdfZoom", s.pdfZoom).toString()
        // New books inherit the last-used preferences. Existing books retain their own settings.
        val editor = prefs.edit()
        books.filter { it.id != id && !prefs.contains("style:${it.id}") }
            .forEach { editor.putString("style:${it.id}", prefs.getString("style", "{}")) }
        editor.putString("style", raw)
        if (id != null) editor.putString("style:$id", raw)
        editor.commit()
    }

    suspend fun scan(root: Uri): List<Book> = withContext(Dispatchers.IO) {
        lock.withLock {
            val found = mutableListOf<Book>()
            val visited = hashSetOf<String>()
            fun walk(documentId: String, depth: Int, folders: List<String>) {
                require(depth < 100) { "This folder has too many nested folders." }
                if (!visited.add(documentId)) return
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(root, documentId)
                val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE)
                val cursor = context.contentResolver.query(children, columns, null, null, null)
                    ?: error("The folder could not be read. Select it again to restore access.")
                cursor.use { c ->
                    while (c.moveToNext()) {
                        val doc = c.getString(0)
                        val name = c.getString(1).orEmpty()
                        val mime = c.getString(2)
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) walk(doc, depth + 1, folders + name)
                        else {
                            val format = when {
                                name.endsWith(".epub", true) || mime == "application/epub+zip" -> "epub"
                                name.endsWith(".pdf", true) || mime == "application/pdf" -> "pdf"
                                else -> continue
                            }
                            val uri = DocumentsContract.buildDocumentUriUsingTree(root, doc).toString()
                            val id = stableId("${root.authority}:$doc")
                            val previous = books.find { it.id == id }
                            found += if (previous != null && previous.modified == c.getLong(3) && previous.size == c.getLong(4))
                                previous.copy(uri = uri, root = root.toString(), sourceFolder = folders.joinToString("/"))
                            else Book(id, uri, root.toString(), name, name.substringBeforeLast('.'), format = format,
                                modified = c.getLong(3), size = c.getLong(4), sourceFolder = folders.joinToString("/"),
                                phoneDiscovered = previous?.phoneDiscovered ?: false, devicePath = previous?.devicePath.orEmpty())
                        }
                    }
                }
            }
            walk(DocumentsContract.getTreeDocumentId(root), 0, emptyList())
            // Only a successful complete scan replaces this root's contents.
            val enriched = found.sortedBy { it.filename.lowercase() }.map(::enrich)
            val byId = enriched.associateBy { it.id }
            val merged = books.mapNotNull { old -> byId[old.id] ?: old.takeIf { it.root != root.toString() } } +
                enriched.filter { new -> books.none { it.id == new.id } }
            persist(merged)
            roots = (roots + root.toString()).distinct()
            prefs.edit().putString("roots", JSONArray(roots).toString()).commit()
            books = merged
            books
        }
    }

    private fun persist(value: List<Book>) {
        val json = JSONArray()
        value.forEach { b -> json.put(JSONObject().put("id", b.id).put("uri", b.uri).put("root", b.root)
            .put("filename", b.filename).put("title", b.title).put("author", b.author).put("format", b.format)
            .put("cover", b.cover).put("modified", b.modified).put("size", b.size).put("sourceFolder", b.sourceFolder)
            .put("metadataVersion", b.metadataVersion).put("phoneDiscovered", b.phoneDiscovered).put("devicePath", b.devicePath)
            .put("catalog", CollectionJson.infoJson(b.catalog.copy(
                title = b.catalog.title.ifBlank { b.title }, authors = b.catalog.authors.ifEmpty { listOf(b.author).filter { it.isNotBlank() } })))) }
        val stream = disk.startWrite()
        try { stream.write(json.toString().toByteArray()); disk.finishWrite(stream) }
        catch (e: Exception) { disk.failWrite(stream); throw e }
    }

    private fun readBooks(): List<Book> = runCatching {
        if (!disk.baseFile.exists()) return emptyList()
        val a = disk.openRead().bufferedReader().use { JSONArray(it.readText()) }
        (0 until a.length()).map { i -> a.getJSONObject(i).let { j ->
            Book(j.getString("id"), j.getString("uri"), j.getString("root"), j.getString("filename"),
                j.getString("title"), j.optString("author"), j.optString("format", "epub"), j.optString("cover"),
                j.optLong("modified"), j.optLong("size"), j.optString("sourceFolder"),
                j.optJSONObject("catalog")?.let { CollectionJson.readInfo(it) } ?: BookInfo(), j.optInt("metadataVersion"),
                j.optBoolean("phoneDiscovered"), j.optString("devicePath"))
        } }
    }.getOrElse { loadError = "The saved library could not be read. Select your book folder to rebuild it."; emptyList() }

    private fun readStrings(raw: String?): List<String> = runCatching {
        val a = JSONArray(raw); (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())
}

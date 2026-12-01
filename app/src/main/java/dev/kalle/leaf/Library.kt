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
    val phoneDiscovered: Boolean = false, val devicePath: String = "",
    val relocated: Boolean = false, val aliases: List<String> = emptyList())

data class Place(val chapter: Int = 0, val offset: Int = 0, val page: Int = 0,
    val pages: Int = 1, val chapters: Int = 1, val started: Boolean = false,
    val bookPage: Int? = null, val bookPages: Int? = null) {
    val finished: Boolean get() = started && chapter >= chapters.coerceAtLeast(1) - 1 && page >= pages.coerceAtLeast(1) - 1
    val fraction: Float get() = if(bookPages!=null && bookPages>0 && bookPage!=null && bookPage in 1..bookPages) bookPage.toFloat()/bookPages else ((chapter + (page + 1f) / pages.coerceAtLeast(1)) / chapters.coerceAtLeast(1)).coerceIn(0f, 1f)
}

data class ReadingStyle(val dark: Boolean = true, val ink: Float = .87f,
    val brightness: Float = .4f, val textSp: Float = 21f, val publisherFont: Boolean = false,
    val pdfZoom: Float = 1f, val readerFont: String = "default") {
    val fontChoice get() = if(publisherFont) "book" else readerFont
    fun normalized() = copy(ink = ink.coerceIn(.3f, 1f), brightness = brightness.coerceIn(.01f, 1f),
        textSp = textSp.coerceIn(12f, 48f), pdfZoom = pdfZoom.coerceIn(1f, 4f), readerFont = readerFont.takeIf { it in setOf("default","literata","garamond") } ?: "default")
}

fun stableId(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

class Library(val context: Context) {
    private val prefs = context.getSharedPreferences("leaf-state", Context.MODE_PRIVATE)
    private val disk = AtomicFile(File(context.filesDir, "library.json"))
    private val organizationFile = AtomicFile(File(context.filesDir, "organization.json"))
    private val lock = Mutex()
    internal val bookListLink get() = BookListLink.get(context)
    internal var booksToGet: List<ReadingWish>
        get() {
            val saved = JSONArray(prefs.getString("books-to-get", "[]"))
            return (0 until saved.length()).map { index ->
                val row = saved.getJSONObject(index)
                ReadingWish(row.getString("id"), row.getString("text"), row.optBoolean("checked"))
            }
        }
        set(value) {
            val saved = JSONArray()
            value.filter { it.text.isNotBlank() }.forEach { row ->
                saved.put(JSONObject().put("id", row.id).put("text", row.text).put("checked", row.checked))
            }
            prefs.edit().putString("books-to-get", saved.toString()).apply()
        }
    val shelves = ShelfStore(context)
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
        get() = runCatching { BrowseMode.valueOf(prefs.getString("browse-mode", "ALL")!!) }.getOrDefault(BrowseMode.ALL).let { if (it == BrowseMode.GENRES) BrowseMode.ALL else it }
        set(value) { prefs.edit().putString("browse-mode", value.name).apply() }
    var browsePath: List<String>
        get() = if (prefs.getString("browse-mode", "ALL") == "GENRES") emptyList() else readStrings(prefs.getString("browse-path", "[]"))
        set(value) { prefs.edit().putString("browse-path", JSONArray(value).toString()).apply() }
    fun browseScroll(key: String): Pair<Int, Int> = prefs.getInt("index:$key", 0) to prefs.getInt("offset:$key", 0)
    fun saveBrowseScroll(key: String, index: Int, offset: Int) { prefs.edit().putInt("index:$key", index).putInt("offset:$key", offset).apply() }
    var activeShelf: String?
        get() = prefs.getString("active-shelf", null)
        set(value) { prefs.edit().putString("active-shelf", value).apply() }
    var browseSection: String
        get() = prefs.getString("browse-section", "books").orEmpty()
        set(value) { prefs.edit().putString("browse-section", value).apply() }
    var shelfDraft: String
        get() = prefs.getString("shelf-draft", "").orEmpty()
        set(value) { prefs.edit().putString("shelf-draft", value).apply() }
    var importDraft: String
        get() = prefs.getString("import-draft", "").orEmpty()
        set(value) { prefs.edit().putString("import-draft", value).apply() }
    val phoneSearchEnabled: Boolean get() = prefs.getBoolean("phone-search", false)
    /** Shelf of spines (true) or a plain list (false) for books in the collection. */
    var shelfView: Boolean
        get() = prefs.getBoolean("shelf-view", true)
        set(value) { prefs.edit().putBoolean("shelf-view", value).apply() }
    /** App-wide page-turn style, release speed and haptics. */
    var feel: ReadingFeel
        get() = ReadingFeel(
            turn = runCatching { TurnStyle.valueOf(prefs.getString("turn-style", null) ?: TurnStyle.CURL.name) }.getOrDefault(TurnStyle.CURL),
            speed = prefs.getFloat("turn-speed", .5f).coerceIn(0f, 1f),
            haptics = prefs.getBoolean("haptics", true), fullscreen = prefs.getBoolean("reading-fullscreen", true))
        set(value) { prefs.edit().putString("turn-style", value.turn.name).putFloat("turn-speed", value.speed.coerceIn(0f, 1f))
            .putBoolean("haptics", value.haptics).putBoolean("reading-fullscreen", value.fullscreen).apply() }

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
                val id = canonicalId(PhoneDiscovery.id(volume, file))
                val previous = oldById[id]
                val book = if (previous != null && previous.modified == file.lastModified() && previous.size == file.length()) previous
                else Book(id, Uri.fromFile(file).toString(), "phone:${volume.id}", file.name, file.nameWithoutExtension,
                    modified = file.lastModified(), size = file.length())
                val discovered = if (previous?.relocated == true) previous else enrich(book.copy(uri = Uri.fromFile(file).toString(), root = "phone:${volume.id}",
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
            persist(merged.distinctBy { it.id }); books = merged.distinctBy { it.id }
            prefs.edit().putBoolean("phone-search", true).commit()
            inventory
        }
    }

    private fun canonicalId(raw: String): String = books.firstOrNull { it.id == raw || raw in it.aliases }?.id ?: raw

    /** Each verified destination is committed before its original is removed. */
    suspend fun moveToFolder(tree: Uri, bookIds: Set<String>? = null, progress: (Int, Int) -> Unit = { _, _ -> }): MoveResult = withContext(Dispatchers.IO) {
        lock.withLock {
            val source = books.filter { it.id !in shelves.layout.removed && (bookIds == null || it.id in bookIds) }
            var moved = 0; var leftovers = 0
            for ((index, book) in source.withIndex()) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                try {
                    val path = destinationFolders(book, info(book), shelves.layout)
                    val parent = ensureBookDirectories(context, tree, path)
                    // Already in this exact destination: preserve it and avoid copying it into itself.
                    val currentParent = runCatching { DocumentsContract.getDocumentId(Uri.parse(book.uri)).substringBeforeLast('/') }.getOrNull()
                    if (book.relocated && book.root == tree.toString() && currentParent == DocumentsContract.getDocumentId(parent)) {
                        progress(index + 1, source.size); continue
                    }
                    val destination = verifiedBookCopy(context, book, parent, destinationFilename(book, info(book)))
                    val targetId = stableId("${tree.authority}:${DocumentsContract.getDocumentId(destination)}")
                    val filename = context.contentResolver.query(destination,
                        arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)) else null }
                        ?: destinationFilename(book, info(book))
                    val next = book.copy(uri = destination.toString(), root = tree.toString(), filename = filename,
                        sourceFolder = path.joinToString("/"), phoneDiscovered = false, devicePath = "", relocated = true,
                        aliases = (book.aliases + targetId).distinct())
                    val updated = books.map { if (it.id == book.id) next else it }
                    // Atomic library record includes destination identity aliases for later rescans.
                    persist(updated); books = updated
                    roots = (roots + tree.toString()).distinct()
                    prefs.edit().putString("roots", JSONArray(roots).toString()).commit()
                    val deleted = runCatching {
                        val uri = Uri.parse(book.uri)
                        if (uri.scheme == "file") File(uri.path!!).delete()
                        else DocumentsContract.deleteDocument(context.contentResolver, uri)
                    }.getOrDefault(false)
                    if (!deleted) leftovers++
                    moved++; progress(index + 1, source.size)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { error("${book.filename}: ${e.message} $moved books now read from the new folder; $leftovers originals could not be removed. Retry to continue.") }
            }
            MoveResult(moved, leftovers)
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
    var roots: List<String> = (readStrings(prefs.getString("roots", "[]")) + books.filter { it.relocated }.map { it.root }).distinct()
        private set
    var lastBook: String?
        get() = prefs.getString("last-book", null)
        set(value) { prefs.edit().putString("last-book", value).commit() }
    /** The book named above the shelves: the last one slid to on any shelf, or opened. Kept across restarts. */
    var currentBook: String?
        get() = prefs.getString("current-book", null) ?: prefs.getString("last-book", null)
        set(value) { prefs.edit().putString("current-book", value).apply() }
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
            j.optInt("chapters", 1), j.optBoolean("started"),
            if(j.opt("bookPage") is Number) j.getInt("bookPage") else null,
            if(j.opt("bookPages") is Number) j.getInt("bookPages") else null)
    }.getOrDefault(Place())

    fun isRead(id: String): Boolean = if (prefs.contains("read:$id")) prefs.getBoolean("read:$id", false) else place(id).finished
    fun setRead(id: String, value: Boolean) { prefs.edit().putBoolean("read:$id", value).commit() }
    /** Back to the first page and unread. The book's own reading style is kept. */
    fun resetProgress(id: String) { prefs.edit().remove("place:$id").remove("read:$id").commit() }
    fun savePlace(id: String, p: Place) {
        val editor = prefs.edit()
        if (p.finished && !place(id).finished) editor.putBoolean("read:$id", true)
        editor.putString("place:$id", JSONObject().put("chapter", p.chapter).put("offset", p.offset)
            .put("page", p.page).put("pages", p.pages).put("chapters", p.chapters).put("started", p.started)
            .put("bookPage",p.bookPage ?: JSONObject.NULL).put("bookPages",p.bookPages ?: JSONObject.NULL).toString()).commit()
    }

    fun style(id: String? = null): ReadingStyle = runCatching {
        val j = JSONObject(prefs.getString(id?.let { "style:$it" } ?: "style", null)
            ?: prefs.getString("style", "{}")!!)
        ReadingStyle(j.optBoolean("dark", true), j.optDouble("ink", .87).toFloat(),
            j.optDouble("brightness", .4).toFloat(), j.optDouble("textSp", 21.0).toFloat(),
            j.optBoolean("publisherFont"), j.optDouble("pdfZoom", 1.0).toFloat(), j.optString("readerFont","default")).normalized()
    }.getOrDefault(ReadingStyle())

    fun saveStyle(id: String?, style: ReadingStyle) {
        val s = style.normalized()
        val raw = JSONObject().put("dark", s.dark).put("ink", s.ink).put("brightness", s.brightness)
            .put("textSp", s.textSp).put("publisherFont", s.publisherFont).put("pdfZoom", s.pdfZoom).put("readerFont",s.readerFont).toString()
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
                            val id = canonicalId(stableId("${root.authority}:$doc"))
                            val previous = books.find { it.id == id }
                            found += if (previous?.relocated == true) previous
                            else if (previous != null && previous.modified == c.getLong(3) && previous.size == c.getLong(4))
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
            val enriched = found.distinctBy { it.id }.sortedBy { it.filename.lowercase() }.map(::enrich)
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
            .put("relocated", b.relocated).put("aliases", JSONArray(b.aliases))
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
                j.optBoolean("phoneDiscovered"), j.optString("devicePath"), j.optBoolean("relocated"),
                j.optJSONArray("aliases")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty())
        } }
    }.getOrElse { loadError = "The saved library could not be read. Select your book folder to rebuild it."; emptyList() }

    private fun readStrings(raw: String?): List<String> = runCatching {
        val a = JSONArray(raw); (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())
}

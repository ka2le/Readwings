package dev.kalle.leaf

import android.content.Context
import kotlinx.coroutines.runBlocking

fun checkShelves(context: Context, check: (String, Boolean) -> Unit) {
    val library = Library(context)
    val store = library.shelves
    val original = store.layout
    val books = library.books
    val first = books.first { it.format == "epub" && it.metadataVersion > 0 }
    val second = books.first { it.id != first.id }
    val place = Place(chapter = 1, offset = 350, started = true)
    library.savePlace(first.id, place)
    try {
        val last = Place(page = 2, pages = 3, chapters = 1, started = true)
        library.savePlace(first.id, last.copy(page = 0)); library.setRead(first.id, false)
        library.savePlace(first.id, last)
        check("Reaching the final page automatically marks a book as read", library.isRead(first.id))
        library.setRead(first.id, false); library.savePlace(first.id, last)
        check("Mark unread survives reopening and repeated final-page layout", !Library(context).isRead(first.id) && library.place(first.id) == last)
        library.setRead(first.id, true)
        check("Manual read tracking preserves reading position", Library(context).isRead(first.id) && library.place(first.id) == last)
        library.savePlace(first.id, place)
        val folder = BookShelfRecord("checks-dune", "Dune", members = listOf(first.id))
        val genre = BookShelfRecord("checks-scifi", "Science fiction", false, listOf(first.id, second.id))
        store.update(LibraryLayout(shelves = listOf(folder, genre), pinned = setOf(first.id), favourites = setOf(second.id)))
        val reloaded = Library(context)
        check("Shelves, favourites and pins survive reopening", reloaded.shelves.layout == store.layout)
        store.update(store.layout.copy(shelves = listOf(folder.copy(hidden = true), genre)))
        val hidden = store.layout.hiddenIds(books, library::info)
        check("Hiding a folder removes books from overlapping tag shelves", first.id in hidden && second.id !in hidden &&
            store.layout.members(genre, books.filter { it.id !in hidden }, library::info).map { it.id } == listOf(second.id))
        store.undo()
        check("Shelf hiding has persistent recovery", Library(context).shelves.layout.shelves.none { it.hidden })
        store.update(store.layout.copy(removed = setOf(first.id)))
        runBlocking { library.scan(android.net.Uri.parse("content://dev.kalle.leaf.fixtures/tree/root")) }
        check("Rescanning preserves removed-book suppression and reading positions", first.id in Library(context).shelves.layout.removed && library.place(first.id) == place)
        store.update(store.layout.copy(merged = listOf(listOf(first.id, second.id))))
        check("Merged entries preserve separate file identities and reading state", Library(context).shelves.layout.merged.single().size == 2 && library.place(first.id) == place && library.books.size == books.size)
        val moved = store.layout.copy(shelves = listOf(folder, genre, BookShelfRecord("checks-move", "Other folder"))).assign(setOf(first.id), "checks-move")
        store.update(moved)
        check("Folder transfer retains independent tags", Library(context).shelves.layout.shelves.first { it.id == genre.id }.members.contains(first.id) &&
            Library(context).shelves.layout.shelves.first { it.id == folder.id }.members.isEmpty())
    } finally { store.update(original) }
}

fun checkConsolidationAndBrightness(context: Context, check: (String, Boolean) -> Unit) {
    val library = Library(context)
    val source = library.books.first { it.filename == "The Quiet Hours.epub" }
    val tree = android.net.Uri.parse("content://dev.kalle.leaf.fixtures/tree/copies-root")
    val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, "copies-root")
    fun files(): List<android.net.Uri> = context.contentResolver.query(children,
        arrayOf(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)!!.use { c ->
        buildList { while (c.moveToNext()) add(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))) }
    }
    fun clean(parent: String) {
        val uri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        val entries = context.contentResolver.query(uri, null, null, null, null)!!.use { c ->
            buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID)) to
                (c.getString(c.getColumnIndexOrThrow(android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE)) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR)) }
        }
        entries.forEach { (id, directory) ->
            require(id.startsWith("copy:"))
            if (directory) clean(id)
            android.provider.DocumentsContract.deleteDocument(context.contentResolver, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id))
        }
    }
    clean("copies-root")
    try {
        val count = runBlocking { copyBooksToFolder(context, listOf(source), tree) {} }
        val copied = files().single()
        val original = context.contentResolver.openInputStream(android.net.Uri.parse(source.uri))!!.use { it.readBytes() }
        check("One-folder gathering creates a verified real file and preserves its source", count == 1 &&
            context.contentResolver.openInputStream(copied)!!.use { it.readBytes() }.contentEquals(original))
        try {
            context.contentResolver.call(tree, "fixtureFault", "pipe", null)
            runBlocking { copyBooksToFolder(context, listOf(source.copy(size = 0)), tree) {} }
        } finally { context.contentResolver.call(tree, "fixtureFault", null, null) }
        check("Unknown-length export preserves existing files and all source bytes", files().size == 2 &&
            files().all { context.contentResolver.openInputStream(it)!!.use { input -> input.readBytes().contentEquals(original) } })
        val failed = runCatching { runBlocking { copyBooksToFolder(context, listOf(source.copy(uri = "content://dev.kalle.leaf.fixtures/document/missing.epub")), tree) {} } }.isFailure
        check("A failed source read cleans up its partial copy", failed && files().size == 2)
    } finally { clean("copies-root") }
    val resolver = context.contentResolver
    val before = android.provider.Settings.System.getInt(resolver, android.provider.Settings.System.SCREEN_BRIGHTNESS)
    val beforeMode = android.provider.Settings.System.getInt(resolver, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE)
    try {
        check("Phone brightness can be changed with Android permission", PhoneBrightness.apply(context, .17f))
        check("Phone setting retains selected brightness outside the reader", android.provider.Settings.System.getInt(resolver,
            android.provider.Settings.System.SCREEN_BRIGHTNESS) == (.17f * 255).toInt() &&
            android.provider.Settings.System.getInt(resolver, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE) == 0)
    } finally {
        android.provider.Settings.System.putInt(resolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, before)
        android.provider.Settings.System.putInt(resolver, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE, beforeMode)
    }
}

fun checkStructuredMoves(context: Context, check: (String, Boolean) -> Unit) {
    val libraryFile = java.io.File(context.filesDir, "library.json")
    val organizationFile = java.io.File(context.filesDir, "organization.json")
    val shelvesFile = java.io.File(context.filesDir, "shelves.json")
    val beforeLibrary = libraryFile.readBytes()
    val beforeOrganization = organizationFile.takeIf { it.exists() }?.readBytes()
    val beforeShelves = shelvesFile.takeIf { it.exists() }?.readBytes()
    val preferences = context.getSharedPreferences("leaf-state", Context.MODE_PRIVATE)
    val beforeRoots = preferences.getString("roots", "[]")
    val tree = android.net.Uri.parse("content://dev.kalle.leaf.fixtures/tree/copies-root")
    fun children(parent: String): List<Pair<String, Boolean>> = context.contentResolver.query(
        android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent),
        arrayOf(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID, android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)!!.use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0) to (c.getString(c.getColumnIndexOrThrow(android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE)) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR)) }
    }
    fun clean(parent: String) { children(parent).forEach { (id, directory) ->
        if (directory) clean(id)
        android.provider.DocumentsContract.deleteDocument(context.contentResolver, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id))
    } }
    clean("copies-root")
    try {
        val library = Library(context)
        val original = library.books.first { it.filename == "The Quiet Hours.epub" }
        runBlocking { copyBooksToFolder(context, listOf(original), tree) {} }
        runBlocking { library.scan(tree) }
        val source = library.books.first { it.root == tree.toString() }
        val oldUri = source.uri
        val metadata = BookInfo("Dune", listOf("Frank Herbert"), listOf("Fantasy"), listOf(SeriesPart("Dune"), SeriesPart("Subseries", 2.0)), 1.5)
        val json = org.json.JSONObject().put("schema", CollectionJson.SCHEMA).put("version", 1).put("books", org.json.JSONArray().put(
            CollectionJson.infoJson(metadata).put("id", source.id)))
        runBlocking { library.importCollection(json.toString()) }
        val position = Place(chapter = 1, offset = 740, started = true)
        library.savePlace(source.id, position)
        library.shelves.update(library.shelves.layout.copy(pinned = setOf(source.id), favourites = setOf(source.id)))
        fun fault(mode: String?) { context.contentResolver.call(tree, "fixtureFault", mode, null) }
        val saved = libraryFile.readBytes()
        val failed = try {
            fault("short-read")
            runCatching { runBlocking { library.moveToFolder(tree, setOf(source.id)) } }.exceptionOrNull()
        } finally { fault(null) }
        check("Early EOF keeps the source and library unchanged", failed?.message?.contains("file size did not match") == true &&
            libraryFile.readBytes().contentEquals(saved) && library.books.single { it.id == source.id }.uri == oldUri &&
            context.contentResolver.openInputStream(android.net.Uri.parse(oldUri))!!.use { it.readBytes().size.toLong() == source.size })
        val unknown = try {
            fault("pipe")
            runCatching { runBlocking { library.moveToFolder(tree, setOf(source.id)) } }.exceptionOrNull()
        } finally { fault(null) }
        check("Unverifiable move keeps the original and its library record", unknown?.message?.contains("Cannot verify") == true &&
            libraryFile.readBytes().contentEquals(saved) && library.books.single { it.id == source.id }.uri == oldUri &&
            context.contentResolver.openInputStream(android.net.Uri.parse(oldUri))!!.use { it.readBytes().size.toLong() == source.size })
        val result = try {
            fault("descriptor")
            runBlocking { library.moveToFolder(tree, setOf(source.id)) }
        } finally { fault(null) }
        val reopened = Library(context)
        val moved = reopened.books.first { it.id == source.id }
        check("Structured move creates category, author, series and subseries folders", moved.sourceFolder == "Fantasy/Frank Herbert/Dune/Subseries")
        check("Descriptor length verifies a move without provider size metadata", moved.uri != oldUri && result.moved == 1 && result.originalsKept == 0 &&
            runCatching { context.contentResolver.openInputStream(android.net.Uri.parse(oldUri))!!.use { it.read() } }.isFailure &&
            context.contentResolver.openInputStream(android.net.Uri.parse(moved.uri))!!.use { it.readBytes().isNotEmpty() })
        check("Move retains identity, organization, progress, pin and favourite", moved.id == source.id && reopened.info(moved) == metadata &&
            reopened.place(source.id) == position && source.id in reopened.shelves.layout.pinned && source.id in reopened.shelves.layout.favourites)
        val committed = libraryFile.readBytes()
        val oldBooks = reopened.books
        for (mode in listOf("loading", "nested-error")) {
            val error = try {
                fault(mode)
                runCatching { runBlocking { reopened.scan(tree) } }.exceptionOrNull()
            } finally { fault(null) }
            check("Incomplete scan ($mode) keeps aliases, progress and unrelated roots", error is IncompleteListing &&
                libraryFile.readBytes().contentEquals(committed) && reopened.books == oldBooks && reopened.place(source.id) == position)
        }
        runBlocking { reopened.scan(tree) }
        check("Destination rescan retains moved identities without duplicates", reopened.books.size == library.books.size && reopened.books.count { it.id == source.id } == 1 && reopened.place(source.id) == position)
        val retry = runBlocking { reopened.moveToFolder(tree, setOf(source.id)) }
        check("Retrying a completed structured move is idempotent", retry.moved == 0 && reopened.books.first { it.id == source.id }.uri == moved.uri)
        clean("copies-root")
        runBlocking { reopened.scan(tree) }
        check("A genuinely empty folder removes only its own books",
            reopened.books == oldBooks.filterNot { it.root == tree.toString() })
    } finally {
        clean("copies-root")
        libraryFile.writeBytes(beforeLibrary)
        if (beforeOrganization == null) organizationFile.delete() else organizationFile.writeBytes(beforeOrganization)
        if (beforeShelves == null) shelvesFile.delete() else shelvesFile.writeBytes(beforeShelves)
        preferences.edit().putString("roots", beforeRoots).commit()
    }
}

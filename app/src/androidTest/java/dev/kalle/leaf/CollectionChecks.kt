package dev.kalle.leaf

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

fun checkCollection(context: Context, check: (String, Boolean) -> Unit, keepPreview: Boolean = false) {
    require(Library(context).books.all { it.root == "content://dev.kalle.leaf.fixtures/tree/root" }) {
        "Collection checks require the isolated fixture library."
    }
    // Rendered checks can consume the one-level Undo. Reset only fixture organization,
    // so each repeat starts from the EPUB metadata rather than a previous preview import.
    android.util.AtomicFile(java.io.File(context.filesDir, "organization.json")).delete()
    val preferences = context.getSharedPreferences("leaf-state", Context.MODE_PRIVATE)
    val priorQuery = preferences.getString("query", "").orEmpty()
    preferences.edit().putBoolean("browse-scroll-migrated", false).putString("query", "migration check")
        .putInt("scroll-index", 2).putInt("scroll-offset", 17).commit()
    val store = Library(context)
    check("Existing library scroll migrates into organized browsing", store.browseScroll("ALL:[]:migration check") == (2 to 17))
    store.query = priorQuery
    if (store.canUndoOrganization) runBlocking { store.undoCollectionImport() }
    val books = store.books
    val first = books.first { it.title == "The Quiet Hours" }
    val second = books.first { it.filename.startsWith("A Long Title") }
    check("Calibre series and EPUB subjects are discovered automatically", store.info(first).seriesPath.single().name == "Embedded series" &&
        store.info(first).bookNumber == 1.5 && store.info(first).genres == listOf("Speculative fiction"))
    check("EPUB3 collection series and positions are discovered automatically", store.info(second).seriesPath.single().name == "Embedded collection" && store.info(second).bookNumber == 3.0)
    val place = Place(chapter = 1, offset = 800, page = 3, pages = 10, chapters = 3, started = true)
    store.savePlace(first.id, place)
    val original = store.info(first)
    val raw = store.exportCollection()
    check("Collection export excludes document access and reading state", !raw.contains("content://") && !raw.contains("brightness") && !raw.contains("offset"))
    val root = JSONObject(raw)
    val entries = root.getJSONArray("books")
    for (i in 0 until entries.length()) {
        val entry = entries.getJSONObject(i)
        if (entry.getString("id") == first.id) {
            val value = CollectionJson.infoJson(BookInfo("The Quiet Hours", listOf("Alex Rowan", "Morgan Vale"),
                listOf("Fantasy", "Adventure"), listOf(SeriesPart("The Quiet World"), SeriesPart("Second series", 2.0)), 4.0))
            value.keys().forEach { key -> entry.put(key, value.get(key)) }
        }
        if (entry.getString("id") == second.id) {
            val value = CollectionJson.infoJson(BookInfo(second.title, listOf("Alex Rowan"), listOf("Fantasy"),
                listOf(SeriesPart("The Quiet World"), SeriesPart("First series", 1.0)), 2.5))
            value.keys().forEach { key -> entry.put(key, value.get(key)) }
        }
    }
    val organized = root.toString()
    check("Organization preview matches exact stable book ids", store.previewCollection(organized).changed == 2)
    val count = runBlocking { store.importCollection(organized) }
    check("Organization applies atomically", count == 2 && store.info(first).bookNumber == 4.0 && store.info(second).bookNumber == 2.5)
    check("Organization preserves per-book reading position", store.place(first.id) == place)
    val reloaded = Library(context)
    check("Organization and Undo survive reopening", reloaded.info(first).seriesPath.last().number == 2.0 && reloaded.canUndoOrganization)
    check("Exported organization roundtrips without changes", reloaded.previewCollection(reloaded.exportCollection()).changed == 0)
    val partial = JSONObject().put("schema", CollectionJson.SCHEMA).put("version", 1)
        .put("books", org.json.JSONArray().put(JSONObject().put("id", first.id).put("genres", org.json.JSONArray())))
    val cleared = reloaded.previewCollection(partial.toString()).values.getValue(first.id)
    check("Partial imports can clear tags while retaining omitted fields", cleared.genres.isEmpty() &&
        cleared.authors == reloaded.info(first).authors && cleared.seriesPath == reloaded.info(first).seriesPath && cleared.bookNumber == 4.0)
    val bad = JSONObject(organized)
    bad.getJSONArray("books").getJSONObject(0).put("id", "unknown-id")
    val before = reloaded.exportCollection()
    val rejected = runCatching { runBlocking { reloaded.importCollection(bad.toString()) } }.isFailure
    check("Unknown ids reject the whole import without changes", rejected && reloaded.exportCollection() == before)
    val duplicate = JSONObject(organized)
    duplicate.getJSONArray("books").put(duplicate.getJSONArray("books").getJSONObject(0))
    check("Duplicate ids are rejected", runCatching { reloaded.previewCollection(duplicate.toString()) }.isFailure)
    val renamed = JSONObject(organized)
    renamed.getJSONArray("books").getJSONObject(0).put("filename", "different.epub")
    check("Source filenames are protected during metadata import", runCatching { reloaded.previewCollection(renamed.toString()) }.isFailure)
    val wrongType = JSONObject(organized)
    wrongType.getJSONArray("books").getJSONObject(0).put("authors", "One author")
    check("Incorrect metadata types are rejected", runCatching { reloaded.previewCollection(wrongType.toString()) }.isFailure)
    val conflict = JSONObject(organized)
    val firstEntry = (0 until entries.length()).map { conflict.getJSONArray("books").getJSONObject(it) }.first { it.getString("id") == first.id }
    firstEntry.getJSONArray("seriesPath").getJSONObject(0).put("number", 1)
    val secondEntry = (0 until entries.length()).map { conflict.getJSONArray("books").getJSONObject(it) }.first { it.getString("id") == second.id }
    secondEntry.getJSONArray("seriesPath").getJSONObject(0).put("number", 2)
    check("Conflicting series order is rejected", runCatching { reloaded.previewCollection(conflict.toString()) }.isFailure)
    runBlocking { reloaded.undoCollectionImport() }
    check("Undo restores previous metadata and retains progress", reloaded.info(first) == original && reloaded.place(first.id) == place && !reloaded.canUndoOrganization)
    if (keepPreview) {
        runBlocking { reloaded.importCollection(organized) }
        reloaded.browseMode = BrowseMode.SERIES; reloaded.browsePath = emptyList(); reloaded.query = ""
    } else {
        reloaded.browseMode = BrowseMode.ALL; reloaded.browsePath = emptyList(); reloaded.query = ""
    }
}

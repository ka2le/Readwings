package dev.kalle.leaf

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

fun checkCollection(context: Context, check: (String, Boolean) -> Unit, keepPreview: Boolean = false) {
    val store = Library(context)
    if (store.canUndoOrganization) runBlocking { store.undoCollectionImport() }
    val books = store.books
    val first = books.first { it.title == "The Quiet Hours" }
    val second = books.first { it.filename.startsWith("A Long Title") }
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
    val bad = JSONObject(organized)
    bad.getJSONArray("books").getJSONObject(0).put("id", "unknown-id")
    val before = reloaded.exportCollection()
    val rejected = runCatching { runBlocking { reloaded.importCollection(bad.toString()) } }.isFailure
    check("Unknown ids reject the whole import without changes", rejected && reloaded.exportCollection() == before)
    val duplicate = JSONObject(organized)
    duplicate.getJSONArray("books").put(duplicate.getJSONArray("books").getJSONObject(0))
    check("Duplicate ids are rejected", runCatching { reloaded.previewCollection(duplicate.toString()) }.isFailure)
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
    }
}

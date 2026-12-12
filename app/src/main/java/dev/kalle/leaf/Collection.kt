package dev.kalle.leaf

import org.json.JSONArray
import org.json.JSONObject

data class SeriesPart(val name: String, val number: Double? = null)
data class BookInfo(val title: String = "", val authors: List<String> = emptyList(),
    val genres: List<String> = emptyList(), val seriesPath: List<SeriesPart> = emptyList(),
    val bookNumber: Double? = null)

fun seriesNumber(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
fun SeriesPart.label(): String = number?.let { "${seriesNumber(it).decimalDisplay()}. $name" } ?: name
fun BookInfo.seriesLabel(): String = seriesPath.joinToString(" › ") { it.label() } +
    (bookNumber?.let { ui(" · Book @1", seriesNumber(it).decimalDisplay()) } ?: "")

enum class BrowseMode(val label: String) { ALL("All books"), SERIES("Series"), AUTHORS("Authors"), GENRES("Genres") }
data class CollectionGroup(val name: String, val label: String, val count: Int, val order: Double? = null,
    val sample: List<Book> = emptyList())
data class CollectionView(val groups: List<CollectionGroup>, val books: List<Book>)

/** One hierarchy over the same book objects, with independent author/genre memberships. */
fun collectionView(books: List<Book>, info: (Book) -> BookInfo, mode: BrowseMode,
    path: List<String>, query: String): CollectionView {
    val matching = books.filter { b ->
        val i = info(b)
        query.isBlank() || listOf(i.title, b.filename, i.authors.joinToString(" "),
            i.genres.joinToString(" "), i.seriesPath.joinToString(" ") { it.name }).joinToString(" ").contains(query, true)
    }
    val selected = matching.filter { b ->
        val i = info(b)
        when (mode) {
            BrowseMode.SERIES -> i.seriesPath.map { it.name }.take(path.size) == path
            BrowseMode.AUTHORS -> path.isEmpty() || path[0] in i.authors
            BrowseMode.GENRES -> path.isEmpty() || path[0] in i.genres
            BrowseMode.ALL -> true
        }
    }
    val grouped = linkedMapOf<String, MutableList<Book>>()
    val direct = mutableListOf<Book>()
    selected.forEach { b ->
        val i = info(b)
        val names = when (mode) {
            BrowseMode.SERIES -> listOfNotNull(i.seriesPath.getOrNull(path.size)?.name)
            BrowseMode.AUTHORS -> if (path.isEmpty()) i.authors else emptyList()
            BrowseMode.GENRES -> if (path.isEmpty()) i.genres else emptyList()
            BrowseMode.ALL -> emptyList()
        }
        if (names.isEmpty()) direct += b else names.distinct().forEach { grouped.getOrPut(it) { mutableListOf() } += b }
    }
    val groups = grouped.map { (name, members) ->
        val part = if (mode == BrowseMode.SERIES) members.mapNotNull { info(it).seriesPath.getOrNull(path.size) }
            .firstOrNull { it.number != null } else null
        CollectionGroup(name, part?.label() ?: name, members.size, part?.number, members.take(9))
    }.sortedWith(compareBy<CollectionGroup> { it.order ?: Double.MAX_VALUE }.thenBy { it.name.lowercase() })
    val ordered = direct.sortedWith { a, b ->
        val ai = info(a); val bi = info(b)
        var result = 0
        if (mode != BrowseMode.SERIES) {
            for (index in 0 until maxOf(ai.seriesPath.size, bi.seriesPath.size)) {
                val ap = ai.seriesPath.getOrNull(index); val bp = bi.seriesPath.getOrNull(index)
                result = if (ap == null || bp == null) (if (ap == null) 1 else -1)
                    else compareValues(ap.number ?: Double.MAX_VALUE, bp.number ?: Double.MAX_VALUE).takeIf { it != 0 }
                        ?: ap.name.compareTo(bp.name, true)
                if (result != 0) break
            }
        }
        if (result == 0) result = compareValues(ai.bookNumber ?: Double.MAX_VALUE, bi.bookNumber ?: Double.MAX_VALUE)
        if (result == 0) result = ai.title.compareTo(bi.title, true)
        result
    }
    return CollectionView(groups, ordered)
}

data class CollectionImport(val values: Map<String, BookInfo>, val changed: Int)

object CollectionJson {
    const val SCHEMA = "leaf.collection"
    const val INSTRUCTIONS = "Organize this book collection. Return only the same JSON object, preserving schema, version, every book id and filename. Correct titles and authors; add a small set of useful genres. seriesPath is an ordered outer-to-inner hierarchy: each node has name and number (its position within its parent, or null when unknown). bookNumber is this book's position within the innermost series, supporting decimals such as 2.5. Example: seriesPath=[{\"name\":\"Mistborn\",\"number\":null},{\"name\":\"Wax and Wayne\",\"number\":2}], bookNumber=4. Use a consistent primary reading/publication order; do not mix chronological and publication orders. Keep duplicate editions as independent ids with matching organization. Source folders and embedded metadata are clues and can be incorrect. Verify bibliographic facts when possible; leave uncertain genres/series empty and uncertain numbers null rather than guessing. Do not invent missing books or change source files."

    fun infoJson(info: BookInfo): JSONObject = JSONObject().put("title", info.title)
        .put("authors", JSONArray(info.authors)).put("genres", JSONArray(info.genres))
        .put("seriesPath", JSONArray().apply { info.seriesPath.forEach { part ->
            put(JSONObject().put("name", part.name).put("number", part.number ?: JSONObject.NULL))
        } }).put("bookNumber", info.bookNumber ?: JSONObject.NULL)

    fun readInfo(j: JSONObject, previous: BookInfo = BookInfo()): BookInfo {
        fun words(key: String, old: List<String>): List<String> {
            if (!j.has(key)) return old
            val a = j.optJSONArray(key) ?: error("$key must be an array of names.")
            require(a.length() <= 50) { "$key contains too many names." }
            return (0 until a.length()).map { index ->
                require(a.get(index) is String) { "$key must contain only names." }
                a.getString(index).trim().also { require(it.isNotBlank() && it.length <= 300) { "$key contains an empty or too-long name." } }
            }.distinctBy { it.lowercase() }
        }
        fun number(value: JSONObject, key: String, old: Double?): Double? {
            if (!value.has(key)) return old
            if (value.isNull(key)) return null
            val raw = value.get(key)
            require(raw is Number && raw.toDouble().isFinite() && raw.toDouble() >= 0 && raw.toDouble() < 1_000_000) {
                "$key must be a nonnegative number or null."
            }
            return raw.toDouble()
        }
        val title = if (j.has("title")) {
            require(j.get("title") is String) { "title must be text." }
            j.getString("title").trim().also { require(it.isNotBlank() && it.length <= 1000) { "A book title cannot be empty or longer than 1000 characters." } }
        } else previous.title
        val path = if (!j.has("seriesPath")) previous.seriesPath else {
            val a = j.optJSONArray("seriesPath") ?: error("seriesPath must be an array.")
            require(a.length() <= 8) { "A series hierarchy can have at most eight levels." }
            (0 until a.length()).map { index ->
                val p = a.optJSONObject(index) ?: error("Each seriesPath entry needs a name and number.")
                require(p.keys().asSequence().all { it in setOf("name", "number") }) { "Unknown field in seriesPath. Use name and number." }
                val name = p.opt("name")
                require(name is String && name.isNotBlank() && name.length <= 300) { "Each series needs a name." }
                SeriesPart(name.trim(), number(p, "number", null))
            }.also { parts -> require(parts.map { it.name.lowercase() }.distinct().size == parts.size) { "A series cannot contain itself." } }
        }
        val bookNumber = number(j, "bookNumber", previous.bookNumber)
        require(path.isNotEmpty() || bookNumber == null) { "bookNumber needs a seriesPath; use null for a standalone book." }
        return BookInfo(title, words("authors", previous.authors), words("genres", previous.genres), path, bookNumber)
    }

    fun export(books: List<Book>, info: (Book) -> BookInfo): String = JSONObject().put("schema", SCHEMA)
        .put("version", 1).put("instructions", INSTRUCTIONS).put("books", JSONArray().apply {
            books.forEach { b -> put(infoJson(info(b)).put("id", b.id).put("filename", b.filename).put("sourceFolder", b.sourceFolder)) }
        }).toString(2)

    fun parse(raw: String, books: List<Book>, info: (Book) -> BookInfo): CollectionImport {
        require(raw.length <= 4_000_000) { "This collection JSON is too large (maximum 4 MB)." }
        val clean = raw.trim().let { text -> if (text.startsWith("```"))
            text.substringAfter('\n').substringBeforeLast("```").trim() else text }
        val root = try { JSONObject(clean) } catch (_: Exception) { error("This is not valid JSON. Paste the complete JSON object returned by the LLM.") }
        require(root.optString("schema") == SCHEMA && root.optInt("version") == 1) { "Use a Readwing collection export (schema leaf.collection, version 1)." }
        val entries = root.optJSONArray("books") ?: error("The JSON needs a books array.")
        require(entries.length() > 0) { "The books array is empty." }
        val byId = books.associateBy { it.id }
        val imported = linkedMapOf<String, BookInfo>()
        val allowed = setOf("id", "filename", "sourceFolder", "title", "authors", "genres", "seriesPath", "bookNumber")
        for (index in 0 until entries.length()) {
            val entry = entries.optJSONObject(index) ?: error("Book ${index + 1} must be a JSON object.")
            val id = entry.optString("id")
            val b = byId[id] ?: error("Book ${index + 1} has an unknown id. Export this library again; nothing was changed.")
            require(!entry.has("filename") || entry.opt("filename") == b.filename) {
                "${b.title}: preserve the original filename field. Edit title to change its displayed name."
            }
            require(!imported.containsKey(id)) { "${b.title} appears twice with the same id. Keep each id once." }
            require(entry.keys().asSequence().all { it in allowed }) { "${b.title} has an unknown field. Keep the export's field names." }
            imported[id] = try { readInfo(entry, info(b)) } catch (e: Exception) { error("${b.title}: ${e.message}") }
        }
        // A series node has one order within each parent. Reject contradictions instead of silently sorting unpredictably.
        val orders = hashMapOf<List<String>, Double>()
        books.forEach { b ->
            val value = imported[b.id] ?: info(b)
            value.seriesPath.forEachIndexed { depth, part -> part.number?.let { order ->
                val key = value.seriesPath.take(depth + 1).map { it.name.lowercase() }
                require(orders.putIfAbsent(key, order)?.let { it == order } != false) { "Conflicting order numbers for series “${part.name}”. Use the same number for every book in this series." }
            } }
        }
        return CollectionImport(imported, imported.count { (id, value) -> value != info(byId.getValue(id)) })
    }
}

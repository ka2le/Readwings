package dev.kalle.leaf

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract as Docs
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException

internal data class GemmaLibrary(val folder: String? = null, val models: List<GemmaModel> = emptyList(),
    val selected: String? = null) {
    val model get() = models.firstOrNull { it.uri == selected }

    fun select(model: GemmaModel) = copy(
        models = (models.filterNot { it.uri == model.uri } + model).sortedBy { it.name.lowercase() },
        selected = model.uri)

    fun scanned(tree: String, found: List<GemmaModel>, belongsToTree: (String) -> Boolean): GemmaLibrary {
        val retained = models.filterNot { belongsToTree(it.uri) }
        val next = (retained + found).distinctBy { it.uri }.sortedBy { it.name.lowercase() }
        val choice = selected?.takeIf { id -> next.any { it.uri == id } }
            ?: found.singleOrNull()?.uri?.takeIf { selected == null }
        return GemmaLibrary(tree, next, choice)
    }

    fun json() = JSONObject().put("folder", folder).put("selected", selected).put("models", JSONArray().apply {
        models.forEach { model ->
            put(JSONObject().put("uri", model.uri).put("name", model.name)
                .put("cpu", model.cpu).put("gpu", model.gpu).put("supportsMtp", model.supportsMtp)
                .put("useGpu", model.useGpu).put("mtp", model.mtp))
        }
    }).toString()

    companion object {
        fun read(raw: String): GemmaLibrary {
            val obj = JSONObject(raw)
            val rows = obj.getJSONArray("models")
            return GemmaLibrary(obj.optString("folder").ifEmpty { null }, List(rows.length()) { i ->
                val m = rows.getJSONObject(i)
                GemmaModel(m.getString("uri"), m.getString("name"), m.getBoolean("cpu"), m.getBoolean("gpu"),
                    m.getBoolean("supportsMtp"), m.getBoolean("useGpu"), m.getBoolean("mtp"))
            }, obj.optString("selected").ifEmpty { null })
        }
    }
}

/** Only references and per-bundle choices are private. Each app acquires its own SAF grant. */
internal class GemmaStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("leaf-gemma", Context.MODE_PRIVATE)
    private val resolver = app.contentResolver
    val definitions = GemmaDefinitions(app)

    fun restore(): GemmaLibrary {
        val raw = prefs.getString("library", null) ?: return GemmaLibrary()
        return runCatching { GemmaLibrary.read(raw) }.getOrDefault(GemmaLibrary())
    }
    fun save(library: GemmaLibrary) = prefs.edit { putString("library", library.json()) }

    // Android can address the same file via a folder grant or a standalone document grant.
    private fun GemmaLibrary.previous(uri: Uri): GemmaModel? = models.find { file ->
        val other = file.uri.toUri()
        uri == other || (uri.authority == other.authority && Docs.isDocumentUri(app, uri) &&
            Docs.isDocumentUri(app, other) && Docs.getDocumentId(uri) == Docs.getDocumentId(other))
    }

    private suspend fun adopt(library: GemmaLibrary, uri: Uri, name: String): GemmaLibrary {
        val old = library.previous(uri)
        val model = definitions.inspect(uri, name, old)
        return library.copy(models = library.models.filterNot { it == old }).select(model)
    }

    suspend fun open(library: GemmaLibrary, uri: Uri): GemmaLibrary = gemmaStep(GemmaProblem.BUNDLE) {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: throw FileNotFoundException()
        val updated = adopt(library, uri, name)
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        updated
    }

    private data class Entry(val uri: Uri, val name: String, val directory: Boolean)
    private fun children(dir: Uri): List<Entry> = gemmaStep(GemmaProblem.FOLDER) {
        val fields = arrayOf(Docs.Document.COLUMN_DOCUMENT_ID, Docs.Document.COLUMN_DISPLAY_NAME, Docs.Document.COLUMN_MIME_TYPE)
        resolver.query(Docs.buildChildDocumentsUriUsingTree(dir, Docs.getDocumentId(dir)), fields, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) add(Entry(Docs.buildDocumentUriUsingTree(dir, c.getString(0)),
                    c.getString(1), c.getString(2) == Docs.Document.MIME_TYPE_DIR))
            }
        } ?: throw FileNotFoundException()
    }

    private fun root(tree: Uri) = Docs.buildDocumentUriUsingTree(tree, Docs.getTreeDocumentId(tree))

    suspend fun scan(library: GemmaLibrary, tree: Uri): GemmaLibrary = gemmaStep(GemmaProblem.FOLDER) {
        require(tree.authority == "com.android.externalstorage.documents")
        resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val found = mutableListOf<GemmaModel>()
        val refreshed = mutableMapOf<String, String>()
        var rejected: GemmaFailure? = null
        suspend fun visit(directory: Uri, depth: Int) {
            for (file in children(directory)) {
                currentCoroutineContext().ensureActive()
                if (file.directory) {
                    if (depth < 2 && !file.name.startsWith('.')) visit(file.uri, depth + 1)
                } else if (isGemmaBundle(file.name)) {
                    try {
                        val previous = library.previous(file.uri)
                        val checked = definitions.inspect(file.uri, file.name, previous)
                        if (previous != null) refreshed[previous.uri] = checked.uri
                        found += checked
                    } catch (e: GemmaFailure) {
                        if (e.problem !in listOf(GemmaProblem.BUNDLE, GemmaProblem.ACCESS)) throw e
                        Log.w("Gemma", "Skipping unavailable bundle ${file.name}", e)
                        rejected = e
                    }
                }
            }
        }
        visit(root(tree), 0)
        if (found.isEmpty()) rejected?.let { throw it }
        val selected = refreshed[library.selected] ?: library.selected
        library.copy(selected = selected).scanned(tree.toString(), found) { source ->
            val uri = source.toUri()
            source in refreshed || (Docs.isTreeUri(uri) && uri.authority == tree.authority && Docs.getTreeDocumentId(uri) == Docs.getTreeDocumentId(tree))
        }
    }

    suspend fun download(library: GemmaLibrary, progress: (Float) -> Unit): GemmaLibrary {
        val folder = root(checkNotNull(library.folder).toUri())
        val existing = children(folder).find { it.name.equals(GEMMA_FILE, true) }
        val uri = gemmaStep(GemmaProblem.DOWNLOAD) {
            if (existing == null) downloadGemma(resolver, folder, progress)
            else gemmaStep(GemmaProblem.CONFLICT) {
                verifySavedGemma(resolver, existing.uri, progress)
                existing.uri
            }
        }
        return adopt(library, uri, GEMMA_FILE)
    }
}

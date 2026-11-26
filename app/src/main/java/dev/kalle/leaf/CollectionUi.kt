package dev.kalle.leaf

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OrganizedLibraryScreen(books: List<Book>, library: Library, style: ReadingStyle, busy: Boolean,
    problem: String?, onTheme: () -> Unit, onAdd: () -> Unit, onRefresh: () -> Unit,
    onRepair: () -> Unit, onOpen: (Book) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = remember { context.getSystemService(ClipboardManager::class.java) }
    var query by remember { mutableStateOf(library.query) }
    var mode by remember { mutableStateOf(library.browseMode) }
    var path by remember { mutableStateOf(library.browsePath) }
    var revision by remember { mutableIntStateOf(0) }
    var showSearch by remember { mutableStateOf(query.isNotEmpty()) }
    var menu by remember { mutableStateOf(false) }
    var modes by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf<String?>(null) }
    var transferError by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(library.importDraft) }
    var preview by remember { mutableStateOf<CollectionImport?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val searchFocus = remember { FocusRequester() }
    var requestFocus by remember { mutableIntStateOf(0) }
    LaunchedEffect(requestFocus) { if (requestFocus > 0) searchFocus.requestFocus() }
    fun navigate(nextMode: BrowseMode, nextPath: List<String>) {
        mode = nextMode; path = nextPath; library.browseMode = nextMode; library.browsePath = nextPath
    }
    BackHandler(path.isNotEmpty() && transfer == null) { navigate(mode, path.dropLast(1)) }
    val view = remember(books, mode, path, query, revision) { collectionView(books, library::info, mode, path, query) }
    val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            try {
                val raw = library.exportCollection()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(raw) }
                        ?: error("The selected file could not be written.")
                }
                transfer = null; snackbar.showSnackbar("Collection JSON exported")
            } catch (e: Exception) { transferError = e.message ?: "Could not write collection JSON." }
        }
    }
    val openJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            working = true
            try {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                        val buffer = CharArray(8192); val text = StringBuilder()
                        while (true) { val n = reader.read(buffer); if (n < 0) break
                            require(text.length + n <= 4_000_000) { "Collection JSON exceeds 4 MB." }; text.append(buffer, 0, n) }
                        text.toString()
                    } ?: error("The selected JSON file could not be read.")
                }
                draft = raw; library.importDraft = raw; preview = null; transferError = null
            } catch (e: Exception) { transferError = e.message ?: "Could not read JSON." }
            finally { working = false }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().widthIn(max = 860.dp).padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Books", fontSize = 30.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                if (books.isNotEmpty()) SmallAction("Search books", "⌕", { showSearch = true; requestFocus++ })
                SmallAction(if (style.dark) "Use light theme" else "Use dark theme", if (style.dark) "☼" else "☾", onTheme)
                Box {
                    SmallAction("Collection menu", "⋮", { menu = true })
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Add folder") }, onClick = { menu = false; onAdd() }, enabled = !busy)
                        if (library.roots.isNotEmpty()) DropdownMenuItem(text = { Text("Refresh folders") }, onClick = { menu = false; onRefresh() }, enabled = !busy)
                        if (books.isNotEmpty()) {
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("Export collection") }, onClick = { menu = false; transfer = "export"; transferError = null })
                            DropdownMenuItem(text = { Text("Import organization") }, onClick = { menu = false; transfer = "import"; transferError = null; preview = null })
                        }
                        if (library.canUndoOrganization) DropdownMenuItem(text = { Text("Undo last organization import") }, onClick = {
                            menu = false
                            scope.launch { library.undoCollectionImport(); revision++; snackbar.showSnackbar("Previous organization restored") }
                        })
                    }
                }
            }
            if (books.isNotEmpty()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (path.isNotEmpty()) SmallAction("Back to ${path.dropLast(1).lastOrNull() ?: mode.label}", "‹", { navigate(mode, path.dropLast(1)) })
                Box {
                    TextButton(onClick = { modes = true }) { Text(mode.label + " ▾") }
                    DropdownMenu(modes, { modes = false }) {
                        BrowseMode.entries.forEach { option -> DropdownMenuItem(text = { Text(option.label) },
                            onClick = { modes = false; navigate(option, emptyList()) }) }
                    }
                }
                if (path.isNotEmpty()) Text(path.joinToString(" › "), fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
            }
            if (showSearch) OutlinedTextField(query, { query = it; library.query = it },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).focusRequester(searchFocus), singleLine = true,
                placeholder = { Text("Title, author, genre or series") }, trailingIcon = {
                    TextButton(onClick = {
                        if (query.isEmpty()) showSearch = false else { query = ""; library.query = ""; searchFocus.requestFocus() }
                    }) { Text(if (query.isEmpty()) "Close" else "Clear") }
                })
            if (problem != null) Column {
                Text(problem, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onRepair, enabled = !busy) { Text("Select folder") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (books.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                    Text("Choose a folder of EPUBs and PDFs.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                val key = mode.name + ":" + JSONArray(path).toString() + ":" + query
                key(key) {
                    val saved = remember(key) { library.browseScroll(key) }
                    val list = rememberLazyListState(saved.first, saved.second)
                    LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
                        .collect { (index, offset) -> library.saveBrowseScroll(key, index, offset) } }
                    LazyColumn(state = list, modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                        items(view.groups, key = { "group:${it.name}" }) { group ->
                            Row(Modifier.fillMaxWidth().clickable { navigate(mode, path + group.name) }.padding(vertical = 20.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(group.label, fontSize = 21.sp, fontWeight = FontWeight.Medium)
                                    Text("${group.count} ${if (group.count == 1) "book" else "books"}", fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text("›", fontSize = 26.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        if (view.groups.isEmpty() && view.books.isEmpty()) item {
                            Text(if (query.isBlank()) "No books here." else "No books match “$query” here.", Modifier.padding(vertical = 24.dp))
                        }
                        if (view.groups.isNotEmpty() && view.books.isNotEmpty()) item {
                            Text(when (mode) { BrowseMode.SERIES -> if (path.isEmpty()) "Outside a series" else "Books in ${path.last()}"; BrowseMode.AUTHORS -> "Author unknown";
                                BrowseMode.GENRES -> "Genre unknown"; else -> "Books" }, Modifier.padding(top = 16.dp),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(view.books, key = { "book:${it.id}" }) { book ->
                            BookRow(book, library.place(book.id), library.info(book), showSeries = mode != BrowseMode.SERIES,
                                onOpen = { onOpen(library.readingBook(book)) })
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center) {
                FilledTonalButton(onClick = onAdd, enabled = !busy, contentPadding = PaddingValues(horizontal = 26.dp, vertical = 14.dp)) {
                    Text(if (busy) "Finding books…" else if (books.isEmpty()) "Choose book folder" else "Add folder")
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
    }
    if (transfer != null) ModalBottomSheet(onDismissRequest = { if (!working) transfer = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 24.dp).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(if (transfer == "export") "Export collection" else "Import organization", fontSize = 24.sp, fontWeight = FontWeight.Medium)
            if (transfer == "export") {
                Text("Give this metadata JSON to an LLM, then import its organized JSON.", Modifier.padding(vertical = 16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        val raw = library.exportCollection()
                        if (raw.length > 400_000) transferError = "This collection is too large for the clipboard. Save a JSON file instead."
                        else { clipboard.setPrimaryClip(ClipData.newPlainText("Leaf collection", raw)); transfer = null
                            scope.launch { snackbar.showSnackbar("Collection JSON copied") } }
                    }) { Text("Copy JSON") }
                    OutlinedButton(onClick = { saveJson.launch("leaf-collection.json") }) { Text("Save JSON") }
                }
            } else {
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = {
                        val pasted = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        if (pasted.length > 4_000_000) transferError = "Collection JSON exceeds 4 MB."
                        else { draft = pasted; library.importDraft = draft; preview = null; transferError = null }
                    }, enabled = !working) { Text("Paste JSON") }
                    TextButton(onClick = { openJson.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, enabled = !working) { Text("Open JSON") }
                }
                OutlinedTextField(draft, { value ->
                    if (value.length <= 4_000_000) { draft = value; library.importDraft = value; preview = null; transferError = null }
                    else transferError = "Collection JSON exceeds 4 MB."
                }, label = { Text("Organized collection JSON") }, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6, enabled = !working)
                if (preview == null) Button(onClick = {
                    working = true
                    scope.launch {
                        try { preview = withContext(Dispatchers.Default) { library.previewCollection(draft) }; transferError = null }
                        catch (e: Exception) { transferError = e.message ?: "Could not read this collection JSON." }
                        finally { working = false }
                    }
                }, enabled = draft.isNotBlank() && !working, modifier = Modifier.padding(top = 12.dp)) { Text(if (working) "Reading JSON…" else "Review changes") }
                preview?.let { parsed ->
                    Text("${parsed.changed} ${if (parsed.changed == 1) "book changes" else "books change"}", Modifier.padding(top = 16.dp))
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 200.dp)) {
                        items(books.filter { parsed.values[it.id]?.let { next -> next != library.info(it) } == true }, key = { it.id }) { book ->
                            val next = parsed.values.getValue(book.id)
                            Column(Modifier.padding(vertical = 10.dp)) {
                                Text(next.title, fontWeight = FontWeight.Medium)
                                if (next.authors.isNotEmpty()) Text(next.authors.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                                if (next.genres.isNotEmpty()) Text(next.genres.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                if (next.seriesPath.isNotEmpty()) Text(next.seriesLabel(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    Button(onClick = {
                        working = true
                        scope.launch {
                            try {
                                val count = library.importCollection(draft)
                                revision++; library.importDraft = ""; draft = ""; transfer = null
                                if (snackbar.showSnackbar("Organized $count books", "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                                    library.undoCollectionImport(); revision++
                                }
                            } catch (e: Exception) { transferError = e.message ?: "Could not import organization." }
                            finally { working = false }
                        }
                    }, enabled = parsed.changed > 0 && !working, modifier = Modifier.padding(top = 8.dp)) { Text(if (working) "Importing…" else "Apply organization") }
                }
            }
            transferError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
        }
    }
}

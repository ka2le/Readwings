package dev.kalle.leaf

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** Fit the complete labels, otherwise keep the current view and every alternative within reach. */
@Composable
private fun LibraryTabs(mode: BrowseMode, browserContext: Boolean, inside: Boolean, modifier: Modifier,
    choose: (BrowseMode) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tabs = BrowseMode.entries.filter { it != BrowseMode.GENRES }
    val labelStyle = MaterialTheme.typography.titleMedium
    val measure = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val labelsWidth = tabs.sumOf { measure.measure(it.label.ui(), labelStyle).size.width }
        val inset = with(LocalDensity.current) { ((constraints.maxWidth - labelsWidth) / (tabs.size * 2)).toDp() }
        val compact = inset < 4.dp
        val padding = inset.coerceIn(4.dp, 8.dp)
        var menu by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.Bottom) {
            for (option in if (compact) listOf(mode) else tabs) {
                val active = !browserContext && option == mode
                Column(Modifier.width(IntrinsicSize.Max).clip(RoundedCornerShape(4.dp))
                    .clickable(role = if (compact) Role.Button else Role.Tab,
                        onClickLabel = if (compact) "Library views".ui() else null) {
                        if (compact) menu = true else choose(option)
                    }
                    .semantics {
                        if (compact) stateDescription = if (menu) "Expanded".ui() else "Collapsed".ui()
                        else selected = active
                    }.padding(start = padding, end = padding, top = 12.dp, bottom = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(option.label.ui(), style = labelStyle, modifier = Modifier.weight(1f, fill = false),
                            color = if (active) colors.onSurface else colors.onSurfaceVariant)
                        if (compact) Icon(if (menu) LeafIcons.Collapse else LeafIcons.Expand,
                            null, Modifier.padding(start = 6.dp).size(20.dp))
                    }
                    Canvas(Modifier.fillMaxWidth().padding(top = 3.dp).height(5.dp)) {
                        if (active) drawPath(brushStroke(Offset(0f, size.height * .7f), Offset(size.width * .3f, size.height * .05f),
                            Offset(size.width * .72f, size.height * .25f), Offset(size.width, size.height * .5f), size.height),
                            colors.primary.copy(alpha = if (inside) .5f else 1f))
                    }
                }
            }
        }
        if (compact) DropdownMenu(menu, { menu = false }, containerColor = colors.surfaceContainerLow,
            shape = RoundedCornerShape(4.dp)) {
            tabs.forEach { option ->
                val active = !browserContext && option == mode
                DropdownMenuItem(text = { Text(option.label.ui(), color = if (active) colors.primary else colors.onSurface) },
                    modifier = Modifier.semantics { selected = active },
                    onClick = { menu = false; choose(option) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun OrganizedLibraryScreen(books: List<Book>, library: Library, style: ReadingStyle, busy: Boolean,
    problem: String?, onTheme: () -> Unit, onAdd: () -> Unit, onRefresh: () -> Unit,
    onRepair: () -> Unit, onOpen: (Book) -> Unit, onFind: () -> Unit, phoneStatus: String?, repairLabel: String,
    onSettings: () -> Unit, haptics: Haptics, showSettings: Boolean = false, onCloseSettings: () -> Unit = {},
    settings: CollectionSettings) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val clipboard = remember { context.getSystemService(ClipboardManager::class.java) }
    var query by remember { mutableStateOf(library.query) }
    var mode by remember { mutableStateOf(library.browseMode) }
    var path by remember { mutableStateOf(library.browsePath) }
    var revision by remember { mutableIntStateOf(0) }
    var showSearch by rememberSaveable { mutableStateOf(query.isNotEmpty()) }
    var browserRequest by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var requestCount by remember { mutableIntStateOf(0) }
    var browserContext by remember { mutableStateOf(library.activeShelf != null || library.browseSection != "books") }
    var navigationVersion by remember { mutableIntStateOf(0) }
    var shelfEditing by remember { mutableStateOf(false) }
    val compactShelfEditor = shelfEditing && WindowInsets.isImeVisible
    var searchFocused by remember { mutableStateOf(false) }
    val typingSearch = showSearch && searchFocused && WindowInsets.isImeVisible && !shelfEditing
    var transfer by rememberSaveable { mutableStateOf<String?>(null) }
    var export by rememberSaveable(stateSaver = MetadataExport.Saver) { mutableStateOf(MetadataExport()) }
    var transferError by rememberSaveable { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(library.importDraft) }
    var preview by remember { mutableStateOf<CollectionImport?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val searchFocus = remember { FocusRequester() }
    var requestFocus by remember { mutableIntStateOf(0) }
    LaunchedEffect(requestFocus) { if (requestFocus > 0) searchFocus.requestFocus() }
    fun navigate(nextMode: BrowseMode, nextPath: List<String>) {
        navigationVersion++
        mode = nextMode; path = nextPath; library.browseMode = nextMode; library.browsePath = nextPath
    }
    BackHandler(path.isNotEmpty() && transfer == null) { navigate(mode, path.dropLast(1)) }
    val view = remember(books, mode, path, query, revision, AppLanguage.locale) { collectionView(books, library::info, mode, path, query) }
    val pathLabel = remember(books, mode, path, revision, AppLanguage.locale) {
        path.mapIndexed { index, name ->
            if (mode != BrowseMode.SERIES) name else books.asSequence().map(library::info)
                .filter { info -> info.seriesPath.take(index + 1).map { it.name } == path.take(index + 1) }
                .mapNotNull { it.seriesPath.getOrNull(index) }.firstOrNull { it.number != null }?.label() ?: name
        }.joinToString(" › ")
    }
    val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            working = true
            try {
                val result = withContext(Dispatchers.IO) {
                    val filename = runCatching {
                        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                            null, null, null)?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                    }.getOrNull()
                    export.write(filename, library::exportCollection) { context.contentResolver.openOutputStream(uri, "wt") }
                }
                export = result
                transferError = null
                if (result.error == null) {
                    transfer = null
                    scope.launch { snackbar.showSnackbar("Collection JSON exported".ui()) }
                }
            }
            finally { working = false }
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
    var copying by remember { mutableStateOf(false) }
    var copyStatus by remember { mutableStateOf<String?>(null) }
    var moveTarget by remember { mutableStateOf<android.net.Uri?>(null) }
    fun performMove(uri: android.net.Uri) { scope.launch {
        copying = true; copyStatus = "Moving books…"; moveTarget = null
        try {
            val result = library.moveToFolder(uri) { n, total -> scope.launch { copyStatus = "$n of $total books gathered" } }
            copyStatus = "${result.moved} books now read from the new folder." +
                if (result.originalsKept > 0) " ${result.originalsKept} originals could not be removed." else " Originals removed after verification."
        } catch (e: Exception) { copyStatus = e.message ?: "Could not move books. Unverified sources were kept." }
        finally { copying = false }
    } }
    val copyFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) try {
            context.contentResolver.takePersistableUriPermission(uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            moveTarget = uri; copyStatus = null
        } catch (e: Exception) { copyStatus = e.message ?: "This folder did not grant write access. Choose a writable folder." }
    }
    val colors = MaterialTheme.colorScheme
    @Composable fun recovery(message: String) {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(18.dp))
            .background(colors.secondaryContainer).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = if (books.isEmpty()) 4.dp else 12.dp)) {
            Text(message.messageText(), color = colors.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onRepair, enabled = !busy, contentPadding = PaddingValues(0.dp)) { Text(repairLabel) }
        }
    }
    val androidView = LocalView.current
    var shelfView by remember { mutableStateOf(library.shelfView) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().widthIn(max = 860.dp).padding(horizontal = CollectionGutter)
            .then(if (showSettings) Modifier.clearAndSetSemantics { } else Modifier)) {
            // One quiet row: where you are in the collection on the left, search and settings on the right.
            @Composable fun settingsButton() = IconAction("Settings".ui(), LeafIcons.Cog, { focus.clearFocus(); keyboard?.hide(); onSettings() })
            if (!compactShelfEditor && !typingSearch) Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (books.isEmpty()) Spacer(Modifier.weight(1f)) else {
                    LibraryTabs(mode, browserContext, path.isNotEmpty(), Modifier.weight(1f)) { option ->
                        if (browserContext || option != mode || path.isNotEmpty()) {
                            haptics.play(androidView, Haptics.Kind.TOGGLE)
                            navigate(option, emptyList())
                        }
                    }
                    IconAction("Search books".ui(), LeafIcons.Search, { showSearch = true; requestFocus++ })
                }
                settingsButton()
            }
            if (books.isNotEmpty() && path.isNotEmpty() && !browserContext && !compactShelfEditor) Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(ui("Back to @1", path.dropLast(1).lastOrNull() ?: mode.label.ui()), LeafIcons.Back, { navigate(mode, path.dropLast(1)) })
                Text(pathLabel, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
            }
            if (showSearch && !compactShelfEditor) Row(Modifier.fillMaxWidth().padding(vertical = if (typingSearch) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it; library.query = it },
                    modifier = Modifier.weight(1f).focusRequester(searchFocus).onFocusChanged { searchFocused = it.isFocused }
                        .semantics { contentDescription = "Title, author, genre or series".ui() }, singleLine = true,
                    leadingIcon = if (typingSearch) null else ({ Icon(LeafIcons.Search, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant) }),
                    placeholder = { Text("Title, author, genre or series".ui(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = {
                        TextButton(onClick = {
                            if (query.isEmpty()) { focus.clearFocus(); keyboard?.hide(); showSearch = false }
                            else { query = ""; library.query = ""; searchFocus.requestFocus() }
                        }) { Text(if (query.isEmpty()) "Close".ui() else "Clear".ui()) }
                    }, shape = RoundedCornerShape(4.dp), colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = colors.surfaceContainerLow, focusedContainerColor = colors.surfaceContainerLow,
                        unfocusedBorderColor = colors.outlineVariant))
                if (typingSearch) settingsButton()
            }
            if (problem != null && books.isNotEmpty()) recovery(problem)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(50)),
                trackColor = colors.surfaceContainerHighest)
            if (phoneStatus != null) Text(phoneStatus.messageText(), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
            moveTarget?.let { target ->
                val sources = library.books.filter { it.id !in library.shelves.layout.removed }
                val name = runCatching { android.provider.DocumentsContract.getTreeDocumentId(target) }.getOrDefault(target.toString())
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(ui("Gather into @1", name), style = MaterialTheme.typography.titleMedium)
                    Text("Folder shelves → author or title → series/subseries. Readwing will read the verified files here, then remove their originals.".ui(),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Row {
                        TextButton(onClick = { performMove(target) }, enabled = sources.isNotEmpty()) { Text(if (sources.size == 1) "Move 1 book".ui() else ui("Move @1 books", sources.size)) }
                        TextButton(onClick = { moveTarget = null }) { Text("Cancel".ui()) }
                    }
                }
            }
            if (copyStatus != null) Text(copyStatus!!.messageText(), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
            if (books.isEmpty()) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    // Trade the illustration for recovery, leaving both import targets in place.
                    val heading = MaterialTheme.typography.headlineSmall
                    val introHeight = 132.dp + 24.dp + with(LocalDensity.current) { heading.lineHeight.toDp() }
                    Box(Modifier.fillMaxWidth().height(introHeight), contentAlignment = Alignment.BottomCenter) {
                        if (problem == null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            EmptyShelf()
                            Text("No books yet".ui(), style = heading, modifier = Modifier.padding(top = 24.dp))
                        } else recovery(problem)
                    }
                    TextButton(onClick = onFind, enabled = !busy) { Text("Find EPUBs on this phone".ui(), textAlign = TextAlign.Center) }
                    TextButton(onClick = onAdd, enabled = !busy) { Text("Add a folder · EPUB & PDF".ui(), textAlign = TextAlign.Center) }
                }
            } else CollectionBrowser(library.books, library, mode, path, query, shelfView, revision, haptics, { if (!copying) onOpen(it) },
                ::navigate, Modifier.weight(1f), onContextChange = { browserContext = it }, navigationVersion = navigationVersion, onEditingChange = { shelfEditing = it },
                request = browserRequest, typingSearch = typingSearch)
            LibraryNarrationRow(library, onOpen)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 12.dp)) { data ->
            Snackbar(data, containerColor = colors.inverseSurface, shape = RoundedCornerShape(4.dp),
                contentColor = colors.inverseOnSurface, actionColor = colors.primaryContainer)
        }
        // Settings opens over the library, which stays as it was underneath: the collection's own
        // actions live here, next to appearance and reading feel.
        if (showSettings) Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
            val collection: (@Composable () -> Unit)? = if (books.isEmpty()) null else {
                {
                    fun request(kind: String) { onCloseSettings(); requestCount++; browserRequest = kind to requestCount }
                    SettingsSwitch("Books on shelves".ui(), shelfView) {
                        shelfView = it; library.shelfView = it; haptics.play(androidView, Haptics.Kind.TOGGLE)
                    }
                    SettingsRow("Favourites".ui()) { request("favourites") }
                    SettingsRow("Possible duplicates".ui()) { request("copies") }
                    SettingsRow("New shelf".ui()) { request("new-shelf") }
                }
            }
            settings(collection) {
                SettingsRow(if (busy) "Finding books…".ui() else "Find EPUBs on this phone".ui(), enabled = !busy) { onCloseSettings(); onFind() }
                SettingsRow("Add a folder · EPUB & PDF".ui(), enabled = !busy) { onCloseSettings(); onAdd() }
                if (library.roots.isNotEmpty()) SettingsRow("Refresh folders".ui(), enabled = !busy, navigates = false) { onCloseSettings(); onRefresh() }
                if (books.isNotEmpty()) {
                    SettingsRow("Gather books into one folder".ui(), enabled = !copying && !busy) {
                        onCloseSettings(); copyFolder.launch(null) }
                    SettingsRow("Export collection".ui()) {
                        onCloseSettings(); transfer = "export"; export = MetadataExport(); transferError = null }
                    SettingsRow("Import organization".ui()) {
                        onCloseSettings(); snackbar.currentSnackbarData?.dismiss(); transfer = "import"; transferError = null; preview = null }
                }
                if (library.canUndoOrganization) SettingsRow("Undo last organization import".ui(), navigates = false) {
                    onCloseSettings(); scope.launch { library.undoCollectionImport(); revision++; snackbar.showSnackbar("Previous organization restored".ui()) } }
            }
        }
    }
    if (transfer != null) ModalBottomSheet(onDismissRequest = { if (!working) transfer = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text(if (transfer == "export") "Export collection".ui() else "Import organization".ui(), fontSize = 24.sp, fontWeight = FontWeight.Medium)
            if (transfer == "export") {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text("Give this metadata JSON to an LLM, then import its organized JSON.".ui(), Modifier.padding(vertical = 16.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = !working, onClick = {
                            val raw = library.exportCollection()
                            if (raw.length > 400_000) transferError = "This collection is too large for the clipboard. Save a JSON file instead.".ui()
                            else { clipboard.setPrimaryClip(ClipData.newPlainText("Readwing collection".ui(), raw)); transfer = null
                                scope.launch { snackbar.showSnackbar("Collection JSON copied".ui()) } }
                        }) { Text("Copy JSON".ui()) }
                        OutlinedButton(onClick = { saveJson.launch(export.filename) }, enabled = !working,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) { Text(if (export.error != null) "Choose file again".ui() else "Save JSON".ui()) }
                    }
                    export.error?.let { Text("${export.filename} — ${it.messageText()}", color = colors.error) }
                }
            } else if (preview == null) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    FlowRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(onClick = {
                            val pasted = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (pasted.isBlank()) transferError = "The clipboard has no JSON text.".ui()
                            else if (pasted.length > 4_000_000) transferError = "Collection JSON exceeds 4 MB."
                            else { draft = pasted; library.importDraft = draft; preview = null; transferError = null }
                        }, enabled = !working) { Text("Paste JSON".ui()) }
                        TextButton(onClick = { openJson.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, enabled = !working) { Text("Open JSON".ui()) }
                    }
                    OutlinedTextField(draft, { value ->
                        if (value.length <= 4_000_000) { draft = value; library.importDraft = value; preview = null; transferError = null }
                        else transferError = "Collection JSON exceeds 4 MB."
                    }, label = { Text("Organized collection JSON".ui()) }, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6,
                        shape = RoundedCornerShape(16.dp), enabled = !working)
                }
                Button(onClick = {
                    working = true
                    scope.launch {
                        try {
                            preview = withContext(Dispatchers.Default) { library.previewCollection(draft) }
                            transferError = null; keyboard?.hide()
                        }
                        catch (e: Exception) { transferError = e.message ?: "Could not read this collection JSON.".ui() }
                        finally { working = false }
                    }
                }, enabled = draft.isNotBlank() && !working, modifier = Modifier.padding(top = 12.dp)) { Text(if (working) "Reading JSON…".ui() else "Review changes".ui()) }
            } else {
                preview?.let { parsed ->
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (parsed.changed == 0) "Organization already matches your books.".ui() else
                            "${parsed.changed} ${if (parsed.changed == 1) "book changes".ui() else "books change".ui()}", Modifier.weight(1f))
                        TextButton(onClick = { preview = null; transferError = null }, enabled = !working) { Text("Edit JSON".ui()) }
                    }
                    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                        items(books.filter { parsed.values[it.id]?.let { next -> next != library.info(it) } == true }, key = { it.id }) { book ->
                            val previous = library.info(book)
                            val next = parsed.values.getValue(book.id)
                            Column(Modifier.padding(vertical = 10.dp)) {
                                Text(previous.title, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                                Text(listOf(book.sourceFolder, book.filename).filter { it.isNotBlank() }.joinToString("/"),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OrganizationChange("Title".ui(), previous.title, next.title)
                                OrganizationChange("Authors".ui(), previous.authors.joinToString(", "), next.authors.joinToString(", "))
                                OrganizationChange("Genres".ui(), previous.genres.joinToString(" · "), next.genres.joinToString(" · "))
                                OrganizationChange("Series".ui(), previous.seriesLabel(), next.seriesLabel())
                            }
                        }
                    }
                    if (parsed.changed > 0) Button(onClick = {
                        working = true
                        scope.launch {
                            try {
                                val count = library.importCollection(draft)
                                revision++; library.importDraft = ""; draft = ""; transfer = null
                                // The transaction is finished; snackbar recovery must not block the next import.
                                scope.launch {
                                    if (snackbar.showSnackbar(ui("Organized @1 @2", count, if (count == 1) "book".ui() else "books".ui()), "Undo".ui(), duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                                        library.undoCollectionImport(); revision++
                                    }
                                }
                            } catch (e: Exception) { transferError = e.message ?: "Could not import organization.".ui() }
                            finally { working = false }
                        }
                    }, enabled = parsed.changed > 0 && !working, modifier = Modifier.padding(top = 8.dp)) { Text(if (working) "Importing…".ui() else "Apply organization".ui()) }
                }
            }
            transferError?.let { Text(it.messageText(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
        }
    }
}

@Composable
private fun OrganizationChange(label: String, previous: String, next: String) {
    if (previous == next) return
    Column(Modifier.padding(top = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("${previous.ifBlank { "None".ui() }} → ${next.ifBlank { "None".ui() }}", style = MaterialTheme.typography.bodyMedium)
    }
}

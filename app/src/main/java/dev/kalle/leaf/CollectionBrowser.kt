package dev.kalle.leaf

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.util.UUID

private data class ShelfRowDrag(val book: Book, val shelfId: String?, val order: List<Book>)
private data class ShelfRows(val books: List<Book>, val paths: List<List<SeriesPart>>, val shelfId: String?) {
    val hasSeries = paths.any { it.isNotEmpty() }
}

/** Describe the actual saved delta, including partial selections and grouped copies. */
internal fun LibraryLayout.changeSummary(before: LibraryLayout, title: (String) -> String?): String {
    fun subject(ids: Collection<String>) = ids.singleOrNull()?.let(title) ?: ids.size.toString()
    if (removed != before.removed) return if (removed.size > before.removed.size)
        ui("@1 removed from Readwing", subject(removed - before.removed))
    else ui("@1 restored to Readwing", subject(before.removed - removed))
    if (favourites != before.favourites) return if (favourites.size > before.favourites.size)
        ui("@1 added to favourites", subject(favourites - before.favourites))
    else ui("@1 removed from favourites", subject(before.favourites - favourites))
    if (pinned != before.pinned) return if (pinned.size > before.pinned.size)
        ui("@1 pinned", subject(pinned - before.pinned)) else ui("@1 unpinned", subject(before.pinned - pinned))
    if (hidden != before.hidden) return if (hidden.size > before.hidden.size)
        ui("@1 hidden", subject(hidden - before.hidden)) else ui("@1 unhidden", subject(before.hidden - hidden))
    if (merged != before.merged) return if (merged.any { it !in before.merged }) "Entries merged".ui() else "Entries separated".ui()
    if (groupCopies != before.groupCopies) return if (groupCopies) "Matching copies grouped".ui() else "Matching copies shown separately".ui()
    if (shelfSort != before.shelfSort) return "Shelf sorting changed".ui()
    if (orders != before.orders) return "Books reordered".ui()
    val old = before.shelves.associateBy { it.id }
    // A folder move can remove membership from another shelf. Prefer the destination.
    var removal: String? = null
    for (shelf in shelves) {
        val previous = old[shelf.id]
        if (previous == shelf) continue
        val name = shelf.displayName
        if (shelf.hidden != (previous?.hidden ?: false))
            return ui(if (shelf.hidden) "@1 hidden" else "@1 unhidden", name)
        if (previous != null && previous.folder != shelf.folder)
            return ui(if (shelf.folder) "@1 converted to folder" else "@1 converted to tag", name)
        if (previous != null && previous.name != shelf.name) return "Shelf renamed".ui()
        val added = shelf.members - previous?.members.orEmpty().toSet()
        if (added.isNotEmpty()) return ui(if (shelf.folder) "@1 moved to @2" else "@1 added to @2", subject(added), name)
        if (previous == null) return ui("Created @1", name)
        val lost = previous.members - shelf.members.toSet()
        if (lost.isNotEmpty()) removal = ui("@1 removed from @2", subject(lost), name)
    }
    return removal ?: "Shelves reordered".ui()
}

/** Selection and transfer use the shelves and books already on screen. */
@Composable
internal fun CollectionBrowser(books: List<Book>, library: Library, mode: BrowseMode, path: List<String>, query: String,
    shelfView: Boolean, revision: Int, haptics: Haptics, onOpen: (Book) -> Unit,
    navigate: (BrowseMode, List<String>) -> Unit, modifier: Modifier = Modifier,
    onContextChange: (Boolean) -> Unit = {}, navigationVersion: Int = 0,
    onMarkedBooksChange: (List<String>) -> Unit = {}, onEditingChange: (Boolean) -> Unit = {},
    request: Pair<String, Int>? = null, typingSearch: Boolean = false) {
    var layout by remember { mutableStateOf(library.shelves.layout) }
    var activeShelf by remember { mutableStateOf(library.activeShelf) }
    var selected by rememberSaveable(stateSaver=listSaver<Set<String>,String>(save={ it.toList() },restore={ it.toSet() })) { mutableStateOf<Set<String>>(emptySet()) }
    var selectionAnchor by rememberSaveable { mutableStateOf<String?>(null) }
    var focusedBook by rememberSaveable { mutableStateOf<String?>(null) }
    var section by remember { mutableStateOf(library.browseSection) }
    var newShelf by remember { mutableStateOf(false) }
    var shelfName by remember { mutableStateOf(library.shelfDraft) }
    var folder by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(library.shelves.error) }
    // Undo is offered after a change made here, not forever after one long ago.
    var beforeChange by remember { mutableStateOf<LibraryLayout?>(null) }
    var readVersion by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragAt by remember { mutableStateOf(Offset.Zero) }
    val bounds = remember { mutableMapOf<String, Rect>() }
    val rowDrags = remember { mutableMapOf<String, ShelfRowDrag>() }
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val shelfFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val androidView = LocalView.current
    val markedReport by rememberUpdatedState(onMarkedBooksChange)
    val context = LocalContext.current
    // The book named in the panel above the shelves. Only the panel reads it, so sliding a shelf
    // redraws the panel and nothing else.
    val currentBook = remember { mutableStateOf(library.currentBook) }
    var resetting by remember { mutableStateOf<Book?>(null) }
    fun browsed(book: Book) { if (currentBook.value != book.id) { currentBook.value = book.id; library.currentBook = book.id } }
    LaunchedEffect(selected, focusedBook, books) {
        markedReport(if (selected.isNotEmpty()) selected.toList() else listOfNotNull(focusedBook?.takeIf { id -> books.any { it.id == id } }))
    }
    LaunchedEffect(activeShelf, section, mode, path, query) { focusedBook = null }
    fun markFocused(book: Book) {
        browsed(book)
        focusedBook = book.id
        if (selected.isEmpty()) markedReport(listOf(book.id))
    }
    LaunchedEffect(newShelf) { onEditingChange(newShelf); if (newShelf) shelfFocus.requestFocus() }
    LaunchedEffect(activeShelf, section) { library.activeShelf = activeShelf; library.browseSection = section }
    // External browse navigation exits shelf/subview context, but first composition restores it.
    var lastBrowse by remember { mutableStateOf(Triple(mode, path, navigationVersion)) }
    fun change(next: LibraryLayout): Boolean = try {
        library.shelves.update(next)
        if (library.shelves.layout != layout) beforeChange = layout
        layout = library.shelves.layout
        message = null
        true
    } catch (e: Exception) { message = e.message ?: "Could not save shelves. Try again.".ui(); false }
    fun createShelf() {
        if (shelfName.isBlank()) return
        val shelf = BookShelfRecord(UUID.randomUUID().toString(), shelfName.trim(), folder)
        if (change(layout.copy(shelves = layout.shelves + shelf).assign(selected, shelf.id))) {
            shelfName = ""; library.shelfDraft = ""
            if (selected.isNotEmpty()) {
                selected = emptySet()
                focus.clearFocus()
                keyboard?.hide()
                newShelf = false
            } else shelfFocus.requestFocus() // Standalone creation supports repeated entry.
        }
    }
    fun toggle(ids: Set<String>, values: Set<String>) = if (ids.all { it in values }) values - ids else values + ids
    // Series describe sections inside a shelf. Keep earlier hidden-series rules for recovery,
    // but do not turn metadata into additional top-level shelves.
    val shelves = layout.shelves.filterNot { it.id.startsWith("series:") && it.rule == "series" && !it.hidden }
    fun saveShelf(shelf: BookShelfRecord) { change(layout.copy(shelves =
        if (layout.shelves.any { it.id == shelf.id }) layout.shelves.map { if (it.id == shelf.id) shelf else it }
        else layout.shelves + shelf)) }
    fun chooseShelf(shelf: BookShelfRecord) {
        if (selected.isNotEmpty()) {
            // A rule-based shelf is a tag; explicitly added members coexist with its automatic rule.
            val base = if (layout.shelves.none { it.id == shelf.id }) layout.copy(shelves = layout.shelves + shelf) else layout
            if (change(base.assign(selected, shelf.id))) selected = emptySet()
        } else { activeShelf = shelf.id; section = "books" }
    }
    val allHidden = layout.copy(shelves = shelves).hiddenIds(books, library::info)
    val available = books.filter { it.id !in layout.removed }
    val ordinary = available.filter { it.id !in allHidden }
    val currentShelf = shelves.firstOrNull { it.id == activeShelf }
    val inContext = currentShelf != null || section != "books"
    LaunchedEffect(inContext) { onContextChange(inContext) }
    val candidateIds = remember(ordinary, revision) { duplicateCandidates(ordinary, library::info).flatten().map { it.id }.toSet() }
    val browsing = when (section) {
        "hidden" -> available.filter { it.id in allHidden }
        "removed" -> books.filter { it.id in layout.removed }
        "favourites" -> ordinary.filter { it.id in layout.favourites }
        "copies" -> ordinary.filter { b -> b.id in candidateIds || layout.merged.any { b.id in it } }
        else -> if (currentShelf != null) layout.members(currentShelf, ordinary, library::info) else ordinary
    }
    val view = remember(browsing, mode, path, query, revision, AppLanguage.locale) { collectionView(browsing, library::info,
        if (currentShelf != null || section != "books") BrowseMode.ALL else mode,
        if (currentShelf != null || section != "books") emptyList() else path, query) }
    val groupMap = layout.copies(browsing, library::info).flatMap { group -> group.map { it.id to group } }.toMap()
    val representatives = view.books.filter { b ->
        val group = groupMap[b.id].orEmpty().filter { it in view.books }
        section == "copies" || section == "removed" || group.firstOrNull()?.id == b.id
    }
    val scrollKey = "organizer:$activeShelf:$section:${mode.name}:$path:$query"
    val saved = remember(scrollKey) { library.browseScroll(scrollKey) }
    val browsingList = key(scrollKey) { rememberLazyListState(saved.first, saved.second) }
    LaunchedEffect(browsingList) { snapshotFlow { browsingList.firstVisibleItemIndex to browsingList.firstVisibleItemScrollOffset }
        .collect { (i, o) -> library.saveBrowseScroll(scrollKey, i, o) } }
    LaunchedEffect(mode, path, navigationVersion) {
        if (lastBrowse != Triple(mode, path, navigationVersion)) { activeShelf = null; section = "books"; selected = emptySet() }
        lastBrowse = Triple(mode, path, navigationVersion)
    }
    BackHandler(newShelf || selected.isNotEmpty() || activeShelf != null || section != "books") {
        if (newShelf) { newShelf = false; keyboard?.hide() } else if (selected.isNotEmpty()) selected = emptySet() else { activeShelf = null; section = "books" }
    }
    val sort = activeShelf?.let { layout.shelfSort[it] } ?: "author"
    val ordered = layout.copy(pinned = layout.pinned + representatives.filter { book ->
        groupMap[book.id].orEmpty().any { it.id in layout.pinned }
    }.map { it.id }).ordered(if (currentShelf != null) orderBooksOnShelf(representatives, library::info, sort) else representatives,
        activeShelf ?: "${mode.name}:$path")
    val seriesDepth = if (currentShelf == null && section == "books" && mode == BrowseMode.SERIES) path.size else 0
    val sectionPaths = remember(ordered, revision, seriesDepth) { ordered.map { library.info(it).seriesPath.drop(seriesDepth) } }
    val activeRows = ShelfRows(ordered, sectionPaths, activeShelf)
    // Both temporary views use the normal title rows and leave the shelf's vertical and
    // horizontal positions alone. Select starts at the book, Move starts at the targets.
    val compactResults = shelfView && typingSearch && query.isNotBlank() && section == "books" && selected.isEmpty() && !newShelf
    val list = when {
        shelfView && selected.isNotEmpty() && section == "books" -> key(scrollKey) {
            val index = ordered.indexOfFirst { it.id == selectionAnchor }
            val first = if (index < 0) 0 else shelves.count { !it.hidden } * 2 + view.groups.size + index
            rememberLazyListState(first)
        }
        compactResults -> key(scrollKey) { rememberLazyListState() }
        else -> browsingList
    }
    val rootShelves = mode == BrowseMode.ALL && path.isEmpty() && activeShelf == null && section == "books" && selected.isEmpty() && !compactResults
    fun booksOnShelf(shelf: BookShelfRecord): List<Book> {
        val members = layout.members(shelf, ordinary, library::info).filter { book ->
            query.isBlank() || book in view.books
        }
        val grouped = layout.copies(members, library::info).mapNotNull { it.firstOrNull() }
        val pinned = layout.pinned + grouped.filter { book -> groupMap[book.id].orEmpty().any { it.id in layout.pinned } }.map { it.id }
        return layout.copy(pinned = pinned).ordered(orderBooksOnShelf(grouped, library::info,
            layout.shelfSort[shelf.id] ?: "author"), shelf.id)
    }
    val rootRows = remember(books, layout, revision, query, view.books) {
        shelves.filterNot { it.hidden }.associate { shelf ->
            val values = booksOnShelf(shelf)
            shelf.id to ShelfRows(values, values.map { library.info(it).seriesPath }, shelf.id)
        }
    }
    fun toggleSort(shelf: BookShelfRecord) {
        val next = if ((layout.shelfSort[shelf.id] ?: "author") == "author") "title" else "author"
        change(layout.copy(shelfSort = layout.shelfSort + (shelf.id to next), orders = layout.orders - shelf.id))
    }
    fun drop(source: String) {
        val target = bounds.entries.lastOrNull {
            (it.key.startsWith("book:") || it.key.startsWith("shelf:")) && it.key != source && it.value.contains(dragAt)
        }?.key ?: return
        if (source.startsWith("book:") && target.startsWith("shelf:")) {
            val bookId = rowDrags[source]?.book?.id ?: return
            val ids = if (selected.isNotEmpty()) selected else groupMap[bookId].orEmpty().map { it.id }.toSet().ifEmpty { setOf(bookId) }
            val shelf = shelves.firstOrNull { "shelf:${it.id}" == target } ?: return
            val base = if (layout.shelves.none { it.id == shelf.id }) layout.copy(shelves = layout.shelves + shelf) else layout
            if (change(base.assign(ids, shelf.id))) selected = emptySet()
        } else if (source.startsWith("book:") && target.startsWith("book:")) {
            val sourceRow = rowDrags[source] ?: return
            val targetRow = rowDrags[target] ?: return
            if (sourceRow.shelfId != targetRow.shelfId) return
            val orderKey = sourceRow.shelfId ?: "${mode.name}:$path"
            val ids = sourceRow.order.map { it.id }.toMutableList(); val id = sourceRow.book.id
            ids.remove(id); val index = ids.indexOf(targetRow.book.id); if (index >= 0) ids.add(index, id)
            change(layout.copy(orders = layout.orders + (orderKey to ids)))
        } else if (source.startsWith("shelf:") && target.startsWith("shelf:")) {
            val values = shelves.toMutableList(); val sourceShelf = values.firstOrNull { "shelf:${it.id}" == source } ?: return
            values.remove(sourceShelf); val index = values.indexOfFirst { "shelf:${it.id}" == target }
            if (index >= 0) { values.add(index, sourceShelf); change(layout.copy(shelves = values)) }
        }
    }
    fun reorder(id: String, direction: Int): Boolean {
        if (id.startsWith("shelf:")) {
            val values = shelves.toMutableList(); val from = values.indexOfFirst { "shelf:${it.id}" == id }
            val to = from + direction
            if (from < 0 || to !in values.indices) return false
            val item = values.removeAt(from); values.add(to, item)
            return change(layout.copy(shelves = values))
        }
        val row = rowDrags[id] ?: return false
        val values = row.order.map { it.id }.toMutableList(); val from = values.indexOf(row.book.id)
        val to = from + direction
        if (from < 0 || to !in values.indices) return false
        val item = values.removeAt(from); values.add(to, item)
        return change(layout.copy(orders = layout.orders + ((row.shelfId ?: "${mode.name}:$path") to values)))
    }
    fun Modifier.dragHandle(id: String, describe: Boolean = true): Modifier = onGloballyPositioned { bounds["handle:$id"] = it.boundsInRoot() }
        .semantics {
            if (describe) contentDescription = if (id.startsWith("shelf:")) "Drag to reorder shelf".ui() else "Drag to reorder book or move to a shelf".ui()
            customActions = listOf(CustomAccessibilityAction("Move earlier".ui()) { reorder(id, -1) },
                CustomAccessibilityAction("Move later".ui()) { reorder(id, 1) }) +
                if (id.startsWith("book:")) listOf(CustomAccessibilityAction("Select for moving to a shelf".ui()) {
                    val bookId = rowDrags[id]?.book?.id ?: return@CustomAccessibilityAction false
                    selected = groupMap[bookId].orEmpty().map { it.id }.toSet().ifEmpty { setOf(bookId) }; true
                }) else emptyList()
        }
        .pointerInput(id, selected, shelves, ordered) {
            detectDragGesturesAfterLongPress(onDragStart = { p ->
                dragging = id; dragAt = (bounds["handle:$id"]?.topLeft ?: Offset.Zero) + p
                haptics.play(androidView, Haptics.Kind.DETENT)
            }, onDragEnd = { drop(id); dragging = null }, onDragCancel = { dragging = null }, onDrag = { event, delta ->
                event.consume(); dragAt += delta
                val viewport = bounds["viewport"]
                if (viewport != null) {
                    val scroll = when { dragAt.y < viewport.top + 70 -> -18f; dragAt.y > viewport.bottom - 70 -> 18f; else -> 0f }
                    if (scroll != 0f) scope.launch { list.scrollBy(scroll) }
                }
            })
        }
    var notesBook by remember { mutableStateOf<Book?>(null) }
    notesBook?.let { BookNotesOverview(it) { notesBook=null } }
    fun groupIds(book: Book) = groupMap[book.id].orEmpty().map { it.id }.toSet().ifEmpty { setOf(book.id) }
    fun beginSelection(book: Book, showTargets: Boolean = false) {
        focus.clearFocus()
        keyboard?.hide()
        selectionAnchor = if (showTargets) null else book.id
        selected = groupIds(book)
    }
    /** What a long-press on a book offers; the same actions are custom accessibility actions on the shelf. */
    fun actionsFor(book: Book): List<BookAction> {
        val ids = groupIds(book)
        val read = ids.all { library.isRead(it) }
        val favourite = ids.all { it in layout.favourites }
        val pinned = ids.all { it in layout.pinned }
        return listOf(
            BookAction(if (read) "Mark as unread".ui() else "Mark as read".ui()) { ids.forEach { library.setRead(it, !read) }; readVersion++ },
            BookAction(if (favourite) "Remove from favourites".ui() else "Add to favourites".ui()) { change(layout.copy(favourites = toggle(ids, layout.favourites))) },
            BookAction(if (pinned) "Unpin".ui() else "Pin to the front".ui()) { change(layout.copy(pinned = toggle(ids, layout.pinned))) },
            BookAction("Book notes…".ui()) { notesBook=book },
            BookAction("Open in Blund".ui()) {
                if (!AudioModels.get(context).state.value.ready) {
                    context.startActivity(android.content.Intent(context, MainActivity::class.java)
                        .setAction("dev.kalle.leaf.OPEN_NARRATION").putExtra("reading_book", book.id))
                } else context.openBlund {
                    markFocused(book)
                    onOpen(library.readingBook(book))
                    Audiobook.get(context).playFromLibrary(context, library, book)
                }
            },
            BookAction("Select".ui()) { beginSelection(book) },
            BookAction("Move to a shelf…".ui()) { beginSelection(book, showTargets = true) },
            BookAction("Hide everywhere".ui()) { change(layout.copy(hidden = layout.hidden + ids)) })
    }
    /** The panel's pen: this book's own state first, then where it lives, then removal. */
    fun panelMenu(book: Book): List<List<BookAction>> {
        val ids = groupIds(book)
        val title = library.info(book).title
        val started = ids.any { library.place(it).started || library.isRead(it) }
        val organizing = actionsFor(book)
        return listOf(
            listOfNotNull(organizing.first(),
                BookAction("Reset progress…".ui()) { resetting = book }.takeIf { started },
                BookAction("Copy title".ui()) {
                    context.getSystemService(android.content.ClipboardManager::class.java)
                        ?.setPrimaryClip(android.content.ClipData.newPlainText("Book title".ui(), title))
                    // Android 13 and later confirm a copy on their own.
                    if (android.os.Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(context, "Title copied".ui(), android.widget.Toast.LENGTH_SHORT).show()
                }),
            organizing.drop(1),
            listOf(BookAction("Remove from Readwing".ui()) { change(layout.copy(removed = layout.removed + ids)) }))
    }
    // Requests from Settings: open a view of the collection or start a new shelf.
    LaunchedEffect(request) {
        when (request?.first) {
            "favourites" -> { activeShelf = null; selected = emptySet(); section = "favourites" }
            "copies" -> { activeShelf = null; selected = emptySet(); section = "copies" }
            "hidden" -> { activeShelf = null; selected = emptySet(); section = "hidden" }
            "removed" -> { activeShelf = null; selected = emptySet(); section = "removed" }
            "new-shelf" -> { newShelf = true; keyboard?.show() }
        }
    }
    val renderBook: @Composable (Int, ShelfRows) -> Unit = { index, rows ->
        val book = rows.books[index]
        val rowShelf = shelves.firstOrNull { it.id == rows.shelfId }
        if (rows.hasSeries && !compactResults) SeriesSectionHeading(rows.paths[index], rows.paths.getOrNull(index - 1))
        val group = if (section == "copies" || section == "removed") listOf(book) else groupMap[book.id].orEmpty()
        val ids = group.map { it.id }.toSet().ifEmpty { setOf(book.id) }
        val id = "book:${rows.shelfId ?: "view"}:${book.id}"
        rowDrags[id] = ShelfRowDrag(book, rows.shelfId, rows.books)
        DisposableEffect(id) { onDispose { bounds.remove(id); bounds.remove("handle:$id"); rowDrags.remove(id) } }
        Column(Modifier.fillMaxWidth().onGloballyPositioned { bounds[id] = it.boundsInRoot() }
            .background(if (ids.any { it in selected }) colors.primaryContainer else colors.background)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!compactResults) Icon(LeafIcons.Drag, null, Modifier.size(48.dp).dragHandle(id).padding(13.dp), tint = colors.onSurfaceVariant)
                if (selected.isNotEmpty()) Checkbox(ids.all { it in selected }, { selected = toggle(ids, selected) },
                    modifier = Modifier.size(48.dp).semantics { contentDescription = ui("Select @1", library.info(book).title) })
                Column(Modifier.weight(1f)) {
                    BookRow(book, library.place(book.id), library.info(book), showSeries = !rows.hasSeries && mode != BrowseMode.SERIES, showCover = false,
                        isRead = library.isRead(book.id),
                        titleLines = when { compactResults -> 2; shelfView && selected.isNotEmpty() -> 3; else -> null },
                        actionLabel = if (selected.isNotEmpty()) "${if (ids.all { it in selected }) "Deselect".ui() else "Select".ui()} ${library.info(book).title}" else null,
                        onOpen = { if (selected.isNotEmpty()) selected = toggle(ids, selected) else { markFocused(book); onOpen(library.readingBook(book)) } })
                    if (layout.pinned.any { it in ids } || layout.favourites.any { it in ids }) Text(
                        listOfNotNull("Pinned".ui().takeIf { layout.pinned.any { it in ids } }, "Favourite".ui().takeIf { layout.favourites.any { it in ids } }).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, color = colors.primary)
                }
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconAction(ui("Actions for @1", library.info(book).title), LeafIcons.More, { markFocused(book); menu = true })
                    DropdownMenu(menu, { menu = false }, shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp)) {
                        DropdownMenuItem({ Text("Book notes…".ui()) }, { menu=false; notesBook=book })
                        DropdownMenuItem({ Text("Select".ui()) }, {
                            menu = false
                            if (compactResults) beginSelection(book) else selected = toggle(ids, selected)
                        })
                        val read = ids.all { library.isRead(it) }
                        DropdownMenuItem({ Text(if (read) "Mark as unread".ui() else "Mark as read".ui()) }, { menu = false; ids.forEach { library.setRead(it, !read) }; readVersion++ })
                        DropdownMenuItem({ Text(if (ids.all { it in layout.pinned }) "Unpin".ui() else "Pin".ui()) }, { menu = false; change(layout.copy(pinned = toggle(ids, layout.pinned))) })
                        DropdownMenuItem({ Text(if (ids.all { it in layout.favourites }) "Unfavourite".ui() else "Favourite".ui()) }, { menu = false; change(layout.copy(favourites = toggle(ids, layout.favourites))) })
                        DropdownMenuItem({ Text(if (section == "hidden") "Unhide book".ui() else "Hide everywhere".ui()) }, {
                            menu = false
                            if (section == "hidden") change(layout.copy(hidden = layout.hidden - ids,
                                shelves = shelves.map { s -> if (s.hidden && layout.members(s, books, library::info).any { it.id in ids }) s.copy(hidden = false) else s }))
                            else change(layout.copy(hidden = layout.hidden + ids))
                        })
                        DropdownMenuItem({ Text(if (section == "removed") "Restore to Readwing".ui() else "Remove from Readwing".ui()) }, { menu = false
                            change(layout.copy(removed = if (section == "removed") layout.removed - ids else layout.removed + ids)) })
                        if (rowShelf != null && rowShelf.rule.isEmpty()) DropdownMenuItem({ Text("Remove from this shelf".ui()) }, {
                            menu = false; saveShelf(rowShelf.copy(members = rowShelf.members - ids)) })
                        if (layout.merged.any { g -> g.any { it in ids } }) DropdownMenuItem({ Text("Separate merged entries".ui()) }, {
                            menu = false; change(layout.copy(merged = layout.merged.filterNot { g -> g.any { it in ids } }, groupCopies = false)) })
                    }
                }
            }
            if (group.size > 1) {
                TextButton(shape = RoundedCornerShape(4.dp), onClick = { expanded = if (book.id in expanded) expanded - book.id else expanded + book.id }) {
                    Text("${group.size} ${if (layout.merged.any { g -> book.id in g }) "merged editions".ui() else "possible copies".ui()} · ${if (book.id in expanded) "Close".ui() else "Review".ui()}") }
                if (book.id in expanded) group.forEach { copy ->
                    Row(Modifier.padding(start = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { markFocused(copy); onOpen(library.readingBook(copy)) }.padding(vertical = 8.dp)) {
                            Text(copy.filename, style = MaterialTheme.typography.bodyMedium)
                            Text(copy.sourceFolder.ifBlank { copy.format.uppercase() }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        TextButton(shape = RoundedCornerShape(4.dp), onClick = { change(layout.copy(removed = layout.removed + copy.id)) }) { Text("Remove".ui()) }
                    }
                }
            } else if (section == "copies" || section == "removed") Text(book.filename,
                Modifier.padding(start = if (selected.isEmpty()) 52.dp else 100.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            HorizontalDivider(color = colors.outlineVariant)
        }
    }
    val renderShelf: @Composable (BookShelfRecord) -> Unit = { shelf ->
        val id = "shelf:${shelf.id}"
        DisposableEffect(id) { onDispose { bounds.remove(id); bounds.remove("handle:$id") } }
        Row(Modifier.fillMaxWidth().onGloballyPositioned { bounds[id] = it.boundsInRoot() }
            .background(if (dragging != null && bounds[id]?.contains(dragAt) == true) colors.primaryContainer else colors.background),
            verticalAlignment = Alignment.CenterVertically) {
            // The name is the handle: tap to open the shelf, long-press and drag to move it.
            Column(Modifier.weight(1f).dragHandle(id, describe = false).clickable(onClickLabel = ui("Open @1", shelf.displayName)) { chooseShelf(shelf) }
                .padding(start = 4.dp, top = 18.dp, bottom = 10.dp)) {
                Text(shelf.displayName, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() })
                if (!shelf.folder) Text("Tag".ui(), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            if (selected.isNotEmpty()) Text(if (shelf.folder) "Move here".ui() else "Tag here".ui(), style = MaterialTheme.typography.labelMedium,
                color = colors.primary, modifier = Modifier.clickable { chooseShelf(shelf) }.padding(12.dp))
        }
    }
    Column(modifier) {
        if (selected.isEmpty() && !newShelf && inContext) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconAction("Back to all books".ui(), LeafIcons.Back, { activeShelf = null; section = "books" })
                if (currentShelf != null) BasicTextField(currentShelf.displayName, { saveShelf(currentShelf.copy(name = it)) },
                    modifier = Modifier.weight(1f).semantics { contentDescription = "Shelf name".ui() }, maxLines = 2,
                    textStyle = MaterialTheme.typography.titleLarge.copy(color = colors.onSurface),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }))
                else Text(when (section) {
                    "favourites" -> "Favourites".ui(); "copies" -> "Duplicates".ui(); "hidden" -> "Hidden books".ui(); else -> "Removed from Readwing".ui()
                }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (currentShelf != null) {
                    TextButton(shape = RoundedCornerShape(4.dp), onClick = { toggleSort(currentShelf) }) { Text(if (sort == "author") "Author".ui() else "Title".ui()) }
                    var shelfMenu by remember { mutableStateOf(false) }
                    Box {
                        IconAction(ui("Actions for shelf @1", currentShelf.displayName), LeafIcons.More, { shelfMenu = true })
                        DropdownMenu(shelfMenu, { shelfMenu = false }, shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp)) {
                            DropdownMenuItem({ Text("Hide everywhere".ui()) }, { shelfMenu = false; saveShelf(currentShelf.copy(hidden = true)) })
                            if (currentShelf.rule != "category") DropdownMenuItem({ Text(if (currentShelf.folder) "Convert to tag".ui() else "Convert to folder".ui()) }, {
                                shelfMenu = false
                                val ids = layout.members(currentShelf, books, library::info).map { it.id }.toSet()
                                val converted = currentShelf.copy(folder = !currentShelf.folder, rule = "", value = "", members = ids.toList())
                                val base = layout.copy(shelves = shelves.map { if (it.id == converted.id) converted else it })
                                change(if (converted.folder) base.assign(ids, converted.id) else base)
                            })
                        }
                    }
                }
            }
        }
        if (newShelf) Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            OutlinedTextField(shelfName, { shelfName = it; library.shelfDraft = it }, label = { Text("Shelf name".ui()) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(shelfFocus), shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { createShelf() }))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.Center) {
                TextButton(shape = RoundedCornerShape(4.dp), onClick = { folder = !folder }) { Text(if (folder) "Folder · one home".ui() else "Tag · can overlap".ui()) }
                Row {
                    TextButton(shape = RoundedCornerShape(4.dp), onClick = { newShelf = false; keyboard?.hide() }) { Text("Done".ui()) }
                    TextButton(shape = RoundedCornerShape(4.dp), onClick = { createShelf() }, enabled = shelfName.isNotBlank()) { Text("Create".ui()) }
                }
            }
        }
        if (selected.isEmpty() && library.shelves.canUndo) beforeChange?.let { before ->
            val result = remember(before, layout, books, revision, AppLanguage.locale) {
                layout.changeSummary(before) { id -> books.firstOrNull { it.id == id }?.let { library.info(it).title } }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(result, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                TextButton(shape = RoundedCornerShape(4.dp), onClick = {
                    try {
                        library.shelves.undo()
                        layout = library.shelves.layout
                        if (layout.shelves.none { it.id == activeShelf }) activeShelf = null
                        message = null
                        beforeChange = null
                    }
                    catch (e: Exception) { message = e.message }
                }) { Text("Undo".ui()) }
            }
        }
        if (selected.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(ui("@1 selected", selected.size), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                if (!newShelf) TextButton(shape = RoundedCornerShape(4.dp), onClick = { newShelf = true; keyboard?.show() }) { Text("+ Shelf".ui()) }
                var selectionMenu by remember { mutableStateOf(false) }
                Box {
                    IconAction("Actions for selected books".ui(), LeafIcons.More, { selectionMenu = true })
                    DropdownMenu(selectionMenu, { selectionMenu = false }, shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp)) {
                        val targets = books.filter { it.id in selected }
                        val read = targets.isNotEmpty() && targets.all { library.isRead(it.id) }
                        DropdownMenuItem({ Text((if (read) "Mark as unread".ui() else "Mark as read".ui()) +
                            if (targets.size == 1) ": ${library.info(targets.first()).title}" else ui(" · @1 books", targets.size)) }, {
                            selectionMenu = false; targets.forEach { library.setRead(it.id, !read) }; readVersion++ })
                        DropdownMenuItem({ Text(if (selected.all { it in layout.pinned }) "Unpin".ui() else "Pin".ui()) }, {
                            selectionMenu = false; if (change(layout.copy(pinned = toggle(selected, layout.pinned)))) selected = emptySet() })
                        DropdownMenuItem({ Text(if (selected.all { it in layout.favourites }) "Unfavourite".ui() else "Favourite".ui()) }, {
                            selectionMenu = false; if (change(layout.copy(favourites = toggle(selected, layout.favourites)))) selected = emptySet() })
                        DropdownMenuItem({ Text("Hide".ui()) }, {
                            selectionMenu = false; if (change(layout.copy(hidden = layout.hidden + selected))) selected = emptySet() })
                        DropdownMenuItem({ Text("Remove from Readwing".ui()) }, {
                            selectionMenu = false; if (change(layout.copy(removed = layout.removed + selected))) selected = emptySet() })
                        if (selected.size > 1) DropdownMenuItem({ Text("Merge entries".ui()) }, {
                            selectionMenu = false; if (change(layout.merge(selected))) selected = emptySet() })
                        DropdownMenuItem({ Text("Select all here".ui()) }, { selectionMenu = false; selected = view.books.map { it.id }.toSet() })
                    }
                }
                TextButton(shape = RoundedCornerShape(4.dp), onClick = { selected = emptySet() }) { Text("Done".ui()) }
            }
            Text("Tap a folder to move, or a tag to add selected books.".ui(),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (section == "copies") Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(layout.groupCopies, { change(layout.copy(groupCopies = it)) })
            Text("Group matching title + author".ui(), style = MaterialTheme.typography.bodyMedium)
        }
        if (message != null) Text(message!!.messageText(), color = colors.error, modifier = Modifier.padding(vertical = 8.dp))
        if (dragging != null) Text("Drop on a shelf to move, or on a book to reorder.".ui(), color = colors.primary,
            style = MaterialTheme.typography.bodySmall)
        val showCurrent = shelfView && selected.isEmpty() && !newShelf && section == "books" && (rootShelves || compactResults || ordered.isNotEmpty())
        val differences = remember(showCurrent, rootShelves, rootRows, ordered, revision) {
            if (!showCurrent) emptyMap() else {
                val displayed = if (rootShelves) rootRows.values.flatMap { it.books } else ordered
                titleDifferences(displayed.map { library.info(it).title })
            }
        }
        if (showCurrent) CurrentBookPanel(currentBook, ordinary,
            fallback = if (rootShelves) shelves.firstNotNullOfOrNull { rootRows[it.id]?.books?.firstOrNull() } else ordered.firstOrNull(),
            library = library, revision = revision + readVersion + layout.hashCode(), menu = ::panelMenu, compact = typingSearch, differences = differences,
            onOpen = { book -> markFocused(book); onOpen(library.readingBook(book)) })
        resetting?.let { book ->
            AlertDialog(onDismissRequest = { resetting = null },
                title = { Text("Reset progress?".ui()) },
                text = { Text(ui("@1 goes back to the first page and is marked unread.", library.info(book).title)) },
                confirmButton = { TextButton(onClick = { groupIds(book).forEach(library::resetProgress); readVersion++; resetting = null }) { Text("Reset".ui()) } },
                dismissButton = { TextButton(onClick = { resetting = null }) { Text("Cancel".ui()) } },
                containerColor = colors.surfaceContainerLow)
        }
        LazyColumn(state = list, modifier = Modifier.weight(1f).onGloballyPositioned { bounds["viewport"] = it.boundsInRoot() },
            contentPadding = PaddingValues(bottom = 24.dp)) {
            if (rootShelves || selected.isNotEmpty()) {
                shelves.filter { shelf ->
                    !shelf.hidden && (!rootShelves || !shelfView || rootRows.getValue(shelf.id).books.isNotEmpty())
                }.forEach { shelf ->
                    item("shelf:${shelf.id}") { renderShelf(shelf) }
                    if (rootShelves) {
                        val rows = rootRows.getValue(shelf.id)
                        if (rows.books.isNotEmpty() && shelfView) item("spines:${shelf.id}") {
                            BookShelf(rows.books, library, "$scrollKey:${shelf.id}", revision + readVersion + layout.hashCode(), haptics,
                                onOpen = { onOpen(library.readingBook(it)) }, differences = differences,
                                onFocused = ::markFocused, actions = ::actionsFor, showDetails = false, onBrowse = ::browsed)
                        } else if (rows.books.isNotEmpty()) itemsIndexed(rows.books, key = { _, book -> "book:${shelf.id}:${book.id}" }) { index, _ -> renderBook(index, rows) }
                        item("shelf-end:${shelf.id}") {
                            if (rows.books.isNotEmpty()) Spacer(Modifier.height(16.dp))
                            // On shelves the wood does the separating; list rows still get a rule.
                            if (!shelfView) HorizontalDivider(color = colors.outlineVariant)
                        }
                    } else item("shelf-target-end:${shelf.id}") { HorizontalDivider(color = colors.outlineVariant) }
                }
            }
            items(view.groups, key = { "group:${it.name}" }) { group ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clickable { navigate(mode, path + group.name) }.padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(group.label, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        MiniShelf(group.sample, Modifier.width(64.dp))
                    }
                    IconAction(ui("Hide @1 everywhere", group.name), LeafIcons.Eye, {
                        val rule = when (mode) { BrowseMode.SERIES -> "series"; BrowseMode.GENRES -> "genre"; BrowseMode.AUTHORS -> "author"; else -> "" }
                        saveShelf(BookShelfRecord("excluded:$rule:${group.name}", group.name, false, hidden = true, rule = rule, value = group.name))
                    })
                }
                HorizontalDivider(color = colors.outlineVariant)
            }
            if (!rootShelves && ordered.isEmpty() && view.groups.isEmpty()) item {
                Text(when {
                    section != "copies" -> "No books here.".ui()
                    query.isBlank() -> "No matching copies found.".ui()
                    else -> ui("No matching copies for “@1”.", query.trim())
                }, Modifier.padding(vertical = 24.dp), color = colors.onSurfaceVariant)
            }
            if (!rootShelves && shelfView && !compactResults && ordered.isNotEmpty() && selected.isEmpty() && section == "books") item("spines") {
                BookShelf(ordered, library, scrollKey, revision + readVersion + layout.hashCode(), haptics, onOpen = { onOpen(library.readingBook(it)) },
                    onFocused = ::markFocused, actions = ::actionsFor, seriesDepth = seriesDepth, showDetails = false, onBrowse = ::browsed, differences = differences)
            }
            if (!rootShelves && (!shelfView || compactResults || selected.isNotEmpty() || section != "books")) {
                itemsIndexed(ordered, key = { _, book -> "book:${activeShelf ?: "view"}:${book.id}" }) { index, _ ->
                    renderBook(index, activeRows)
                }
            }
            if (activeShelf == null) {
                items(shelves.filter { it.hidden }, key = { "hidden:${it.id}" }) { shelf ->
                    Row(Modifier.fillMaxWidth().alpha(.5f), verticalAlignment = Alignment.CenterVertically) {
                        Text(shelf.displayName, Modifier.weight(1f).padding(vertical = 16.dp), style = MaterialTheme.typography.titleLarge,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        IconAction(ui("Show @1 everywhere", shelf.displayName), LeafIcons.EyeOff, { saveShelf(shelf.copy(hidden = false)) })
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                }
                item("hidden-books") { Row {
                    TextButton(shape = RoundedCornerShape(4.dp), onClick = { section = if (section == "hidden") "books" else "hidden" }) { Text(if (section == "hidden") "All books".ui() else "Hidden books".ui()) }
                    if (layout.removed.isNotEmpty()) TextButton(shape = RoundedCornerShape(4.dp), onClick = { section = if (section == "removed") "books" else "removed" }) { Text(if (section == "removed") "All books".ui() else "Removed from Readwing".ui()) }
                } }
            }
        }
    }
}

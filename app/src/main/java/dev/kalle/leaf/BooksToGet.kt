package dev.kalle.leaf

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.util.UUID
import kotlin.math.abs

internal data class ReadingWish(val id: String = UUID.randomUUID().toString(), val text: String = "", val checked: Boolean = false)

private data class WishSlot(val id: String, val after: Boolean)
private class WishDrag {
    var source by mutableStateOf<String?>(null)
    var fingerY by mutableFloatStateOf(0f)
    var slot by mutableStateOf<WishSlot?>(null)
    val rows = mutableMapOf<String, Rect>()
    var origin = Offset.Zero
    fun target() {
        val nearest = rows.entries.minByOrNull { abs(fingerY - it.value.center.y) } ?: return
        slot = WishSlot(nearest.key, fingerY >= nearest.value.center.y)
    }
    fun clear() { source = null; slot = null }
}

/** Sir Knotes' direct row editing and handle/drop interaction, inside the settings scroll surface. */
@Composable
internal fun BooksToGet(library: Library, scroll: ScrollState, viewport: Rect) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val link = remember(library) { library.bookListLink }
    val linked by link.state.collectAsState()
    var items by remember { mutableStateOf(library.booksToGet.ifEmpty { listOf(ReadingWish()) }) }
    var focusItem by remember { mutableStateOf<String?>(null) }
    var removed by remember { mutableStateOf<Pair<ReadingWish, Int>?>(null) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val drag = remember { WishDrag() }
    val colors = MaterialTheme.colorScheme
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(link, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) link.refresh() }
        lifecycle.addObserver(observer); link.refresh()
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(linked.items) {
        val next = linked.items.toMutableList()
        // Blank input rows are local drafts. Remote refreshes keep their identity and insertion point.
        items.forEachIndexed { index, draft ->
            if (draft.text.isBlank() && next.none { it.id == draft.id }) {
                val anchor = items.take(index).lastOrNull { previous -> next.any { it.id == previous.id } }
                next.add(if (anchor == null) 0 else next.indexOfFirst { it.id == anchor.id } + 1, draft)
            }
        }
        items = next.ifEmpty { listOf(ReadingWish()) }
    }
    fun update(next: List<ReadingWish>) {
        val before = items
        items = next
        link.edit(before, next)
    }
    fun add(after: String? = null) {
        val current = items.firstOrNull { it.id == after }
        if (current != null && current.text.isBlank()) {
            focus.clearFocus(); keyboard?.hide()
            update(items.filter { it.text.isNotBlank() }.ifEmpty { listOf(ReadingWish()) })
            return
        }
        val index = if (after == null) items.size else items.indexOfFirst { it.id == after } + 1
        val existing = items.getOrNull(index)?.takeIf { it.text.isBlank() }
            ?: items.lastOrNull()?.takeIf { after == null && it.text.isBlank() }
        if (existing != null) { focusItem = existing.id; return }
        val row = ReadingWish()
        update(items.toMutableList().apply { add(index, row) }); focusItem = row.id
    }
    fun move(id: String, slot: WishSlot) {
        val row = items.find { it.id == id } ?: return
        if (slot.id == id) return
        val next = (items - row).toMutableList()
        val target = next.indexOfFirst { it.id == slot.id }
        if (target < 0) return
        next.add(target + if (slot.after) 1 else 0, row)
        update(next)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) {
        if (expanded) {
            focus.clearFocus(); keyboard?.hide()
            update(items.filter { it.text.isNotBlank() }.ifEmpty { listOf(ReadingWish()) })
        }
        expanded = !expanded
    }.semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
        verticalAlignment = Alignment.CenterVertically) {
        Icon(LeafIcons.Checklist, null, Modifier.size(22.dp), tint = colors.primary)
        Text("Books to get", Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
        Icon(if (expanded) LeafIcons.Collapse else LeafIcons.Expand, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
    }
    if (!expanded) return
    val currentViewport by rememberUpdatedState(viewport)
    val currentItems by rememberUpdatedState(items)
    val onMove by rememberUpdatedState(::move)
    LaunchedEffect(drag.source) {
        if (drag.source == null) return@LaunchedEffect
        var previous = withFrameMillis { it }
        while (true) {
            val frame = withFrameMillis { it }
            val bounds = currentViewport
            val edge = (bounds.height * .14f).coerceAtLeast(1f)
            val strength = when {
                drag.fingerY < bounds.top + edge -> -((bounds.top + edge - drag.fingerY) / edge).coerceIn(0f, 1f)
                drag.fingerY > bounds.bottom - edge -> ((drag.fingerY - bounds.bottom + edge) / edge).coerceIn(0f, 1f)
                else -> 0f
            }
            if (strength != 0f && scroll.scrollBy(strength * bounds.height * (frame - previous).coerceIn(0, 32) / 1000f) != 0f)
                drag.target()
            previous = frame
        }
    }
    Column(Modifier.fillMaxWidth().onGloballyPositioned { drag.origin = it.boundsInRoot().topLeft }
        .pointerInput(drag) {
            val handleEnd = 40.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (down.position.x > handleEnd) return@awaitEachGesture
                val point = down.position + drag.origin
                val source = currentItems.firstOrNull { drag.rows[it.id]?.contains(point) == true } ?: return@awaitEachGesture
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pointer = event.changes.find { it.id == down.id } ?: break
                        if (pointer.isConsumed || event.changes.count { it.pressed } > 1) break
                        if (!pointer.pressed) {
                            if (drag.source != null) {
                                drag.slot?.let { onMove(source.id, it) }; pointer.consume()
                            }
                            break
                        }
                        if (drag.source == null && abs(pointer.position.y - down.position.y) >= viewConfiguration.touchSlop)
                            drag.source = source.id
                        if (drag.source != null) {
                            drag.fingerY = pointer.position.y + drag.origin.y; drag.target(); pointer.consume()
                        }
                    }
                } finally { drag.clear() }
            }
        }) {
        items.forEachIndexed { index, item ->
            key(item.id) {
                DisposableEffect(item.id) { onDispose { drag.rows.remove(item.id) } }
                val marker = drag.slot?.takeIf { it.id == item.id && drag.source != item.id }
                Box(Modifier.onGloballyPositioned { drag.rows[item.id] = it.boundsInRoot() }) {
                    WishRow(item, focusItem == item.id, { focusItem = null }, drag.source == item.id,
                        edit = { text -> update(items.map { if (it.id == item.id) it.copy(text = text) else it }) },
                        toggle = { update(items.map { if (it.id == item.id) it.copy(checked = !it.checked) else it }) },
                        add = { add(item.id) },
                        remove = {
                            removed = item to index
                            update((items - item).ifEmpty { listOf(ReadingWish()) })
                            focusItem = items.getOrNull(index.coerceAtMost(items.lastIndex))?.id
                        },
                        up = items.getOrNull(index - 1)?.let { { move(item.id, WishSlot(it.id, false)) } },
                        down = items.getOrNull(index + 1)?.let { { move(item.id, WishSlot(it.id, true)) } })
                    if (marker != null) HorizontalDivider(Modifier.align(if (marker.after) Alignment.BottomCenter else Alignment.TopCenter),
                        thickness = 2.dp, color = colors.primary)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconAction("Add book", LeafIcons.Plus, { add() }, tint = colors.primary)
            removed?.let { (row, index) ->
                TextButton(onClick = {
                    update(items.toMutableList().apply { add(index.coerceAtMost(size), row) })
                    removed = null; focusItem = row.id
                }) { Text("Undo delete") }
            }
        }
        linked.error?.let { problem ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(problem, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.error)
                TextButton(onClick = link::refresh) { Text("Retry") }
            }
        }
    }
}

@Composable
private fun WishRow(item: ReadingWish, takeFocus: Boolean, focused: () -> Unit, dragging: Boolean,
    edit: (String) -> Unit, toggle: () -> Unit, add: () -> Unit, remove: () -> Unit,
    up: (() -> Unit)?, down: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val requester = remember { FocusRequester() }
    val bring = remember { BringIntoViewRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var active by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue(item.text, TextRange(item.text.length))) }
    if (field.text != item.text) field = TextFieldValue(item.text, TextRange(item.text.length))
    var caret by remember { mutableStateOf<Rect?>(null) }
    LaunchedEffect(takeFocus) {
        if (takeFocus) { requester.requestFocus(); keyboard?.show(); focused() }
    }
    val imeBottom = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)
    LaunchedEffect(active, imeBottom, field.selection, field.text, caret) {
        if (active) {
            delay(60)
            caret?.let { bring.bringIntoView(Rect(it.left, it.top - 12f, it.right + 12f, it.bottom + 24f)) }
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).alpha(if (dragging) .4f else 1f)
        .drawBehind { drawLine(colors.outlineVariant, Offset(0f, size.height), Offset(size.width, size.height), .6.dp.toPx()) },
        verticalAlignment = Alignment.CenterVertically) {
        Box {
            Box(Modifier.size(40.dp, 48.dp).clickable { menu = true }.semantics {
                contentDescription = "Reorder ${item.text.ifBlank { "book" }}"
                customActions = buildList {
                    if (up != null) add(CustomAccessibilityAction("Move up") { up(); true })
                    if (down != null) add(CustomAccessibilityAction("Move down") { down(); true })
                }
            }, contentAlignment = Alignment.Center) {
                Icon(LeafIcons.Drag, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            }
            DropdownMenu(menu, { menu = false }) {
                if (up != null) DropdownMenuItem({ Text("Move up") }, { menu = false; up() })
                if (down != null) DropdownMenuItem({ Text("Move down") }, { menu = false; down() })
                DropdownMenuItem({ Text("Delete") }, { menu = false; remove() })
            }
        }
        Checkbox(item.checked, onCheckedChange = { toggle() }, enabled = item.text.isNotBlank(),
            modifier = Modifier.size(40.dp, 48.dp).semantics { contentDescription = "Got ${item.text.ifBlank { "book" }}" })
        BasicTextField(field, { next ->
            field = next.copy(text = next.text.replace('\n', ' ')); edit(field.text)
        }, Modifier.weight(1f).focusRequester(requester)
            .onFocusChanged { active = it.isFocused }
            .onPreviewKeyEvent { event ->
                when {
                    event.key == Key.Enter || event.key == Key.NumPadEnter -> {
                        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) add()
                        true
                    }
                    event.key == Key.Backspace && item.text.isEmpty() -> {
                        if (event.type == KeyEventType.KeyDown) remove()
                        true
                    }
                    else -> false
                }
            }.semantics { contentDescription = "Book title" }.padding(vertical = 12.dp).bringIntoViewRequester(bring),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = if (item.checked) colors.onSurfaceVariant else colors.onSurface,
                textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { add() }),
            onTextLayout = { caret = it.getCursorRect(field.selection.end.coerceIn(0, it.layoutInput.text.length)) },
            decorationBox = { inner -> Box { if (item.text.isEmpty()) Text("Book title", color = colors.onSurfaceVariant); inner() } })
        Box(Modifier.size(48.dp)) {
            if (active) IconAction("Delete book", LeafIcons.Close, remove, tint = colors.onSurfaceVariant)
        }
    }
}

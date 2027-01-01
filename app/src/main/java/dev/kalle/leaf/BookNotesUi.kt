package dev.kalle.leaf

import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
internal fun BookNotesRefresh(link: BookNotesLink) {
    val owner=LocalLifecycleOwner.current
    DisposableEffect(link,owner) {
        val observer=LifecycleEventObserver { _,event -> if(event==Lifecycle.Event.ON_RESUME) link.refresh() }
        owner.lifecycle.addObserver(observer); link.refresh()
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

@Composable
internal fun BookNotesConnection(link: BookNotesLink, state: BookNotesState) {
    state.recoveryNotice?.let { message ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(message.messageText(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = link::dismissRecoveryNotice) { Text("Dismiss".ui()) }
        }
    }
    state.error?.let { message ->
        var expanded by remember(link, state.localOnly) { mutableStateOf(false) }
        if (state.localOnly) {
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
                .semantics { stateDescription = if (expanded) "Expanded".ui() else "Collapsed".ui() }
                .heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (state.entries.isEmpty()) "On this device".ui() else "Saved here".ui(),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(if (expanded) LeafIcons.Collapse else LeafIcons.Expand, null, Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!state.localOnly || expanded) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(message.messageText(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                color = if (state.localOnly) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            TextButton(onClick = link::retry) { Text("Retry".ui()) }
        }
    }
}

/** The same direct row editing used by Books to get, without detached form chrome. */
@Composable
private fun CommentField(value: String, change: (String, String) -> Unit, label: String,
    modifier: Modifier = Modifier, minLines: Int = 1,
    initialSelection: TextRange = TextRange.Zero, onSelection: (TextRange) -> Unit = {}) {
    var field by remember { mutableStateOf(TextFieldValue(value, initialSelection)) }
    if (field.text != value) field = TextFieldValue(value, TextRange(field.selection.start.coerceAtMost(value.length), field.selection.end.coerceAtMost(value.length)))
    val bring = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var active by remember { mutableStateOf(false) }
    BasicTextField(field, {
        val before = field.text
        field = it
        onSelection(it.selection)
        change(before,it.text)
    }, modifier.fillMaxWidth()
        .bringIntoViewRequester(bring).onFocusChanged { active=it.isFocused }.padding(vertical = 8.dp).semantics { contentDescription = label },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary), minLines = minLines,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        onTextLayout = { layout ->
            val rect = layout.getCursorRect(field.selection.end.coerceIn(0, value.length))
            if(active) scope.launch { delay(50); bring.bringIntoView(Rect(rect.left, rect.top - 8f, rect.right + 8f, rect.bottom + 20f)) }
        }, decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text("Your thought…".ui(), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                inner()
            }
        })
}

@Composable
internal fun BookNotesPanel(link: BookNotesLink, state: BookNotesState,
    jump: ((BookNotesWire.Passage) -> Unit)? = null, showHeader: Boolean = true) {
    BookNotesConnection(link, state)
    if (showHeader) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(state.title.ifBlank { "Book notes".ui() }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        IconAction("Open book note in Sir Knote".ui(), LeafIcons.Note, { link.open() })
    }
    val candidates = state.candidates
    if (candidates != null) {
        var query by remember { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextField(query, { query = it }, placeholder = { Text("Find a note".ui()) }, singleLine = true,
                modifier = Modifier.weight(1f).focusRequester(focus))
            IconAction("Close note selection".ui(), LeafIcons.Close, link::clearCandidates)
        }
        val matching = candidates.filter { it.second.contains(query, true) }
        if (matching.isEmpty()) Text(if (candidates.isEmpty()) "No available notes in Sir Knote".ui() else "No matching notes".ui(),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp))
        matching.forEach { (id, title) ->
            Row(Modifier.fillMaxWidth().clickable { link.link(id) }.semantics { contentDescription = ui("Link note @1", title) }
                .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(id == state.noteId, onClick = null)
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            }
        }
        return
    }
    if (state.entries.isEmpty()) Text("Hold text in the book, then choose Comment.".ui(),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 12.dp))
    state.entries.forEach { entry ->
        key(entry.id) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                entry.passage?.let { passage ->
                    Column(Modifier.widthIn(min = 60.dp).then(if (jump != null) Modifier.clickable(onClickLabel = "Read this passage".ui()) {
                        jump(passage)
                    } else Modifier).padding(horizontal = 6.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text((passage.pageNumber?.toString() ?: "…"), style = MaterialTheme.typography.titleLarge)
                        Text("%.1f%%".format(AppLanguage.locale, passage.percent), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Column(Modifier.weight(1f)) {
                    entry.passage?.let {
                        Text("“${it.quote}”", fontStyle = FontStyle.Italic, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    CommentHistoryActions(entry, link)
                    CommentField(entry.text, { before, after -> link.editText(entry.id, before, after) }, "Book comment".ui())
                }
            }
        }
    }
    TextButton(onClick = link::candidates) { Text("Link an existing Sir Knote note…".ui()) }
}

/** A passage's comment stays beside the reading page, and every keystroke is retained. */
@Composable
internal fun PassageComment(entry: BookNotesWire.Entry, link: BookNotesLink, state: BookNotesState, focus: Boolean,
    initialSelection: TextRange, onSelection: (TextRange) -> Unit,
    onDelete: ((BookNotesWire.Entry) -> Unit)? = null, close: () -> Unit) {
    val requester=remember(entry.id) { FocusRequester() }
    var options by remember(entry.id) { mutableStateOf(false) }
    val keyboard=LocalSoftwareKeyboardController.current
    LaunchedEffect(entry.id) { if(focus) { requester.requestFocus(); keyboard?.show() } }
    Column(Modifier.fillMaxWidth().heightIn(max=310.dp).padding(horizontal=12.dp, vertical=8.dp)) {
        Column(Modifier.weight(1f, fill=false).verticalScroll(rememberScrollState())) {
            BookNotesConnection(link,state)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top) {
                IconAction("Open book note in Sir Knote".ui(),LeafIcons.Note,{ link.open(entry.id) })
                Column(Modifier.weight(1f)) {
                    entry.passage?.let {
                        Text("${it.pageNumber?.toString() ?: "…"}  ·  ${"%.1f%%".format(AppLanguage.locale,it.percent)}",style=MaterialTheme.typography.labelMedium,
                            color=MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("“${it.quote}”",fontStyle=FontStyle.Italic,style=MaterialTheme.typography.bodySmall,
                            color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(top=4.dp))
                    }
                }
            }
            CommentField(entry.text,{ before, after -> link.editText(entry.id, before, after) },"Passage comment".ui(),
                modifier=Modifier.fillMaxWidth().focusRequester(requester),minLines=2,
                initialSelection=initialSelection,onSelection=onSelection)
        }
        // Keep Close anchored above the keyboard even when history appears or the text scrolls.
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom) {
            Box(Modifier.weight(1f)) { CommentHistoryActions(entry, link, Arrangement.Start) }
            Box {
                IconAction("Comment options".ui(), LeafIcons.More, { options = true })
                DropdownMenu(options, { options = false }) {
                    DropdownMenuItem(text = { Text("Delete comment".ui()) }, onClick = {
                        options = false
                        if (onDelete != null) onDelete(entry) else { link.remove(entry.id); close() }
                    })
                }
            }
            IconAction("Close comment".ui(),LeafIcons.Close,close)
        }
    }
}

@Composable
internal fun BookNotesOverview(book: Book, dismiss: () -> Unit) {
    val context=LocalContext.current
    val link=remember(book.id) { BookNotesLink.get(context,book) }
    val state by link.state.collectAsState()
    BookNotesRefresh(link)
    androidx.compose.ui.window.Dialog(onDismissRequest=dismiss) {
        Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().heightIn(max=620.dp).verticalScroll(rememberScrollState()).padding(18.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(book.title,Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    IconAction("Open book note in Sir Knote".ui(),LeafIcons.Note,{ link.open() })
                    IconAction("Close book notes".ui(),LeafIcons.Close,dismiss)
                }
                if(state.title.isNotBlank() && state.title!=book.title) Text(state.title,
                    style=MaterialTheme.typography.titleMedium,modifier=Modifier.padding(vertical=8.dp))
                BookNotesPanel(link,state,showHeader=false)
            }
        }
    }
}

@Composable
private fun CommentHistoryActions(entry: BookNotesWire.Entry, link: BookNotesLink, alignment: Arrangement.Horizontal = Arrangement.End) {
    val undo=link.canUndo(entry.id); val redo=link.canRedo(entry.id)
    if(undo || redo) FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=alignment) {
        if(undo) TextButton(onClick={ link.undoText(entry.id) }) { Text("Undo".ui()) }
        if(redo) TextButton(onClick={ link.redoText(entry.id) }) { Text("Redo".ui()) }
    }
}

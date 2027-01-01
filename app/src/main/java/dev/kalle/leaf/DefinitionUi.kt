package dev.kalle.leaf

import android.net.Uri
import androidx.core.net.toUri
import android.provider.DocumentsContract
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.*

/** Kept in the reader, opposite the selection. Dismissing never moves the reading surface. */
@Composable
internal fun DefinitionOverlay(term: String, above: Boolean, dismiss: () -> Unit) {
    BackHandler(onBack = dismiss)
    val context = LocalContext.current
    var unavailable by remember(term) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { dismiss() } }.padding(12.dp),
        contentAlignment = if (above) Alignment.TopCenter else Alignment.BottomCenter) {
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
            shadowElevation = 8.dp, modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth()
                .heightIn(max = maxOf(240.dp, maxHeight * .67f)).pointerInput(Unit) { detectTapGestures {} }) {
            Column(Modifier.padding(start = 18.dp, end = 12.dp, top = 6.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(term, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { unavailable = !context.searchWord(term) }) { Text("Search".ui()) }
                    IconAction("Close definition".ui(), LeafIcons.Close, dismiss)
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(end = 6.dp)) {
                    if (unavailable) Text("No web search app available.".ui(), color = MaterialTheme.colorScheme.error)
                    key(term) { GemmaControls(term) }
                }
            }
        }
    }
}

@Composable
internal fun DefinitionSettings() {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { expanded = !expanded }
        .semantics { stateDescription = if (expanded) "Expanded".ui() else "Collapsed".ui() },
        verticalAlignment = Alignment.CenterVertically) {
        Text("Gemma definitions".ui(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Icon(if (expanded) LeafIcons.Collapse else LeafIcons.Expand, null, Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (expanded) GemmaControls()
}

private class DefinitionSession(val store: GemmaStore, private val scope: CoroutineScope) {
    var library by mutableStateOf(store.restore())
        private set
    var failure by mutableStateOf<GemmaProblem?>(null)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var answer by mutableStateOf<String?>(null)
        private set
    var progress by mutableStateOf<Float?>(null)
        private set
    private var job: Job? = null

    fun cancel() { job?.cancel() }

    fun save(next: GemmaLibrary) {
        store.save(next)
        library = next
        failure = null
        answer = null
    }

    private fun start(label: String, work: suspend () -> Unit) {
        if (status != null) return
        failure = null
        status = label
        job = scope.launch {
            try {
                work()
            } catch (e: GemmaFailure) {
                currentCoroutineContext().ensureActive()
                Log.e("Gemma", e.problem.label, e)
                failure = e.problem
            } finally {
                progress = null
                status = null
            }
        }
    }

    fun define(term: String) {
        val model = library.model ?: return
        val language = AppLanguage.locale.language
        start("Defining with Gemma…") { answer = store.definitions.define(model, term, language) }
    }

    fun scan(uri: Uri) = start("Reading model folder…") {
        save(withContext(Dispatchers.IO) { store.scan(library, uri) })
    }

    fun open(uri: Uri) = start("Checking Gemma…") {
        save(withContext(Dispatchers.IO) { store.open(library, uri) })
    }

    fun download() = start("Downloading and verifying Gemma…") {
        progress = 0f
        save(withContext(Dispatchers.IO) { store.download(library) { progress = it } })
    }
}

/** Settings and missing-model recovery expose the same persisted choices and SAF launchers. */
@Composable
private fun GemmaControls(term: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember { DefinitionSession(GemmaStore(context), scope) }
    val library = session.library
    val model = library.model
    val folder = library.folder?.let(Uri::parse)
    val chooseFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(session::open) }
    val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(session::scan) }
    val colors = MaterialTheme.colorScheme
    val error = session.failure
    val status = session.status
    LifecycleStartEffect(session) { onStopOrDispose { session.cancel() } }
    LaunchedEffect(term) { if (term != null) session.define(term) }

    session.answer?.let {
        Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
        Text("Gemma", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant)
        return
    }
    if (status != null) {
        session.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
            ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(status.ui(), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = session::cancel) { Text("Cancel".ui()) }
        }
        return
    }

    if (error != null) {
        Text(error.label.ui(), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = colors.error)
        if (error == GemmaProblem.RUNTIME) return
    } else if (model == null) {
        Text(when {
            library.models.isNotEmpty() -> "Select a Gemma model."
            folder != null -> "No compatible Gemma models found in this folder."
            else -> "Choose a shared model folder or open a Gemma .litertlm file for offline definitions."
        }.ui(), style = MaterialTheme.typography.bodyMedium)
    }

    if (term != null && model != null && error != GemmaProblem.ACCESS) {
        TextButton(onClick = { session.define(term) }) { Text("Define".ui()) }
    }
    val folderName = folder?.let { DocumentsContract.getTreeDocumentId(it).substringAfter(':') }
    val missingTree = model?.uri?.toUri()?.takeIf {
        error == GemmaProblem.ACCESS && DocumentsContract.isTreeUri(it)
    }?.let { DocumentsContract.buildTreeDocumentUri(it.authority.orEmpty(), DocumentsContract.getTreeDocumentId(it)) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(modifier = Modifier.weight(1f, fill = false), onClick = {
            chooseFolder.launch(missingTree ?: folder ?: "content://com.android.externalstorage.documents/document/primary%3ADownload".toUri())
        }) {
            Text(when {
                error == GemmaProblem.FOLDER || missingTree != null -> "Restore model folder access".ui()
                !folderName.isNullOrBlank() -> folderName
                else -> "Choose model folder".ui()
            })
        }
        if (folder != null) IconAction("Scan Gemma model folder".ui(), LeafIcons.Refresh, { session.scan(folder) })
    }
    TextButton(onClick = { chooseFile.launch(arrayOf("*/*")) }) { Text("Open model file".ui()) }

    Column(Modifier.selectableGroup()) {
        for (file in library.models) {
            val active = file == model
            val choice = !active || library.models.size > 1
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (choice)
                Modifier.selectable(active, role = Role.RadioButton) { session.save(library.select(file)) }
            else Modifier), verticalAlignment = Alignment.CenterVertically) {
                val duplicate = library.models.count { it.name == file.name } > 1
                val label = if (duplicate) Uri.decode(file.uri.substringAfterLast('/')).substringAfter(':') else file.name
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    color = if (active) colors.onSurface else colors.onSurfaceVariant)
                if (choice) RadioButton(active, onClick = null)
            }
        }
    }
    if (model != null && error != GemmaProblem.ACCESS) {
        if (model.cpu && model.gpu) SettingsSwitch("Use GPU".ui(), model.useGpu) {
            session.save(library.select(model.copy(useGpu = it)))
        }
        if (model.supportsMtp) SettingsSwitch("Multi-token prediction".ui(), model.mtp) {
            session.save(library.select(model.copy(mtp = it)))
        }
    }
    if (folder != null && (error == GemmaProblem.ACCESS || library.models.none { it.name.equals(GEMMA_FILE, true) })) {
        TextButton(onClick = session::download) { Text("Download Gemma 4 E2B · 2.59 GB".ui()) }
    }
}

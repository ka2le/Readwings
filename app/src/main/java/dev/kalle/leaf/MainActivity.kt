package dev.kalle.leaf

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.*

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
class MainActivity : ComponentActivity() {
    private var readingAppearance: Triple<Boolean,ReadingStyle,Boolean>?=null
    internal var passageRevision by mutableIntStateOf(0)
    internal var passageRequest by mutableStateOf<Pair<String,String?>?>(null)
    lateinit var library: Library
        private set
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLanguage.load(this)
        // Compose1.9.3 eager semantics can visit detached Material nodes when a
        // contextual selection row disappears. Lazy semantics keeps accessibility
        // intact; this reader has no system-autofill fields.
        androidx.compose.ui.ComposeUiFlags.isSemanticAutofillEnabled = false
        enableEdgeToEdge()
        library = Library(applicationContext)
        readPassageIntent(intent)
        setContent { LocalizedInterface { LeafApp(this, library) } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); readPassageIntent(intent) }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(hasFocus) readingAppearance?.let { (reading,style,fullscreen) -> readingWindow(reading,style,fullscreen) }
    }
    private fun readPassageIntent(intent: Intent) {
        if(intent.action=="dev.kalle.leaf.OPEN_PASSAGE") intent.getStringExtra("reading_book")?.let {
            passageRequest=it to intent.getStringExtra("reading_passage"); passageRevision++
        }
    }
    fun readingWindow(reading: Boolean, style: ReadingStyle, fullscreen: Boolean) {
        readingAppearance=Triple(reading,style,fullscreen)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.isAppearanceLightStatusBars = !style.dark
        controller.isAppearanceLightNavigationBars = !style.dark
        PhoneBrightness.apply(this, style.brightness)
        if (reading && fullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        if(reading) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = style.brightness }
    }
}

@Composable
private fun LeafApp(activity: MainActivity, library: Library) {
    val libraryState=rememberSaveableStateHolder()
    var books by remember { mutableStateOf(library.books) }
    var selected by remember { mutableStateOf(library.lastBook?.let { id -> books.find { it.id == id && it.id !in library.shelves.layout.removed &&
        it.id !in library.shelves.layout.hiddenIds(books, library::info) }?.let(library::readingBook) }) }
    var style by remember { mutableStateOf(library.style(selected?.id)) }
    LaunchedEffect(activity.passageRevision) {
        activity.passageRequest?.let { (id,raw) ->
            val book=books.firstOrNull { it.id==id }
            if(book!=null) {
                raw?.let { runCatching { BookNotesWire.passage(org.json.JSONObject(it)) }.getOrNull() }?.let { p ->
                    library.savePlace(id,library.place(id).copy(chapter=p.chapter,offset=p.start,page=p.page-1,started=true))
                }
                library.lastBook=id; library.currentBook=id; selected=library.readingBook(book); style=library.style(book.id)
            } else { selected=null; style=library.style(); android.widget.Toast.makeText(activity,"This book is unavailable in Readwing. Add or restore it from the library.".ui(),android.widget.Toast.LENGTH_LONG).show() }
        }
    }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf(library.loadError) }
    var repairRoot by remember { mutableStateOf<String?>(null) }
    var repairEpoch by remember { mutableIntStateOf(0) }
    var phoneIssue by remember { mutableStateOf(false) }
    var phoneStatus by remember { mutableStateOf<String?>(null) }
    var phoneScanGeneration by remember { mutableIntStateOf(0) }
    var pendingPhoneAction by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var feel by remember { mutableStateOf(library.feel) }
    val haptics = remember { Haptics(activity) { library.feel.haptics } }
    fun performPhoneAction(action: String) {
        if (action == "reader") { repairEpoch++; return }
        scope.launch {
            val generation = ++phoneScanGeneration
            busy = true; problem = null; phoneIssue = true; phoneStatus = "Searching for EPUBs…"
            try {
                val inventory = library.scanPhone { found, processed -> activity.runOnUiThread {
                    if (busy && phoneScanGeneration == generation) phoneStatus = if (processed == null) "Searching · $found EPUBs found" else "Reading book details · $processed of $found"
                } }
                books = library.books
                phoneStatus = "Found ${inventory.files.size} EPUBs"
                problem = if (inventory.unreadable.isEmpty()) null else "Some storage folders could not be read. Books in those folders have been kept."
            } catch (e: Exception) { problem = e.message ?: "Could not search this phone. Your books have been kept."; phoneStatus = null }
            finally { busy = false }
        }
    }
    val phoneAccess = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val action = pendingPhoneAction; pendingPhoneAction = null
        if (action != null && PhoneDiscovery.hasAccess(activity)) performPhoneAction(action)
        else if (action != null) { phoneIssue = true; problem = "Allow All files access to find EPUBs on this phone." }
    }
    val legacyAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingPhoneAction; pendingPhoneAction = null
        if (granted && action != null) performPhoneAction(action)
        else { phoneIssue = true; problem = "Allow storage access to find EPUBs on this phone." }
    }
    fun findPhoneBooks(action: String = "scan") {
        if (busy) return
        if (PhoneDiscovery.hasAccess(activity)) performPhoneAction(action)
        else {
            pendingPhoneAction = action
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                try { phoneAccess.launch(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${activity.packageName}"))) }
                catch (_: android.content.ActivityNotFoundException) {
                    try { phoneAccess.launch(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    catch (_: android.content.ActivityNotFoundException) {
                        pendingPhoneAction = null; phoneIssue = true
                        problem = "Open Android Settings → Special app access → All files access → Readwing to allow phone search."
                    }
                }
            } else legacyAccess.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            busy = true; phoneStatus = null; phoneIssue = false; problem = null
            try {
                try { activity.contentResolver.takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                catch (_: SecurityException) { activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                val expected = repairRoot
                if (expected != null) require(android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(expected)) ==
                    android.provider.DocumentsContract.getTreeDocumentId(uri) && Uri.parse(expected).authority == uri.authority) {
                    "Select the original book folder to restore access. Your saved books have been kept."
                }
                books = library.scan(uri)
                phoneIssue = false
                problem = if (books.none { it.root == uri.toString() }) "No EPUB or PDF books found in this folder." else null
                repairRoot = null
                if (selected != null) repairEpoch++
            } catch (e: Exception) { problem = e.message ?: "Could not read this folder. Your saved books have been kept." }
            finally { busy = false }
        }
    }
    // Read the preference during composition so it invalidates this window effect immediately.
    val readingFullscreen=feel.fullscreen
    val reading=selected!=null
    SideEffect { activity.readingWindow(reading, style, readingFullscreen) }
    MaterialTheme(colorScheme = if (style.dark) NightScheme else DayScheme, typography = LeafType) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            val current = selected
            if (current != null) key(current.id, repairEpoch,activity.passageRevision) {
                ReadingScreen(current, library, style, feel, haptics,
                    onFeel = { feel = it; library.feel = it },
                    onStyle = { style = it },
                    onExit = { selected = null; library.lastBook = null; style = library.style() },
                    onRepair = {
                        if (current.phoneDiscovered && !PhoneDiscovery.hasAccess(activity)) findPhoneBooks("reader")
                        else { repairRoot = current.root; picker.launch(Uri.parse(current.root)) }
                    })
            } else libraryState.SaveableStateProvider("library") {
                LibraryScreen(books, library, style, busy, problem,
                    onTheme = { style = style.copy(dark = !style.dark); library.saveStyle(null, style) },
                    onAdd = { repairRoot = null; picker.launch(null) },
                    onRefresh = {
                        scope.launch {
                            busy = true; problem = null; phoneIssue = false; phoneStatus = null
                            try { library.roots.forEach { root ->
                                repairRoot = root
                                books = library.scan(Uri.parse(root))
                            }; repairRoot = null }
                            catch (e: Exception) { problem = e.message ?: "Could not refresh your books." }
                            finally { busy = false }
                        }
                    },
                    onRepair = { picker.launch(repairRoot?.let(Uri::parse)) },
                    onOpen = { book ->
                        val actual = library.books.firstOrNull { it.id == book.id } ?: book
                        library.lastBook = actual.id; library.currentBook = actual.id; selected = library.readingBook(actual); style = library.style(actual.id)
                    }, onFind = { findPhoneBooks() }, phoneStatus = phoneStatus,
                    repairLabel = if (phoneIssue) { if (PhoneDiscovery.hasAccess(activity)) "Search again".ui() else "Allow access".ui() } else "Select folder".ui(),
                    onPhoneRepair = if (phoneIssue) ({ findPhoneBooks() }) else null,
                    onSettings = { showSettings = true }, haptics = haptics,
                    showSettings = showSettings, onCloseSettings = { showSettings = false }, settings = { collection, files ->
                        BackHandler { showSettings = false }
                        SettingsScreen(feel, style.dark, haptics, library, onFeel = { feel = it; library.feel = it },
                            brightness = style.brightness, onBrightness = { style = style.copy(brightness = it); library.saveStyle(null, style) },
                            onDark = { style = style.copy(dark = it); library.saveStyle(null, style) }, onBack = { showSettings = false },
                            collection = collection, files = files)
                    })
            }
        }
    }
}

@Composable
private fun LibraryScreen(books: List<Book>, library: Library, style: ReadingStyle, busy: Boolean,
    problem: String?, onTheme: () -> Unit, onAdd: () -> Unit, onRefresh: () -> Unit,
    onRepair: () -> Unit, onOpen: (Book) -> Unit, onFind: () -> Unit, phoneStatus: String?, repairLabel: String,
    onPhoneRepair: (() -> Unit)?, onSettings: () -> Unit, haptics: Haptics, showSettings: Boolean,
    onCloseSettings: () -> Unit, settings: CollectionSettings) = OrganizedLibraryScreen(
        books, library, style, busy, problem, onTheme, onAdd, onRefresh, onPhoneRepair ?: onRepair, onOpen,
        onFind, phoneStatus, repairLabel, onSettings, haptics, showSettings, onCloseSettings, settings)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SmallAction(label: String, glyph: String, onClick: () -> Unit, enabled: Boolean = true) {
    TooltipBox(positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } }, state = rememberTooltipState()) {
        TextButton(onClick = onClick, enabled = enabled,
            modifier = Modifier.size(48.dp).semantics { contentDescription = label },
            contentPadding = PaddingValues(0.dp)) { Text(glyph, fontSize = 28.sp) }
    }
}

@Composable
private fun ReadingScreen(book: Book, library: Library, initialStyle: ReadingStyle, feel: ReadingFeel, haptics: Haptics,
    onFeel: (ReadingFeel) -> Unit, onStyle: (ReadingStyle) -> Unit, onExit: () -> Unit, onRepair: () -> Unit) {
    var style by remember { mutableStateOf(initialStyle) }
    var place by remember { mutableStateOf(library.place(book.id)) }
    var surface by remember { mutableStateOf<ReaderSurface?>(null) }
    var circle by remember { mutableStateOf<Offset?>(null) }
    var panel by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var bookPages by remember { mutableStateOf(BookPages()) }
    var readRevision by remember { mutableIntStateOf(0) }
    var canReturn by remember { mutableStateOf(false) }
    var returnPointHeight by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val audioModels=remember { AudioModels.get(context) }
    val audioModelState by audioModels.state.collectAsState()
    val modelFolder=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if(uri!=null) { audioModels.chooseFolder(uri); circle=Offset(160f,240f); panel="audio" }
    }
    val audiobook=remember { Audiobook.get(context) }
    val audioState by audiobook.controls.collectAsState()
    val showAudioPlayer=audioState.bookId==book.id && (audioState.active || audioState.error!=null || audioState.status.isNotBlank())
    var audioPlayerHeight by remember { mutableIntStateOf(0) }
    var pendingNarration by remember { mutableStateOf<SpeechCursor?>(null) }
    LaunchedEffect(audiobook,surface,book.id) {
        audiobook.state.map { if(it.bookId==book.id) it.playback else null }.distinctUntilChanged().collect {
            surface?.followSpeech(it)
        }
    }
    fun audioSettings() { circle=Offset(160f,240f); panel="audio" }
    fun narrate(start: SpeechCursor?=null) {
        val cursor=start ?: surface?.speechStart() ?: return
        if(!audioModelState.ready) { pendingNarration=cursor; audioSettings(); return }
        pendingNarration=null; circle=null; panel=null
        runCatching { checkNotNull(surface) { "Reopen this book to start narration.".ui() }.speechSourceFactory() }
            .onSuccess { audiobook.start(book,it,cursor) }
            .onFailure { android.widget.Toast.makeText(context,it.message?.messageText(),android.widget.Toast.LENGTH_SHORT).show() }
    }
    val notes=remember(book.id) { BookNotesLink.get(context,book) }
    val notesState by notes.state.collectAsState()
    val notePrefs=remember { context.getSharedPreferences("leaf-book-notes",0) }
    var notesVisible by remember(book.id) { mutableStateOf(notePrefs.getBoolean("${book.id}:visible",true)) }
    var commentId by remember { mutableStateOf<String?>(null) }
    var removedComment by remember { mutableStateOf<BookNotesWire.Entry?>(null) }
    var focusComment by remember { mutableStateOf(false) }
    BookNotesRefresh(notes)
    LaunchedEffect(notesState.entries,notesVisible,surface) { surface?.showNotes(notesState.entries,notesVisible) }
    val brightnessAccess = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (PhoneBrightness.allowed(context)) PhoneBrightness.apply(context, style.brightness)
    }
    val view = androidx.compose.ui.platform.LocalView.current
    val paper = Color(PagePalette.of(style).paper)
    fun change(s: ReadingStyle) { style = s.normalized(); surface?.changeStyle(style) }
    BackHandler { if(commentId != null) commentId=null else if (panel != null) panel = null else if (circle != null) circle = null else onExit() }
    LaunchedEffect(circle != null) { if (circle != null) haptics.play(view, Haptics.Kind.OPEN) }
    BoxWithConstraints(Modifier.fillMaxSize().background(paper).windowInsetsPadding(
        if(feel.fullscreen) WindowInsets.displayCutout else WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
        val availableHeight = maxHeight
        val showReturn=canReturn && circle==null && commentId==null && !loading && problem==null
        val returnSpace=if(showReturn) with(LocalDensity.current) { returnPointHeight.toDp() } else 0.dp
        val playerSpace=if(showAudioPlayer) with(LocalDensity.current) { audioPlayerHeight.toDp() } else 0.dp
        // Use cutout insets, while keeping the ordinary page free of system bars and controls.
        key(retry) {
            AndroidView(factory = {
                ReaderSurface(context, book, library,
                    onTap = { x, y -> circle = Offset(x, y); panel = null },
                    onStyle = { s -> style = s; onStyle(s) }, onPlace = { place = it },
                    onNavigate = { audiobook.clearStoppedPosition(book.id) },
                    onReturnPoint = { canReturn=it },
                    onProblem = { problem = it; loading = false }, onLoaded = { loading = false },
                    onSelection = { raw ->
                        runCatching { BookNotesWire.passage(org.json.JSONObject(raw)) }.onSuccess { passage ->
                            val entry=BookNotesWire.Entry(java.util.UUID.randomUUID().toString(),"",passage)
                            notes.put(entry); commentId=entry.id; focusComment=true; circle=null; panel=null
                        }.onFailure { android.widget.Toast.makeText(context,"This selection could not be saved. Select the passage again.".ui(),android.widget.Toast.LENGTH_LONG).show() }
                    }, onComment = { commentId=it; focusComment=true; circle=null; panel=null },
                    onNarrate = { chapter,offset -> narrate(SpeechCursor(chapter,offset)) },
                    onBookPages = { bookPages=surface?.bookPages() ?: BookPages(); notes.resolveBookPages(bookPages.notePages,bookPages.total) })
                    .also { surface = it }
            }, modifier = Modifier.fillMaxSize().padding(top=returnSpace,bottom=playerSpace),
                onRelease = { it.dispose() }, update = { it.updateLanguage() })
        }
        if (loading) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.size(28.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
            Text("Steeping…".ui(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp))
        }
        if (problem != null) {
            Column(Modifier.align(Alignment.Center).padding(28.dp).shadow(12.dp, RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(28.dp)).padding(24.dp)) {
                Text(book.title, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                Text(problem!!.messageText(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { problem = null; loading = true; retry++ }) { Text("Retry".ui()) }
                    if (surface?.accessDenied == true) TextButton(onClick = onRepair) { Text(if (book.phoneDiscovered) "Allow phone access".ui() else "Restore folder access".ui()) }
                }
                TextButton(onClick = onExit) { Text("Back to books".ui()) }
            }
        }
        if (circle != null && problem == null) {
            val wheelHeight=(maxHeight-playerSpace).coerceAtLeast(24.dp)
            val diameter = minOf(318.dp, maxWidth - 24.dp, wheelHeight - 24.dp)
            val px = circle!!.x.dp.coerceIn(diameter / 2 + 12.dp, maxWidth - diameter / 2 - 12.dp)
            val py = circle!!.y.dp.coerceIn(diameter / 2 + 12.dp, wheelHeight - diameter / 2 - 12.dp)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (style.dark) .35f else .12f))
                .pointerInput(Unit) { detectTapGestures { circle = null; panel = null } })
            if (panel == null) {
                SettingsWheel(Modifier.offset(x = px - diameter / 2, y = py - diameter / 2).size(diameter),
                    style, book.format, place, haptics, audioState.active && audioState.bookId==book.id,
                    onClose = { circle = null }, onLibrary = onExit,
                    onTheme = { change(style.copy(dark = !style.dark)) },
                    onNarrate = { if(audioState.active && audioState.bookId==book.id) audioSettings() else narrate() },
                    onPanel = { panel = it })
            } else {
                val colors = MaterialTheme.colorScheme
                Column(Modifier.align(Alignment.Center).offset(y=-playerSpace/2).imePadding().padding(if(panel=="contents") 12.dp else 18.dp).widthIn(max = 460.dp)
                    .heightIn(max = (availableHeight - playerSpace - if(panel=="contents") 24.dp else 36.dp).coerceAtLeast(80.dp))
                    .shadow(16.dp, RoundedCornerShape(30.dp)).clip(RoundedCornerShape(30.dp)).background(colors.surfaceContainerLow)
                    .pointerInput(Unit) { detectTapGestures {} }.padding(horizontal = if(panel=="contents") 14.dp else 22.dp, vertical = if(panel=="contents") 10.dp else 18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(when (panel) { "ink" -> "Brightness".ui(); "size" -> if (book.format == "pdf") "Page zoom".ui() else "Font".ui()
                            "audio" -> "Audiobook".ui()
                            "feel" -> "Settings".ui(); "notes" -> notesState.title.ifBlank { book.title }; else -> book.title },
                            style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if(panel=="notes") IconAction("Open book note in Sir Knote".ui(),LeafIcons.Note,{ notes.open() })
                        IconAction(if (panel == "contents") "Back to reading".ui() else "Back to reading controls".ui(), LeafIcons.Close, {
                            if (panel == "contents") circle = null
                            panel = null
                        })
                    }
                    Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())) {
                        Spacer(Modifier.height(10.dp))
                        when (panel) {
                            "notes" -> {
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                    Text("Show comments".ui(),Modifier.weight(1f))
                                    Switch(notesVisible,{ notesVisible=it; notePrefs.edit().putBoolean("${book.id}:visible",it).apply() },modifier=Modifier.semantics { contentDescription="Show book comments".ui() })
                                }
                                BookNotesPanel(notes,notesState,jump={ surface?.jumpTo(it); panel=null; circle=null },showHeader=false)
                            }
                            "audio" -> {
                                AudiobookSettings(audioModels,divider=false)
                                val retryCursor=pendingNarration ?: audioState.cursor?.takeIf { audioState.bookId==book.id && audioState.error!=null }
                                if(audioModelState.ready && (!audioState.active || audioState.bookId!=book.id)) TextButton(onClick={ narrate(retryCursor) }) {
                                    Text(if(retryCursor!=null) "Read from here".ui() else "Read from page top".ui())
                                }
                            }
                            "feel" -> {
                                ReadingFeelContent(feel, haptics, onFeel)
                                val markedRead = remember(place, readRevision) { library.isRead(book.id) }
                                TextButton(onClick = { library.setRead(book.id, !markedRead); readRevision++ }) {
                                    Text(if (markedRead) "Mark as unread".ui() else "Mark as read".ui())
                                }
                                AudiobookSettings(audioModels)
                            }
                            "ink" -> {
                                Row { Text("Text".ui(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                    Text("${(style.ink * 100).roundToInt()}%", color = colors.primary) }
                                Slider(style.ink, { change(style.copy(ink = it)) }, valueRange = .3f..1f,
                                    modifier = Modifier.semantics { contentDescription = "Text brightness".ui() })
                                Spacer(Modifier.height(10.dp))
                                ScreenBrightnessControl(style.brightness, { change(style.copy(brightness = it)) }, label = "Screen".ui())
                                if (!PhoneBrightness.allowed(context)) TextButton(onClick = {
                                    brightnessAccess.launch(Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                        Uri.parse("package:${context.packageName}")))
                                }) { Text("Allow phone brightness control".ui()) }
                                Text(if (PhoneBrightness.allowed(context)) "Also changes phone brightness; adaptive brightness is off.".ui()
                                    else "Allow phone control to keep this brightness after leaving Readwing.".ui(), style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant)
                            }
                            "size" -> {
                                val isPdf = book.format == "pdf"
                                if(!isPdf) ReaderFontSettings(style,::change)
                                if(isPdf) {
                                    Text("${(style.pdfZoom * 100).roundToInt()}%",color=colors.primary)
                                    Slider(style.pdfZoom,{ change(style.copy(pdfZoom=it)) },valueRange=1f..4f,
                                        modifier=Modifier.semantics { contentDescription="Page zoom".ui() })
                                    Text("Pinch to zoom. Drag to move around the page. Return to 100% to swipe between pages.".ui(),
                                        style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                                    TextButton(onClick={ change(style.copy(pdfZoom=1f)) }) { Text("Fit page".ui()) }
                                }
                            }
                            else -> {
                                if(canReturn) TextButton(onClick={ surface?.returnToOrigin(); circle=null; panel=null }) { Text("Return to previous passage".ui()) }
                                ReadingContents(place, book.format == "pdf", surface?.chapterTitles().orEmpty(), availableHeight, bookPages=bookPages, onRetryPages={ surface?.retryBookPages() },
                                    onPage = { value -> surface?.let { it.deliberateJump { it.jumpBookPage(value) } } },
                                    onProgress = { value -> surface?.let { it.deliberateJump { it.jumpProgress(value) } } },
                                    onChapter = { value -> surface?.let { it.deliberateJump { it.jumpChapter(value) } } })
                            }
                        }
                    }
                }
            }
        }
        if(showReturn) {
            Surface(Modifier.align(Alignment.TopStart).onSizeChanged { returnPointHeight=it.height }.fillMaxWidth(),
                shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick={ surface?.returnToOrigin() },modifier=Modifier.weight(1f)) { Text("Return to previous passage".ui()) }
                    IconAction("Dismiss reading return point".ui(),LeafIcons.Close,{ surface?.dismissReturnPoint() })
                }
            }
        }
        if(showAudioPlayer) {
            Surface(Modifier.align(Alignment.BottomCenter).onSizeChanged { audioPlayerHeight=it.height }.fillMaxWidth(),
                color=MaterialTheme.colorScheme.surfaceContainerLow,shadowElevation=8.dp) {
                AudiobookPlayer(audioState,audiobook::pause,audiobook::resume,
                    if(panel=="audio") null else ::audioSettings,audiobook::seek,audiobook::stop,progress=place.fraction,haptics=haptics,
                    repairFolder={ modelFolder.launch(audioModelState.folder?.let(Uri::parse)) })
            }
        }
        notesState.entries.firstOrNull { it.id==commentId }?.let { entry ->
            Surface(Modifier.align(Alignment.BottomCenter).imePadding().displayCutoutPadding().padding(12.dp).widthIn(max=520.dp),
                shape=RoundedCornerShape(18.dp),color=MaterialTheme.colorScheme.surfaceContainerLow,shadowElevation=8.dp) {
                PassageComment(entry,notes,notesState,focusComment,onDelete={ removed ->
                    removedComment=removed; notes.remove(removed.id); commentId=null
                }) { commentId=null }
            }
        }
        if(removedComment!=null && commentId==null) Snackbar(
            modifier=Modifier.align(Alignment.BottomCenter).imePadding().padding(12.dp),
            action={ TextButton(onClick={ removedComment?.let { notes.put(it); commentId=it.id; focusComment=true }; removedComment=null }) { Text("Undo".ui()) } },
            dismissAction={ TextButton(onClick={ removedComment=null }) { Text("Dismiss".ui()) } }) { Text("Comment deleted".ui()) }
    }
}

/** Accent discs for the wheel, one per icon spine colour. */
private val WheelNight = listOf(0xFFE9C46A, 0xFF9ED2C6, 0xFFD9824B, 0xFF8FB08A, 0xFFF2D7A6, 0xFF6FB0BA, 0xFFE08A80)
private val WheelDay = listOf(0xFFF2DA9C, 0xFFC4E6DD, 0xFFF2C4A6, 0xFFC9DABF, 0xFFF5E5C6, 0xFFB9DADF, 0xFFF0C6C0)

private class WheelSlot(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector?, val glyph: String?, val action: () -> Unit)

/** The reading wheel: eight slots around the book's progress. Opens where you tapped. */
@Composable
private fun SettingsWheel(modifier: Modifier, style: ReadingStyle, format: String, place: Place, haptics: Haptics, audioActive: Boolean,
    onClose: () -> Unit, onLibrary: () -> Unit, onTheme: () -> Unit, onNarrate: () -> Unit,
    onPanel: (String) -> Unit) {
    val palette = MaterialTheme.colorScheme
    val view = androidx.compose.ui.platform.LocalView.current
    val open = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { open.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = .72f, stiffness = 420f)) }
    val isPdf = format == "pdf"
    val slots = listOf(
        WheelSlot(if (style.dark) "Day".ui() else "Night".ui(), if (style.dark) LeafIcons.Sun else LeafIcons.Moon, null) { haptics.play(view, Haptics.Kind.TOGGLE); onTheme() },
        WheelSlot("Brightness".ui(), LeafIcons.Brightness, null) { onPanel("ink") },
        WheelSlot(if (isPdf) "Zoom".ui() else "Font".ui(), if(isPdf) LeafIcons.Fit else LeafIcons.Font, null) { onPanel("size") },
        WheelSlot(if(audioActive) "Audiobook".ui() else "Read aloud".ui(),if(audioActive) LeafIcons.Cog else LeafIcons.Audio,null) { onNarrate() },
        WheelSlot("Notes".ui(), LeafIcons.Note, null) { onPanel("notes") },
        WheelSlot("Settings".ui(), LeafIcons.Cog, null) { onPanel("feel") },
        WheelSlot("Chapters".ui(), LeafIcons.Contents, null) { onPanel("contents") },
        WheelSlot("Books".ui(), LeafIcons.Back, null) { onLibrary() })
    val accents = if (style.dark) WheelNight else WheelDay
    BoxWithConstraints(modifier.graphicsLayer {
        val o = open.value
        scaleX = .82f + .18f * o; scaleY = .82f + .18f * o; alpha = o.coerceIn(0f, 1f)
    }.shadow(20.dp, CircleShape).clip(CircleShape).background(palette.surfaceContainerLow)) {
        val d = maxWidth
        val fraction = place.fraction
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            drawCircle(palette.outlineVariant, r - 1.dp.toPx(), style = Stroke(1.dp.toPx()))
            // Progress ring around the centre.
            val ring = r * .25f
            val ringStroke = 4.dp.toPx()
            drawCircle(palette.surfaceContainerHighest, ring, style = Stroke(ringStroke))
            if (fraction > 0f) drawArc(palette.primary, -90f, 360f * fraction, false,
                topLeft = Offset(center.x - ring, center.y - ring), size = androidx.compose.ui.geometry.Size(ring * 2, ring * 2),
                style = Stroke(ringStroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
        val step = 360f / slots.size
        slots.forEachIndexed { i, slot ->
            // Keep the way back to Books at the middle left of the wheel.
            val angle = Math.toRadians((180 + (i - slots.lastIndex) * step).toDouble())
            val spread = .6f + .4f * open.value
            val x = d / 2 + d * (.345f * spread * cos(angle).toFloat())
            val y = d / 2 + d * (.345f * spread * sin(angle).toFloat())
            Column(Modifier.offset(x = x - 38.dp, y = y - 34.dp).size(76.dp, 68.dp)
                .clip(RoundedCornerShape(22.dp)).clickable(onClick = slot.action)
                .semantics(mergeDescendants = true) { contentDescription = slot.label },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(Color(accents[i % accents.size]).copy(alpha = if (style.dark) .28f else 1f)),
                    contentAlignment = Alignment.Center) {
                    if (slot.icon != null) Icon(slot.icon, null, Modifier.size(21.dp), tint = palette.onSurface)
                }
                val compact = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.1f
                val caption = if (compact && AppLanguage.locale.language == "sv") when (slot.icon) {
                    LeafIcons.Cog -> if (audioActive && slot.label == "Audiobook".ui()) slot.label else "Inställn."
                    LeafIcons.Note -> "Anteckn."
                    LeafIcons.Brightness -> "Ljus"
                    else -> slot.label
                } else slot.label
                Text(caption, fontSize = 11.sp, maxLines = 1, color = palette.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }
        }
        Column(Modifier.align(Alignment.Center).size(d * .34f).clip(CircleShape).clickable(onClick = onClose)
            .semantics { contentDescription = "Close reading controls".ui() },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("${(fraction * 100).toInt()}%", style = MaterialTheme.typography.titleLarge, color = palette.onSurface)
            Text(if (fraction >= .999f) "the end".ui() else "read".ui(), fontSize = 10.sp, color = palette.onSurfaceVariant, letterSpacing = 1.sp)
        }
    }
}

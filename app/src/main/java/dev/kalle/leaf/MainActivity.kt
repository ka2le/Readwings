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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.*

private val Night = darkColorScheme(primary = Color(0xFFB4CBBB), onPrimary = Color(0xFF12251B),
    secondary = Color(0xFFB4CBBB), onSecondary = Color(0xFF12251B),
    secondaryContainer = Color(0xFF263029), onSecondaryContainer = Color(0xFFE3E8E1),
    background = Color(0xFF0C0F0D), surface = Color(0xFF141A16), onSurface = Color(0xFFE3E8E1),
    onSurfaceVariant = Color(0xFFADB7AC), surfaceVariant = Color(0xFF263029), outline = Color(0xFF49564B))
private val Day = lightColorScheme(primary = Color(0xFF355D44), onPrimary = Color.White,
    secondary = Color(0xFF355D44), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6ECE4), onSecondaryContainer = Color(0xFF17221A),
    background = Color(0xFFF8F9F5), surface = Color.White, onSurface = Color(0xFF17221A),
    onSurfaceVariant = Color(0xFF546253), surfaceVariant = Color(0xFFE6ECE4), outline = Color(0xFFADB9AB))

class MainActivity : ComponentActivity() {
    lateinit var library: Library
        private set
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        library = Library(applicationContext)
        setContent { LeafApp(this, library) }
    }

    fun readingWindow(reading: Boolean, style: ReadingStyle) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.isAppearanceLightStatusBars = !style.dark
        controller.isAppearanceLightNavigationBars = !style.dark
        if (reading) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        window.attributes = window.attributes.apply { screenBrightness = if (reading) style.brightness else -1f }
    }
}

@Composable
private fun LeafApp(activity: MainActivity, library: Library) {
    var books by remember { mutableStateOf(library.books) }
    var selected by remember { mutableStateOf(library.lastBook?.let { id -> books.find { it.id == id }?.let(library::readingBook) }) }
    var style by remember { mutableStateOf(library.style(selected?.id)) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf(library.loadError) }
    var repairRoot by remember { mutableStateOf<String?>(null) }
    var repairEpoch by remember { mutableIntStateOf(0) }
    var phoneIssue by remember { mutableStateOf(false) }
    var phoneStatus by remember { mutableStateOf<String?>(null) }
    var phoneScanGeneration by remember { mutableIntStateOf(0) }
    var pendingPhoneAction by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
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
                        problem = "Open Android Settings → Special app access → All files access → Leaf to allow phone search."
                    }
                }
            } else legacyAccess.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            busy = true; phoneStatus = null; phoneIssue = false; problem = null
            try {
                activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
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
    SideEffect { activity.readingWindow(selected != null, style) }
    MaterialTheme(colorScheme = if (style.dark) Night else Day) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            val current = selected
            if (current != null) key(current.id, repairEpoch) {
                ReadingScreen(current, library, style,
                    onStyle = { style = it },
                    onExit = { selected = null; library.lastBook = null; style = library.style() },
                    onRepair = {
                        if (current.phoneDiscovered && !PhoneDiscovery.hasAccess(activity)) findPhoneBooks("reader")
                        else { repairRoot = current.root; picker.launch(Uri.parse(current.root)) }
                    })
            } else {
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
                        library.lastBook = book.id; selected = book; style = library.style(book.id)
                    }, onFind = { findPhoneBooks() }, phoneStatus = phoneStatus,
                    repairLabel = if (phoneIssue) { if (PhoneDiscovery.hasAccess(activity)) "Search again" else "Allow access" } else "Select folder",
                    onPhoneRepair = if (phoneIssue) ({ findPhoneBooks() }) else null)
            }
        }
    }
}

@Composable
private fun LibraryScreen(books: List<Book>, library: Library, style: ReadingStyle, busy: Boolean,
    problem: String?, onTheme: () -> Unit, onAdd: () -> Unit, onRefresh: () -> Unit,
    onRepair: () -> Unit, onOpen: (Book) -> Unit, onFind: () -> Unit, phoneStatus: String?, repairLabel: String,
    onPhoneRepair: (() -> Unit)?) = OrganizedLibraryScreen(
        books, library, style, busy, problem, onTheme, onAdd, onRefresh, onPhoneRepair ?: onRepair, onOpen,
        onFind, phoneStatus, repairLabel)

@Composable
internal fun BookRow(book: Book, place: Place, info: BookInfo, showSeries: Boolean = true, onOpen: () -> Unit) {
    val cover by produceState<android.graphics.Bitmap?>(null, book.cover) {
        value = withContext(Dispatchers.IO) {
            if (book.cover.isBlank()) null else BitmapFactory.decodeFile(book.cover,
                BitmapFactory.Options().apply { inSampleSize = 4 })
        }
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Read ${info.title}", onClick = onOpen)
        .padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(76.dp).height(108.dp).clip(RoundedCornerShape(4.dp))
            .background(Color(listOf(0xFF334C40, 0xFF484257, 0xFF4D4838, 0xFF344955)[book.id.first().code % 4])),
            contentAlignment = Alignment.Center) {
            if (cover != null) Image(cover!!.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            else Text(info.title, color = Color(0xFFE9E8DF), fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(10.dp))
        }
        Column(Modifier.weight(1f).padding(start = 18.dp)) {
            Text((info.bookNumber?.takeIf { !showSeries }?.let { "${seriesNumber(it)} · " } ?: "") + info.title, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (info.authors.isNotEmpty()) Text(info.authors.joinToString(", "), color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (showSeries && info.seriesPath.isNotEmpty()) Text(info.seriesLabel(), color = MaterialTheme.colorScheme.primary,
                fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(book.format.uppercase(), fontSize = 11.sp, letterSpacing = 1.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (place.started) {
                    Text("  ·  ${if (place.fraction >= .999f) "Finished" else "${(place.fraction * 100).toInt()}%"}",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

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
private fun ReadingScreen(book: Book, library: Library, initialStyle: ReadingStyle,
    onStyle: (ReadingStyle) -> Unit, onExit: () -> Unit, onRepair: () -> Unit) {
    var style by remember { mutableStateOf(initialStyle) }
    var place by remember { mutableStateOf(library.place(book.id)) }
    var surface by remember { mutableStateOf<ReaderSurface?>(null) }
    var circle by remember { mutableStateOf<Offset?>(null) }
    var panel by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    fun change(s: ReadingStyle) { style = s.normalized(); surface?.changeStyle(style) }
    BackHandler { if (panel != null) panel = null else if (circle != null) circle = null else onExit() }
    BoxWithConstraints(Modifier.fillMaxSize().background(if (style.dark) Color.Black else Color.White)) {
        val availableHeight = maxHeight
        // Use cutout insets, while keeping the ordinary page free of system bars and controls.
        key(retry) {
            AndroidView(factory = {
                ReaderSurface(context, book, library,
                    onTap = { x, y -> circle = Offset(x, y); panel = null },
                    onStyle = { s -> style = s; onStyle(s) }, onPlace = { place = it },
                    onProblem = { problem = it; loading = false }, onLoaded = { loading = false })
                    .also { surface = it }
            }, modifier = Modifier.fillMaxSize().displayCutoutPadding(),
                onRelease = { it.dispose() })
        }
        if (loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(30.dp), color = if (style.dark) Color.LightGray else Color.DarkGray, strokeWidth = 2.dp)
        }
        if (problem != null) {
            Column(Modifier.align(Alignment.Center).padding(28.dp)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(20.dp)).padding(24.dp)) {
                Text(book.title, fontSize = 21.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(12.dp))
                Text(problem!!, style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { problem = null; loading = true; retry++ }) { Text("Retry") }
                    if (surface?.accessDenied == true) TextButton(onClick = onRepair) { Text(if (book.phoneDiscovered) "Allow phone access" else "Restore folder access") }
                }
                TextButton(onClick = onExit) { Text("Back to books") }
            }
        }
        if (circle != null && problem == null) {
            val diameter = minOf(304.dp, maxWidth - 24.dp, maxHeight - 24.dp)
            val px = circle!!.x.dp.coerceIn(diameter / 2 + 12.dp, maxWidth - diameter / 2 - 12.dp)
            val py = circle!!.y.dp.coerceIn(diameter / 2 + 12.dp, maxHeight - diameter / 2 - 12.dp)
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { circle = null; panel = null } })
            if (panel == null) {
                SettingsCircle(Modifier.offset(x = px - diameter / 2, y = py - diameter / 2).size(diameter),
                    style, book.format, place,
                    onClose = { circle = null }, onLibrary = onExit,
                    onTheme = { change(style.copy(dark = !style.dark)) },
                    onFont = { change(style.copy(publisherFont = !style.publisherFont)) },
                    onFit = { change(style.copy(pdfZoom = 1f)); circle = null },
                    onPanel = { panel = it })
            } else {
                Column(Modifier.align(Alignment.Center).displayCutoutPadding().padding(20.dp).widthIn(max = 420.dp)
                    .heightIn(max = (availableHeight - 40.dp).coerceAtLeast(80.dp))
                    .clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface)
                    .clickable(enabled = false) {}.verticalScroll(rememberScrollState()).padding(22.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(when (panel) { "ink" -> "Text brightness"; "size" -> if (book.format == "pdf") "Page zoom" else "Text size"; else -> "${book.title}" },
                            fontSize = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { panel = null }) { Text("Back") }
                    }
                    when (panel) {
                        "ink" -> {
                            Text("${(style.ink * 100).roundToInt()}%", color = MaterialTheme.colorScheme.primary)
                            Slider(style.ink, { change(style.copy(ink = it)) }, valueRange = .3f..1f,
                                modifier = Modifier.semantics { contentDescription = "Text brightness" })
                            Text("Screen · ${(style.brightness * 100).roundToInt()}%", Modifier.padding(top = 12.dp))
                            Slider(style.brightness, { change(style.copy(brightness = it)) }, valueRange = .01f..1f,
                                modifier = Modifier.semantics { contentDescription = "Screen brightness" })
                            Text("Drag the left edge up or down while reading.", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        "size" -> {
                            val isPdf = book.format == "pdf"
                            Text(if (isPdf) "${(style.pdfZoom * 100).roundToInt()}%" else "${style.textSp.roundToInt()} sp",
                                color = MaterialTheme.colorScheme.primary)
                            Slider(if (isPdf) style.pdfZoom else style.textSp,
                                { change(if (isPdf) style.copy(pdfZoom = it) else style.copy(textSp = it)) },
                                valueRange = if (isPdf) 1f..4f else 12f..48f,
                                modifier = Modifier.semantics { contentDescription = if (isPdf) "Page zoom" else "Text size" })
                            Text(if (isPdf) "Pinch to zoom. Drag to move around the page. Return to 100% to swipe between pages."
                                else "Pinch the page to adjust text size.", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (isPdf) TextButton(onClick = { change(style.copy(pdfZoom = 1f)) }) { Text("Fit page") }
                        }
                        else -> {
                            Text(if (book.format == "pdf") "Page ${place.page + 1} of ${place.pages}"
                                else "Section ${place.chapter + 1} of ${place.chapters} · Page ${place.page + 1} of ${place.pages}",
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            if (book.format == "pdf") {
                                var target by remember { mutableFloatStateOf(place.page.toFloat()) }
                                Text("Page ${target.roundToInt() + 1}", Modifier.padding(top = 16.dp))
                                Slider(target, { target = it }, onValueChangeFinished = { surface?.jumpPdf(target.roundToInt()) },
                                    valueRange = 0f..(place.pages - 1).coerceAtLeast(1).toFloat(), enabled = place.pages > 1)
                            } else {
                                val chapters = surface?.chapterTitles().orEmpty()
                                val chapterList = rememberLazyListState(initialFirstVisibleItemIndex = place.chapter)
                                LazyColumn(state = chapterList,
                                    modifier = Modifier.heightIn(max = availableHeight * .6f).padding(top = 12.dp)) {
                                    items(chapters.indices.toList()) { index ->
                                        TextButton(onClick = { surface?.jumpChapter(index); panel = null; circle = null },
                                            modifier = Modifier.fillMaxWidth().semantics { selected = index == place.chapter }) {
                                            Text(chapters[index], modifier = Modifier.fillMaxWidth(),
                                                color = if (index == place.chapter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                fontWeight = if (index == place.chapter) FontWeight.Bold else FontWeight.Normal)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCircle(modifier: Modifier, style: ReadingStyle, format: String, place: Place,
    onClose: () -> Unit, onLibrary: () -> Unit, onTheme: () -> Unit, onFont: () -> Unit,
    onFit: () -> Unit, onPanel: (String) -> Unit) {
    val palette = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.clip(CircleShape).background(palette.surface)
        .border(1.dp, palette.outline.copy(alpha = .6f), CircleShape)) {
        val d = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            for (i in 0..5) {
                val angle = Math.toRadians((i * 60 - 120).toDouble())
                drawLine(palette.outline.copy(alpha = .35f),
                    Offset(center.x + cos(angle).toFloat() * r * .36f, center.y + sin(angle).toFloat() * r * .36f),
                    Offset(center.x + cos(angle).toFloat() * (r - 8), center.y + sin(angle).toFloat() * (r - 8)), strokeWidth = 1f)
            }
            drawCircle(palette.outline.copy(alpha = .35f), r * .36f, style = Stroke(1f))
        }
        val labels = listOf(if (style.dark) "Light" else "Dark", "Brightness",
            if (format == "pdf") "Zoom" else "Text size", "Books", "Contents",
            if (format == "pdf") "Fit page" else if (style.publisherFont) "Reader font" else "Book font")
        val actions = listOf(onTheme, { onPanel("ink") }, { onPanel("size") }, onLibrary,
            { onPanel("contents") }, if (format == "pdf") onFit else onFont)
        val glyphs = listOf(if (style.dark) "☼" else "☾", "◐", "Aa", "‹", "≡", if (format == "pdf") "↔" else "a")
        for (i in labels.indices) {
            val angle = Math.toRadians((i * 60 - 90).toDouble())
            val x = d / 2 + d * (.34f * cos(angle).toFloat())
            val y = d / 2 + d * (.34f * sin(angle).toFloat())
            Column(Modifier.offset(x = x - 44.dp, y = y - 30.dp).size(88.dp, 60.dp)
                .clip(RoundedCornerShape(14.dp)).clickable(onClick = actions[i])
                .semantics(mergeDescendants = true) { contentDescription = labels[i] },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(glyphs[i], fontSize = 24.sp, color = palette.primary, lineHeight = 27.sp)
                Text(labels[i], fontSize = 11.sp, maxLines = 1)
            }
        }
        Column(Modifier.align(Alignment.Center).size(d * .35f).clip(CircleShape).clickable(onClick = onClose)
            .semantics { contentDescription = "Close reading controls" },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("×", fontSize = 24.sp, color = palette.onSurfaceVariant, lineHeight = 26.sp)
            Text("${(place.fraction * 100).toInt()}%", fontSize = 11.sp, color = palette.onSurfaceVariant)
        }
    }
}

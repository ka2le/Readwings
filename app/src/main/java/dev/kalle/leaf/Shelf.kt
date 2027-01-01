package dev.kalle.leaf

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.*

internal val CollectionGutter = 20.dp
private val ShelfBookHeight = 172.dp
private val BoardHeight = 24.dp
private val SpineBaseWidth = 34.dp

private fun smooth(c: Float) = c * c * (3 - 2 * c)
internal fun shownAuthors(authors: List<String>) = authors.map { it.trim() }.filter {
    it.isNotEmpty() && !it.equals("Unknown", true) && !it.equals("Unknown author", true)
}

/** One book's place on the shelf for the current scroll position. */
internal class Placed(val index: Int, val left: Float, val width: Float, val height: Float,
    val spine: Float, val cover: Float, val theta: Float, val focus: Float) {
    fun top(baseline: Float, lift: Float) = baseline - height - lift * focus
    fun contains(point: Offset, baseline: Float, lift: Float): Boolean {
        val top = top(baseline, lift)
        return point.x >= left && point.x < left + width && point.y >= top && point.y < top + height
    }
}

/** Lays out the books around a fractional [pos]: the nearest one is pulled out and turned to show its cover. */
private fun layoutShelf(pos: Float, count: Int, looks: List<SpineLook>, viewport: Float, unitSpine: Float, unitHeight: Float, gap: Float,
    sectionStarts: Set<Int> = emptySet(), sectionGap: Float = 0f): List<Placed> {
    if (count == 0) return emptyList()
    val clamped = pos.coerceIn(0f, (count - 1).toFloat())
    val lo = max(0, floor(clamped).toInt() - 16); val hi = min(count - 1, floor(clamped).toInt() + 17)
    val result = ArrayList<Placed>(hi - lo + 1)
    var x = 0f
    for (i in lo..hi) {
        if (i > lo && i in sectionStarts) x += sectionGap
        val look = looks[i]
        val e = smooth((1 - abs(i - pos)).coerceIn(0f, 1f))
        val theta = (1 - e) * (PI.toFloat() / 2)
        val h = unitHeight * look.heightFactor
        val spine = unitSpine * look.widthFactor
        val cover = h * .68f
        val width = spine * sin(theta) + cover * cos(theta)
        val pad = gap * (1 + 8f * e)
        x += pad / 2
        result += Placed(i, x, width, h, spine, cover, theta, e)
        x += width + pad / 2
    }
    val a = floor(clamped).toInt(); val frac = clamped - a
    val pa = result.first { it.index == a }
    val pb = result.firstOrNull { it.index == a + 1 } ?: pa
    val focusX = (pa.left + pa.width / 2) * (1 - frac) + (pb.left + pb.width / 2) * frac
    // Rubber-band past either end.
    val overshoot = (pos - clamped) * unitSpine * 1.6f
    val shift = viewport / 2 - focusX - overshoot
    return result.map { Placed(it.index, it.left + shift, it.width, it.height, it.spine, it.cover, it.theta, it.focus) }
}

/** Something you can do to one book, offered when it is long-pressed on the shelf. */
internal class BookAction(val label: String, val run: () -> Unit)

/** A shelf of book spines you slide through. The centred book comes forward and shows its cover. */
@Composable
internal fun BookShelf(books: List<Book>, library: Library, scrollKey: String, revision: Int, haptics: Haptics,
    onOpen: (Book) -> Unit, modifier: Modifier = Modifier, actions: ((Book) -> List<BookAction>)? = null, seriesDepth: Int = 0,
    onFocused: ((Book) -> Unit)? = null, showDetails: Boolean = true, onBrowse: ((Book) -> Unit)? = null,
    differences: Map<String, TitleDifference> = emptyMap()) {
    val open by rememberUpdatedState(onOpen)
    val reportFocus by rememberUpdatedState(onFocused)
    // Every book that slides into the middle, live, so a shared panel can follow along.
    val browse by rememberUpdatedState(onBrowse)
    val bookActions by rememberUpdatedState(actions)
    if (books.isEmpty()) return
    val dark = MaterialTheme.colorScheme.background.luminance() < .3f
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer(cacheSize = 96)
    val wood = remember(dark) { woodFor(dark) }
    val ink = remember(dark) { inkFor(dark) }
    val looks = remember(books, dark) { books.map { spineLook(it.id, dark) } }
    val infos = remember(books, revision) { books.map(library::info) }
    val sectionPaths = remember(infos, seriesDepth) { infos.map { info -> info.seriesPath.drop(seriesDepth) } }
    val hasSections = sectionPaths.any { it.isNotEmpty() }
    val sectionStarts = remember(sectionPaths) { sectionPaths.indices.filter { index ->
        index == 0 || sectionPaths[index].map { it.name } != sectionPaths[index - 1].map { it.name }
    }.toSet() }
    var pos by remember(scrollKey, books.size) {
        mutableFloatStateOf(library.browseScroll("$scrollKey#shelf").first.coerceIn(0, books.lastIndex).toFloat())
    }
    var motion by remember { mutableStateOf<Job?>(null) }
    var menuFor by remember { mutableStateOf<Int?>(null) }
    // Covers arrive in the background; reading this redraws the books that just got dressed.
    var artVersion by remember { mutableIntStateOf(0) }
    val focused = pos.roundToInt().coerceIn(0, books.lastIndex)
    val unitSpine = with(density) { SpineBaseWidth.toPx() }
    val unitHeight = with(density) { ShelfBookHeight.toPx() }
    val gap = with(density) { 1.5.dp.toPx() }
    val sectionGap = with(density) { if (hasSections) 22.dp.toPx() else 0f }
    val lift = with(density) { 14.dp.toPx() }
    val gutter = with(density) { CollectionGutter.roundToPx() }
    fun visibleBooks(width: Float) = layoutShelf(pos, books.size, looks, width, unitSpine, unitHeight, gap, sectionStarts, sectionGap)
        .filter { it.left + it.width > gutter - 4 && it.left < width - gutter + 4 }
    // Measure colliding labels once, as their books come into view. Turning does not change the binding size.
    val labels = remember(infos, looks, differences, measurer) { mutableMapOf<Int, String>() }
    fun titleFor(p: Placed): String {
        val title = infos[p.index].title
        val difference = differences[title] ?: return title
        return labels.getOrPut(p.index) {
            editionLabel(title, difference) { candidate ->
                val split = '\n' in candidate
                val layout = measurer.measure(candidate, if (split) DoubleSpineTitle else SpineTitle,
                    maxLines = if (split) 2 else 1, constraints = Constraints(maxWidth = (p.height * .5f).toInt()))
                !layout.hasVisualOverflow && layout.size.height <= p.spine
            }
        }
    }
    fun look(index: Int) = looks[index].dressed(CoverArtCache.peek(books[index].cover), dark)

    LaunchedEffect(scrollKey, books.size) {
        snapshotFlow { pos.roundToInt().coerceIn(0, books.lastIndex) }.distinctUntilChanged().drop(1).collect { index ->
            haptics.play(view, Haptics.Kind.DETENT)
            library.saveBrowseScroll("$scrollKey#shelf", index, 0)
            books.getOrNull(index)?.let { browse?.invoke(it) }
        }
    }
    LaunchedEffect(focused, books) {
        // Nearest first, so the book in front is dressed before its neighbours.
        val order = (0..14).flatMap { listOf(focused + it, focused - it - 1) }
        for (i in order) {
            val book = books.getOrNull(i) ?: continue
            if (CoverArtCache.isKnown(book.cover)) continue
            if (withContext(Dispatchers.IO) { CoverArtCache.load(book.cover) } != null) artVersion++
        }
    }
    fun settle(target: Int, velocity: Float = 0f) {
        motion?.cancel()
        val destination = target.coerceIn(0, books.lastIndex)
        motion = scope.launch {
            animate(pos, destination.toFloat(), velocity,
                spring(dampingRatio = .8f, stiffness = 190f)) { value, _ -> pos = value }
            browse?.invoke(books[destination])
            reportFocus?.invoke(books[destination])
        }
    }
    val dragState = rememberDraggableState { delta ->
        val raw = pos - delta / (unitSpine * 1.15f)
        // Resist beyond the first and last book.
        pos = when {
            raw < 0f -> if (pos < 0f) pos - (delta / (unitSpine * 1.15f)) * .3f else raw
            raw > books.lastIndex -> if (pos > books.lastIndex) pos - (delta / (unitSpine * 1.15f)) * .3f else raw
            else -> raw
        }
    }
    val focusInfo = infos[focused]
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(ShelfBookHeight + 46.dp)
            // Books already overhang the board. Give input and drawing the same viewport,
            // including the collection margins but never the system insets.
            .layout { measurable, constraints ->
                val shelf = measurable.measure(constraints.offset(horizontal = gutter * 2))
                layout(shelf.width - gutter * 2, shelf.height) { shelf.place(-gutter, 0) }
            }
            .semantics {
                contentDescription = ui("Shelf. @1", focusInfo.title) + (shownAuthors(focusInfo.authors).firstOrNull()?.let { ui(" by @1", it) } ?: "") +
                    ui(". Book @1 of @2.", focused + 1, books.size) +
                    (sectionPaths[focused].takeIf { it.isNotEmpty() }?.joinToString(" › ", prefix = " Section: ".ui()) { it.label() } ?: "")
                customActions = listOf(
                    CustomAccessibilityAction("Next book".ui()) { settle(focused + 1); true },
                    CustomAccessibilityAction("Previous book".ui()) { settle(focused - 1); true }) +
                    (bookActions?.invoke(books[focused]).orEmpty().map { action ->
                        CustomAccessibilityAction(action.label) { action.run(); true } })
                onClick(label = ui("Read @1", focusInfo.title)) { reportFocus?.invoke(books[focused]); onOpen(books[focused]); true }
            }
            .draggable(dragState, Orientation.Horizontal,
                onDragStarted = { motion?.cancel(); menuFor = null },
                onDragStopped = { velocity ->
                    val units = -velocity / (unitSpine * 1.15f)
                    val projected = exponentialDecay<Float>(frictionMultiplier = 2.2f).calculateTargetValue(pos, units)
                    settle(projected.roundToInt(), units)
                })
            .pointerInput(scrollKey, books, looks, sectionStarts) {
                fun hitAt(point: Offset) = visibleBooks(size.width.toFloat())
                    .firstOrNull { it.contains(point, size.height - BoardHeight.toPx(), lift) }
                detectTapGestures(onLongPress = press@{ press ->
                    val hit = hitAt(press) ?: return@press
                    if (bookActions == null) return@press
                    haptics.play(view, Haptics.Kind.TOGGLE)
                    if (hit.index != pos.roundToInt()) settle(hit.index)
                    browse?.invoke(books[hit.index])
                    reportFocus?.invoke(books[hit.index])
                    menuFor = hit.index
                }, onTap = tap@{ tap ->
                    val hit = hitAt(tap) ?: return@tap
                    val current = pos.roundToInt()
                    if (hit.index == current && abs(pos - current) < .25f) { reportFocus?.invoke(books[hit.index]); open(books[hit.index]) }
                    else settle(hit.index)
                })
            }) {
            val dressed = artVersion // redraw as covers arrive
            if (dressed < 0) return@Canvas
            val baseline = size.height - BoardHeight.toPx()
            val boardLeft = gutter + 6.dp.toPx(); val boardRight = size.width - boardLeft
            drawWoodBoard(boardLeft, boardRight, baseline, wood, dark, seed = scrollKey.hashCode())
            val visible = visibleBooks(size.width)
            // Series runs are kept apart by a plain bookend; the caption below names the series.
            if (hasSections) for (p in visible) if (p.index > 0 && p.index in sectionStarts) {
                val x = p.left - sectionGap / 2
                if (x > boardLeft && x < boardRight) drawBookend(x, baseline, wood, dark)
            }
            val placed = visible.sortedBy { it.focus }
            for (p in placed) {
                val look = look(p.index)
                val art = CoverArtCache.peek(books[p.index].cover)
                val top = p.top(baseline, lift)
                // Contact shadow: tight on the shelf, softer as the book comes forward.
                drawOval(Color.Black.copy(alpha = (if (dark) .5f else .18f) * (.45f + .55f * p.focus)),
                    Offset(p.left - 4.dp.toPx() * p.focus, baseline - 2.5.dp.toPx()), Size(p.width + 8.dp.toPx() * p.focus, 5.dp.toPx() + 4.dp.toPx() * p.focus))
                val spineW = p.spine * sin(p.theta)
                val coverW = p.cover * cos(p.theta)
                if (spineW > .5f) drawSpine(look, art, infos[p.index], titleFor(p), p.left, top, spineW, p.height, p.spine, measurer,
                    shade = 1 - sin(p.theta))
                if (coverW > .5f) drawCover(look, infos[p.index], art?.image, p.left + spineW, top, coverW, p.height, p.cover,
                    measurer, shade = 1 - cos(p.theta), format = books[p.index].format)
            }
            // A bird from the icon keeps the end of the shelf company.
            visible.firstOrNull { it.index == books.lastIndex }?.let { last ->
                val x = last.left + last.width + 34.dp.toPx()
                if (x < boardRight - 22.dp.toPx()) drawBird(Offset(x, baseline - 58.dp.toPx()), 24.dp.toPx(), ink.copy(alpha = if (dark) .6f else .72f))
            }
        }
        Box(Modifier.fillMaxWidth()) {
            if (showDetails) AnimatedContent(focused, transitionSpec = {
                (fadeIn(tween(220, 60)) + slideInVertically(tween(260)) { it / 6 }) togetherWith (fadeOut(tween(120)))
            }, label = "focused book".ui(), modifier = Modifier.fillMaxWidth()) { index ->
                val i = index.coerceIn(0, books.lastIndex)
                val dressed = artVersion
                if (dressed >= 0) BookDetails(library.place(books[i].id), books[i].format, library.info(books[i]), look(i), isRead = library.isRead(books[i].id), seriesDepth = seriesDepth)
            }
            val menuIndex = menuFor
            DropdownMenu(menuIndex != null, { menuFor = null },
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(4.dp)) {
                val book = menuIndex?.let { books.getOrNull(it) }
                if (book != null) bookActions?.invoke(book).orEmpty().forEach { action ->
                    DropdownMenuItem({ Text(action.label) }, { menuFor = null; action.run() })
                }
            }
        }
    }
}

/** Series remain part of this shelf; only the changed branch needs another heading. */
@Composable
internal fun SeriesSectionHeading(parts: List<SeriesPart>, previous: List<SeriesPart>?) {
    if (parts.isEmpty() && previous == null) return
    val same = previous != null && parts.map { it.name } == previous.map { it.name }
    if (same) return
    val common = if (previous == null) 0 else parts.zip(previous).takeWhile { (a, b) -> a.name == b.name }.size
    val first = if (common >= parts.size) max(0, parts.lastIndex) else common
    Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp)) {
        if (parts.isEmpty()) Text("Standalone".ui(), style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
        else parts.drop(first).forEachIndexed { offset, part ->
            Text(part.label(), style = if (first + offset == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = ((first + offset) * 12).dp).semantics { heading() })
        }
    }
}

/** Outer series to inner, by name, ending with the book's place: "Mistborn · Wax and Wayne · Book 4". */
internal fun seriesLine(info: BookInfo, depth: Int): String {
    val names = info.seriesPath.map { it.name }
    if (names.isEmpty()) return ""
    return (names + listOfNotNull(info.bookNumber?.let { ui("Book @1", seriesNumber(it).decimalDisplay()) })).joinToString(" · ")
}

@Composable
private fun BookDetails(place: Place, format: String, info: BookInfo, look: SpineLook, isRead: Boolean, seriesDepth: Int = 0) {
    val colors = MaterialTheme.colorScheme
    val authors = shownAuthors(info.authors)
    val series = seriesLine(info, seriesDepth)
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(info.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        // A short brush mark in the book's own colour ties the words to the book above.
        Canvas(Modifier.padding(vertical = 7.dp).size(34.dp, 6.dp)) {
            drawPath(brushStroke(Offset(0f, size.height * .65f), Offset(size.width * .3f, size.height * .1f),
                Offset(size.width * .7f, size.height * .2f), Offset(size.width, size.height * .45f), size.height * .9f), look.color)
        }
        if (authors.isNotEmpty()) Text(authors.joinToString(", "), style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurface.copy(alpha = .82f), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        if (series.isNotEmpty()) Text(series, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Serif,
            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic), color = colors.onSurfaceVariant, maxLines = 2,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
        if (place.started || isRead) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (place.started && !isRead) ProgressPill(place.fraction, look.color, Modifier.width(64.dp))
            Text(place.progressLabel(format, isRead),
                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
internal fun ProgressPill(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier.height(6.dp)) {
        drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
        if (fraction > 0f) drawRoundRect(color, size = Size(max(size.height, size.width * fraction.coerceIn(0f, 1f)), size.height),
            cornerRadius = CornerRadius(size.height / 2))
    }
}

// ---------------------------------------------------------------- drawing books

private val SpineTitle = TextStyle(fontFamily = FontFamily.Serif, fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = .4.sp)
private val DoubleSpineTitle = SpineTitle.copy(lineHeight = SpineTitle.fontSize, textAlign = TextAlign.Center)
private val SpineAuthor = TextStyle(fontSize = 7.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.sp)

/** Draws a spine face [width] wide (it may be foreshortened from [full]), wrapped in its cover like a dust jacket. */
private fun DrawScope.drawSpine(look: SpineLook, art: CoverArt?, info: BookInfo, label: String, left: Float, top: Float, width: Float, height: Float, full: Float,
    measurer: androidx.compose.ui.text.TextMeasurer, shade: Float) {
    val r = 1.6.dp.toPx()
    withTransform({ translate(left, top); scale(width / full, 1f, pivot = Offset.Zero) }) {
        val body = Path().apply { addRoundRect(RoundRect(0f, 0f, full, height, CornerRadius(r), CornerRadius(r), CornerRadius(.6f), CornerRadius(.6f))) }
        clipPath(body) {
            drawRect(look.color)
            // The jacket's edge, stretched across the spine: real colour and texture from the front.
            art?.image?.let { image ->
                val strip = max(2, (image.width * .1f).roundToInt())
                drawImage(image, srcOffset = androidx.compose.ui.unit.IntOffset.Zero,
                    srcSize = androidx.compose.ui.unit.IntSize(strip, image.height),
                    dstOffset = androidx.compose.ui.unit.IntOffset.Zero,
                    dstSize = androidx.compose.ui.unit.IntSize(full.roundToInt(), height.roundToInt()),
                    alpha = .34f, filterQuality = FilterQuality.Low)
            }
            // A rounded spine: light from the left, falling away into the joint on the right.
            drawRect(Brush.horizontalGradient(0f to Color.White.copy(alpha = .16f), .3f to Color.Transparent,
                .78f to Color.Transparent, 1f to Color.Black.copy(alpha = .32f), startX = 0f, endX = full))
            drawRect(Color.Black.copy(alpha = .2f), size = Size(full, 1.2.dp.toPx()))
            drawMotif(look, full, height)
            if (width > 14.dp.toPx()) {
                fun vertical(text: String, style: TextStyle, start: Float, room: Float, lines: Int = 1) {
                    val layout = measurer.measure(text, style, maxLines = lines, overflow = TextOverflow.Ellipsis,
                        constraints = Constraints(maxWidth = max(1, room.toInt())))
                    val x = full / 2 + layout.size.height / 2f
                    val y = start + (room - layout.size.width) / 2
                    rotate(90f, pivot = Offset(x, y)) { drawText(layout, topLeft = Offset(x, y)) }
                }
                val split = label != info.title && '\n' in label
                val style = if (split) DoubleSpineTitle else SpineTitle
                vertical(label, style.copy(color = look.ink.copy(alpha = .9f)), height * .22f, height * .5f, if (split) 2 else 1)
                shownAuthors(info.authors).firstOrNull()?.substringAfterLast(' ')?.takeIf { it.isNotBlank() }?.let { surname ->
                    vertical(surname.uppercase(), SpineAuthor.copy(color = look.ink.copy(alpha = .7f)), height * .76f, height * .15f)
                }
            }
            if (shade > .01f) drawRect(Color.Black.copy(alpha = .28f * shade))
        }
    }
}

/** A small binder's ornament near the head of each spine and a thin band at the tail, in the cover's accent colour. */
private fun DrawScope.drawMotif(look: SpineLook, w: Float, h: Float) {
    val m = look.mark
    val cx = w / 2
    val hair = 1.dp.toPx()
    when (look.motif) {
        0 -> drawCircle(m, w * .17f, Offset(cx, h * .12f), style = Stroke(1.4.dp.toPx()))
        1 -> { drawRect(m, Offset(0f, h * .08f), Size(w, h * .05f)); drawRect(m, Offset(0f, h * .15f), Size(w, hair)) }
        2 -> for (k in 0..2) drawCircle(m, w * .075f, Offset(cx, h * (.08f + k * .04f)))
        3 -> drawPath(Path().apply { moveTo(cx, h * .07f); lineTo(cx + w * .18f, h * .115f); lineTo(cx, h * .16f)
            lineTo(cx - w * .18f, h * .115f); close() }, m)
        4 -> { drawRect(m, Offset(0f, h * .08f), Size(w, hair)); drawRect(m, Offset(0f, h * .105f), Size(w, hair))
            drawRect(m, Offset(0f, h * .13f), Size(w, hair)) }
        else -> drawPath(brushStroke(Offset(w * .2f, h * .14f), Offset(w * .35f, h * .08f), Offset(w * .65f, h * .08f),
            Offset(w * .82f, h * .12f), 2.2.dp.toPx()), m)
    }
    drawRect(m, Offset(0f, h * .94f), Size(w, hair))
}

private val CoverTitle = TextStyle(fontFamily = FontFamily.Serif, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
private val CoverAuthor = TextStyle(fontSize = 9.sp, letterSpacing = .8.sp, textAlign = TextAlign.Center)

internal inline fun coverTitleLines(count: Int, room: Float, lineBottom: (Int) -> Float): Int {
    var lines = count
    while (lines > 1 && lineBottom(lines - 1) > room) lines--
    return lines
}

/** Keep the usual jacket margins until a word splits, a line clips or the byline needs the space. */
private fun DrawScope.drawCoverLettering(info: BookInfo, look: SpineLook, measurer: TextMeasurer,
    full: Float, height: Float, badgeBottom: Float) {
    val margin = 12.dp.toPx()
    val hinge = full * .05f + 2.dp.toPx()
    val top = max(height * .17f, badgeBottom + 2.dp.toPx())
    val bottom = height - 4.dp.toPx()
    fun measure(text: String, style: TextStyle, pad: Float, lines: Int) = measurer.measure(text, style,
        maxLines = lines, overflow = TextOverflow.Ellipsis, constraints = Constraints(maxWidth = max(1, (full - 2 * pad).toInt())))

    var authorPad = margin
    val author = shownAuthors(info.authors).firstOrNull()?.uppercase()?.let { name ->
        val style = CoverAuthor.copy(color = look.ink.copy(alpha = .75f))
        val normal = measure(name, style, margin, 1)
        if (!normal.isLineEllipsized(0)) normal else {
            authorPad = hinge
            measure(name, style, authorPad, 1)
        }
    }
    val authorTop = bottom - (author?.size?.height ?: 0)
    val room = authorTop - top - if (author == null) 0f else 2.dp.toPx()
    val style = CoverTitle.copy(color = look.ink)
    var pad = margin
    var title = measure(info.title, style, pad, 4)
    val splitWord = (1 until title.lineCount).any { line ->
        val start = title.getLineStart(line)
        info.title.getOrNull(start - 1)?.isLetterOrDigit() == true && info.title.getOrNull(start)?.isLetterOrDigit() == true
    }
    if (splitWord || title.size.height > room || title.isLineEllipsized(title.lineCount - 1)) {
        pad = hinge
        title = measure(info.title, style, pad, 4)
    }
    val lines = coverTitleLines(title.lineCount, room) { title.getLineBottom(it) }
    if (lines != title.lineCount) title = measure(info.title, style, pad, lines)
    drawText(title, topLeft = Offset(pad, top))
    if (author != null) drawText(author, topLeft = Offset(authorPad, min(authorTop, top + title.size.height + 6.dp.toPx())))
}

private fun DrawScope.drawCover(look: SpineLook, info: BookInfo, image: ImageBitmap?, left: Float, top: Float, width: Float,
    height: Float, full: Float, measurer: androidx.compose.ui.text.TextMeasurer, shade: Float, format: String) {
    val r = 3.dp.toPx()
    withTransform({ translate(left, top); scale(width / full, 1f, pivot = Offset.Zero) }) {
        val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, full, height, CornerRadius(r))) }
        clipPath(shape) {
            val badge = measurer.formatLabel(format, look)
            if (image != null) {
                val scale = max(full / image.width, height / image.height)
                val w = image.width * scale; val h = image.height * scale
                drawImage(image, dstOffset = androidx.compose.ui.unit.IntOffset(((full - w) / 2).roundToInt(), ((height - h) / 2).roundToInt()),
                    dstSize = androidx.compose.ui.unit.IntSize(w.roundToInt(), h.roundToInt()), filterQuality = FilterQuality.Medium)
            } else {
                drawRect(look.color)
                // A generous version of the spine mark, then the title set like a serious hardback.
                drawCircle(look.mark.copy(alpha = .55f), full * .2f, Offset(full / 2, height * .74f), style = Stroke(2.dp.toPx()))
                drawRect(look.mark.copy(alpha = .7f), Offset(full * .18f, height * .12f), Size(full * .64f, 1.4.dp.toPx()))
                drawCoverLettering(info, look, measurer, full, height, 5.dp.toPx() + formatHeight(badge))
            }
            // Hinge groove and a little paper gloss.
            drawRect(Color.Black.copy(alpha = .14f), Offset(full * .05f, 0f), Size(1.5.dp.toPx(), height))
            drawRect(Brush.horizontalGradient(listOf(Color.White.copy(alpha = .16f), Color.Transparent), startX = 0f, endX = full * .5f))
            drawFormatBadge(badge, 5.dp.toPx(), 5.dp.toPx(), look)
            if (shade > .01f) drawRect(Color.Black.copy(alpha = .3f * shade))
        }
    }
}

private val BadgePad = 3.dp
private val BadgeIconHeight = 8.dp

private fun TextMeasurer.formatLabel(format: String, look: SpineLook) =
    measure(format.uppercase(), TextStyle(fontSize = 8.sp, fontWeight = FontWeight.Medium, color = look.color), maxLines = 1)

private fun Density.formatHeight(label: TextLayoutResult) =
    max(label.size.height.toFloat(), BadgeIconHeight.toPx()) + BadgePad.toPx() * 2

/** A format belongs to the file's cover, alongside the small document mark. */
private fun DrawScope.drawFormatBadge(label: TextLayoutResult, left: Float, top: Float, look: SpineLook) {
    val pad = BadgePad.toPx(); val iconW = 6.dp.toPx(); val iconH = BadgeIconHeight.toPx()
    val height = formatHeight(label)
    drawRoundRect(look.ink.copy(alpha = .94f), Offset(left, top), Size(label.size.width + iconW + pad * 4, height), CornerRadius(2.dp.toPx()))
    val x = left + pad; val y = top + (height - iconH) / 2
    val page = Path().apply {
        moveTo(x, y); lineTo(x + iconW * .65f, y); lineTo(x + iconW, y + iconH * .25f)
        lineTo(x + iconW, y + iconH); lineTo(x, y + iconH); close()
        moveTo(x + iconW * .65f, y); lineTo(x + iconW * .65f, y + iconH * .25f); lineTo(x + iconW, y + iconH * .25f)
    }
    drawPath(page, look.color, style = Stroke(.8.dp.toPx()))
    drawText(label, topLeft = Offset(left + iconW + pad * 3, top + (height - label.size.height) / 2))
}

/** A small run of spines that stands for a series, an author or a genre. */
@Composable
internal fun MiniShelf(books: List<Book>, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < .3f
    val board = MaterialTheme.colorScheme.outlineVariant
    val looks = remember(books, dark) { books.take(9).map { spineLook(it.id, dark) } }
    Canvas(modifier.size(width = 104.dp, height = 46.dp)) {
        val base = size.height - 3.dp.toPx()
        var x = size.width
        for (look in looks.reversed()) {
            val w = 9.dp.toPx() * look.widthFactor
            val h = 40.dp.toPx() * look.heightFactor
            x -= w + 1.5.dp.toPx()
            if (x < 0) break
            drawRoundRect(look.color, Offset(x, base - h), Size(w, h), CornerRadius(1.5.dp.toPx()))
            drawRect(look.shade, Offset(x + w * .78f, base - h), Size(w * .22f, h))
            drawRect(look.mark, Offset(x, base - h * .82f), Size(w * .78f, 1.2.dp.toPx()))
        }
        drawRoundRect(board, Offset(max(0f, x - 4.dp.toPx()), base), Size(size.width - max(0f, x - 4.dp.toPx()), 3.dp.toPx()), CornerRadius(1.5.dp.toPx()))
    }
}

/** A generated or real cover at a fixed size, for list rows. */
@Composable
internal fun CoverThumb(book: Book, info: BookInfo, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < .3f
    val look = remember(book.id, dark) { spineLook(book.id, dark) }
    val measurer = rememberTextMeasurer()
    val badge = measurer.formatLabel(book.format, look)
    val cover by produceState<ImageBitmap?>(CoverArtCache.peek(book.cover)?.image, book.cover) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            if (book.cover.isBlank()) null else runCatching { BitmapFactory.decodeFile(book.cover,
                BitmapFactory.Options().apply { inSampleSize = 4 })?.asImageBitmap() }.getOrNull()
        }
    }
    Box(modifier.shadow(3.dp, RoundedCornerShape(4.dp)).clip(RoundedCornerShape(4.dp)).background(look.color), contentAlignment = Alignment.Center) {
        val image = cover
        if (image != null) androidx.compose.foundation.Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(look.mark.copy(alpha = .7f), Offset(size.width * .2f, size.height * .14f), Size(size.width * .6f, 1.dp.toPx()))
                drawCircle(look.mark.copy(alpha = .5f), size.width * .18f, Offset(size.width / 2, size.height * .72f), style = Stroke(1.4.dp.toPx()))
            }
            val top = with(LocalDensity.current) { maxOf(18.dp, 3.dp + formatHeight(badge).toDp()) }
            Text(info.title, color = look.ink, fontFamily = FontFamily.Serif, fontSize = 10.sp, lineHeight = 12.sp,
                textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.TopCenter).padding(start = 6.dp, end = 6.dp, top = top))
        }
        Box(Modifier.fillMaxHeight().width(2.dp).align(Alignment.CenterStart).padding(start = 0.dp)
            .background(Color.Black.copy(alpha = .1f)))
        Canvas(Modifier.fillMaxSize()) { drawFormatBadge(badge, 3.dp.toPx(), 3.dp.toPx(), look) }
    }
}

@Composable
internal fun BookRow(book: Book, place: Place, info: BookInfo, showSeries: Boolean = true, modifier: Modifier = Modifier, showCover: Boolean = true,
    actionLabel: String? = null, isRead: Boolean = place.finished, titleLines: Int? = null, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .3f
    val look = remember(book.id, dark) { spineLook(book.id, dark) }
    val authors = shownAuthors(info.authors)
    Row(modifier.fillMaxWidth().clickable(onClickLabel = actionLabel ?: ui("Read @1", info.title), onClick = onOpen)
        .padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (showCover) CoverThumb(book, info, Modifier.width(60.dp).height(90.dp))
        Column(Modifier.weight(1f).padding(start = if (showCover) 18.dp else 0.dp)) {
            if (showSeries && info.seriesPath.isNotEmpty()) Text(info.seriesLabel(), color = colors.primary,
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 2.dp))
            val title = (info.bookNumber?.takeIf { !showSeries }?.let { "${seriesNumber(it).decimalDisplay()} · " } ?: "") + info.title
            if (titleLines != null) CurrentBookTitle(title, titleLines)
            else Text(title, style = MaterialTheme.typography.titleLarge, maxLines = if (showCover) 2 else 3, overflow = TextOverflow.Ellipsis)
            if (authors.isNotEmpty()) Text(authors.joinToString(", "), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (place.started || isRead) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (place.started) ProgressPill(place.fraction, look.color, Modifier.width(56.dp))
                Text(place.progressLabel(book.format, isRead),
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** An empty shelf with a cup of tea on it, and two books leaning on each other for company. */
@Composable
internal fun EmptyShelf(modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < .3f
    val wood = remember(dark) { woodFor(dark) }
    val cup = MaterialTheme.colorScheme.onSurfaceVariant
    val a = remember(dark) { spineLook("leaf-empty-a", dark) }
    val b = remember(dark) { spineLook("leaf-empty-c", dark) }
    Canvas(modifier.size(220.dp, 132.dp)) {
        val base = size.height - 24.dp.toPx()
        drawWoodBoard(0f, size.width, base, wood, dark, seed = 7)
        // Two books: one upright, one leaning against it.
        drawRoundRect(a.color, Offset(40.dp.toPx(), base - 92.dp.toPx()), Size(24.dp.toPx(), 92.dp.toPx()), CornerRadius(2.dp.toPx()))
        drawRect(a.shade, Offset(59.dp.toPx(), base - 92.dp.toPx()), Size(5.dp.toPx(), 92.dp.toPx()))
        drawRect(a.mark, Offset(40.dp.toPx(), base - 76.dp.toPx()), Size(19.dp.toPx(), 2.dp.toPx()))
        rotate(16f, pivot = Offset(66.dp.toPx(), base)) {
            drawRoundRect(b.color, Offset(66.dp.toPx(), base - 84.dp.toPx()), Size(22.dp.toPx(), 84.dp.toPx()), CornerRadius(2.dp.toPx()))
            drawRect(b.shade, Offset(83.dp.toPx(), base - 84.dp.toPx()), Size(5.dp.toPx(), 84.dp.toPx()))
            drawCircle(b.mark, 4.dp.toPx(), Offset(76.dp.toPx(), base - 66.dp.toPx()), style = Stroke(1.5.dp.toPx()))
        }
        // The teacup, with a curl of steam.
        val cx = 160.dp.toPx(); val top = base - 34.dp.toPx()
        val stroke = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val body = Path().apply {
            moveTo(cx - 22.dp.toPx(), top); lineTo(cx + 22.dp.toPx(), top)
            cubicTo(cx + 22.dp.toPx(), top + 26.dp.toPx(), cx + 12.dp.toPx(), top + 32.dp.toPx(), cx, top + 32.dp.toPx())
            cubicTo(cx - 12.dp.toPx(), top + 32.dp.toPx(), cx - 22.dp.toPx(), top + 26.dp.toPx(), cx - 22.dp.toPx(), top); close()
        }
        drawPath(body, cup, style = stroke)
        drawArc(cup, -80f, 160f, false, Offset(cx + 14.dp.toPx(), top + 5.dp.toPx()), Size(16.dp.toPx(), 14.dp.toPx()), style = stroke)
        drawLine(cup, Offset(cx - 30.dp.toPx(), base - 1.dp.toPx()), Offset(cx + 30.dp.toPx(), base - 1.dp.toPx()), 2.2.dp.toPx(), StrokeCap.Round)
        for (k in 0..1) {
            val sx = cx - 7.dp.toPx() + k * 13.dp.toPx()
            val steam = Path().apply {
                moveTo(sx, top - 6.dp.toPx())
                cubicTo(sx - 6.dp.toPx(), top - 12.dp.toPx(), sx + 6.dp.toPx(), top - 18.dp.toPx(), sx, top - 26.dp.toPx())
            }
            drawPath(steam, cup.copy(alpha = .55f), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

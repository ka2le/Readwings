package dev.kalle.leaf

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/** Whether the panel carries a small cover. Flip to false to keep it words only. */
internal const val CurrentBookCover = true

/** Tall enough for a two-line title, author, series and progress, so sliding a shelf never makes the list below jump. */
private val PanelHeight = 116.dp

/**
 * The one place the overview names a book: whichever book was last slid to on any shelf, or last read.
 * It stays between the top row and the shelves while they scroll. Tap it to read; the pen holds what
 * you can do to that book.
 */
@Composable
internal fun CurrentBookPanel(current: State<String?>, candidates: List<Book>, fallback: Book?, library: Library,
    revision: Int, menu: (Book) -> List<List<BookAction>>, onOpen: (Book) -> Unit, modifier: Modifier = Modifier,
    compact: Boolean = false, differences: Map<String, TitleDifference> = emptyMap()) {
    val id = current.value
    val book = candidates.firstOrNull { it.id == id } ?: fallback ?: return
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .3f
    // A shallow tray pressed into the paper: a shade deeper than the page, shadowed under its top
    // and left rims, catching a little light on the bottom rim.
    val tray = if (dark) Color(0xFF0E0A08) else colors.surfaceContainerHigh
    val rimShadow = Color.Black.copy(alpha = if (dark) .5f else .10f)
    val rimLight = Color.White.copy(alpha = if (dark) .05f else .75f)
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.fillMaxWidth().then(if (compact) Modifier else Modifier.padding(top = 8.dp, bottom = 10.dp))) {
        Box(Modifier.fillMaxWidth().clip(shape).background(tray).drawBehind {
            val top = 10.dp.toPx(); val side = 5.dp.toPx()
            drawRect(Brush.verticalGradient(listOf(rimShadow, Color.Transparent), endY = top), size = Size(size.width, top))
            drawRect(Brush.horizontalGradient(listOf(rimShadow.copy(alpha = rimShadow.alpha * .6f), Color.Transparent), endX = side),
                size = Size(side, size.height))
            drawRect(rimLight, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
        }.padding(start = 12.dp, end = 4.dp).padding(vertical = if (compact) 0.dp else 12.dp)) {
            if (compact) {
                val title = library.info(book).title
                Row(Modifier.fillMaxWidth().padding(end = 48.dp).heightIn(min = 48.dp)
                    .clickable(onClickLabel = ui("Read @1", title)) { onOpen(book) },
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(LeafIcons.Book, "current book".ui(), Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                    CompactBookTitle(title, differences[title])
                }
            } else AnimatedContent(book, contentKey = { it.id }, transitionSpec = {
                fadeIn(tween(200, 40)) togetherWith fadeOut(tween(90))
            }, label = "current book".ui()) { shown ->
                val info = remember(shown.id, revision) { library.info(shown) }
                val place = remember(shown.id, revision) { library.place(shown.id) }
                val read = remember(shown.id, revision) { library.isRead(shown.id) }
                val look = spineLook(shown.id, dark).dressed(CoverArtCache.peek(shown.cover), dark)
                val authors = shownAuthors(info.authors)
                val series = seriesLine(info, 0)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                    .clickable(onClickLabel = ui("Read @1", info.title)) { onOpen(shown) }
                    // Leave the top-right corner to the pen.
                    .padding(start = 2.dp, end = 44.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (CurrentBookCover) CoverThumb(shown, info, Modifier.padding(end = 16.dp).width(72.dp).height(108.dp))
                    Column(Modifier.weight(1f).heightIn(min = PanelHeight), verticalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            CurrentBookTitle(info.title, difference = differences[info.title])
                            if (authors.isNotEmpty()) Text(authors.joinToString(", "), style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface.copy(alpha = .82f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (series.isNotEmpty()) Text(series, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Serif,
                                fontStyle = FontStyle.Italic), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp))
                        }
                        // Progress gets the whole width now that it no longer shares a line.
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            ProgressPill(if (read) 1f else if (place.started) place.fraction else 0f, look.color, Modifier.weight(1f))
                            Text(place.progressLabel(shown.format, read),
                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(start = 10.dp))
                        }
                    }
                }
            }
            var open by remember { mutableStateOf(false) }
            Box(Modifier.align(Alignment.TopEnd)) {
                IconAction(ui("Edit @1", library.info(book).title), LeafIcons.Pen, { open = true }, tint = colors.onSurfaceVariant)
                DropdownMenu(open, { open = false }, containerColor = colors.surfaceContainerLow, shape = RoundedCornerShape(4.dp)) {
                    menu(book).filter { it.isNotEmpty() }.forEachIndexed { index, group ->
                        if (index > 0) HorizontalDivider(color = colors.outlineVariant)
                        group.forEach { action -> DropdownMenuItem({ Text(action.label) }, { open = false; action.run() }) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactBookTitle(title: String, difference: TitleDifference?) {
    val style = MaterialTheme.typography.titleMedium
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.padding(start = 8.dp)) {
        val label = if (difference == null) title else editionLabel(title, difference, middleEllipsis = true) {
            '\n' !in it && measurer.measure(it, style, maxLines = 1).size.width <= constraints.maxWidth
        }
        Text(label, Modifier.clearAndSetSemantics { text = AnnotatedString(title) }, style = style,
            maxLines = 1, softWrap = false, overflow = TextOverflow.MiddleEllipsis)
    }
}

/** Keep the allotted lines and preserve the ending that distinguishes similar volumes. */
@Composable
internal fun CurrentBookTitle(title: String, lines: Int = 2, difference: TitleDifference? = null) {
    val style = MaterialTheme.typography.titleLarge
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val layout = measurer.measure(title, style, maxLines = lines, constraints = Constraints(maxWidth = width))
        if (!layout.didOverflowHeight) {
            Text(title, style = style, maxLines = lines)
        } else {
            // Android supports start ellipsis only for a single line.
            Column(Modifier.clearAndSetSemantics { text = AnnotatedString(title) }) {
                Text(title.substring(0, layout.getLineEnd(lines - 2, visibleEnd = true)), style = style, maxLines = lines - 1)
                val last = cardLastLine(title, layout.getLineStart(lines - 1), difference) { candidate ->
                    measurer.measure(candidate, style, maxLines = 1).size.width <= width
                }
                Text(last, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.StartEllipsis)
            }
        }
    }
}

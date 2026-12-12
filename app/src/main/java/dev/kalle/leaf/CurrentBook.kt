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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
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
    revision: Int, menu: (Book) -> List<List<BookAction>>, onOpen: (Book) -> Unit, modifier: Modifier = Modifier) {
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
    Column(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp)) {
        Box(Modifier.fillMaxWidth().clip(shape).background(tray).drawBehind {
            val top = 10.dp.toPx(); val side = 5.dp.toPx()
            drawRect(Brush.verticalGradient(listOf(rimShadow, Color.Transparent), endY = top), size = Size(size.width, top))
            drawRect(Brush.horizontalGradient(listOf(rimShadow.copy(alpha = rimShadow.alpha * .6f), Color.Transparent), endX = side),
                size = Size(side, size.height))
            drawRect(rimLight, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
        }.padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
            AnimatedContent(book, contentKey = { it.id }, transitionSpec = {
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
                            Text(info.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (authors.isNotEmpty()) Text(authors.joinToString(", "), style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface.copy(alpha = .82f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (series.isNotEmpty()) Text(series, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Serif,
                                fontStyle = FontStyle.Italic), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp))
                        }
                        // Progress gets the whole width now that it no longer shares a line.
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            ProgressPill(if (read) 1f else if (place.started) place.fraction else 0f, look.color, Modifier.weight(1f))
                            Text(when { read -> "Read".ui(); place.started -> "${(place.fraction * 100).toInt()}%"; else -> "Not started".ui() },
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

package dev.kalle.leaf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

/** Two shallow arcs with a clear channel for the highlighted text and its drag handles. */
private fun actionArc(bend: Float, above: Boolean) = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    val cap = (h - bend) * .46f
    val top = if (above) bend else 0f
    val base = h - bend + top
    val curve = if (above) -bend * 2 else bend * 2
    moveTo(cap, top)
    quadraticTo(w / 2, top + curve, w - cap, top)
    cubicTo(w + cap * .32f, top + 2, w + cap * .32f, base - 2, w - cap, base)
    quadraticTo(w / 2, base + curve, cap, base)
    cubicTo(-cap * .32f, base - 2, -cap * .32f, top + 2, cap, top)
    close()
}

@Composable
internal fun SelectionMenu(anchor: SelectionAnchor, dark: Boolean, choose: (SelectionAction) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val caption = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.sp, textAlign = TextAlign.Center)
    val rows = if (anchor.short) listOf(
        listOf(SelectionAction.NARRATE, SelectionAction.NOTE, SelectionAction.COPY),
        listOf(SelectionAction.DEFINE, SelectionAction.SEARCH, SelectionAction.BLUND)
    ) else listOf(
        listOf(SelectionAction.NARRATE, SelectionAction.NOTE),
        listOf(SelectionAction.COPY, SelectionAction.BLUND)
    )
    val opening = remember { Animatable(0f) }
    LaunchedEffect(Unit) { opening.animateTo(1f, spring(dampingRatio = .84f, stiffness = 650f)) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val margin = 8.dp
        val columns = rows.first().size
        val actions = rows.flatten()
        val widest = actions.maxOf { measurer.measure(it.caption, caption).size.width }
        val cell = with(density) { maxOf(75.dp, widest.toDp() + 10.dp) }
        val width = minOf((maxWidth - margin * 2).coerceAtLeast(1.dp), cell * columns + 20.dp)
        // Give Comment extra space before breaking a word at a large font scale.
        val inner = (width - 20.dp).coerceAtLeast(columns.dp)
        val outerMin = with(density) {
            actions.filterIndexed { i, _ -> i % columns != 1 }
                .maxOf { measurer.measure(it.caption, caption).size.width }.toDp() + 8.dp
        }.coerceAtLeast(48.dp).coerceAtMost(inner / columns)
        val middle = minOf(cell, inner - outerMin * (columns - 1))
        fun columnWidth(i: Int) = if (i == 1) middle else (inner - middle) / (columns - 1)
        val tallest = actions.indices.maxOf { i ->
            val px = with(density) { (columnWidth(i % columns) - 5.dp).roundToPx().coerceAtLeast(1) }
            measurer.measure(actions[i].caption, caption, constraints = Constraints(maxWidth = px)).size.height
        }
        val rowHeight = 58.dp + with(density) { tallest.toDp() }
        val bend = if (columns == 3 && width >= 206.dp) 15.dp else 0.dp
        val arcHeight = rowHeight + bend
        val x = (maxWidth * anchor.centerX - width / 2).coerceIn(margin, maxOf(margin, maxWidth - margin - width))
        val top = maxHeight * anchor.top - 10.dp
        val bottom = maxHeight * anchor.bottom + 34.dp
        val roomAbove = top - margin
        val roomBelow = maxHeight - bottom - margin
        val split = roomAbove >= arcHeight && roomBelow >= arcHeight

        @Composable fun band(items: List<List<SelectionAction>>, y: Dp, height: Dp, above: Boolean) {
            val rise = if (split) bend else 0.dp
            val shape = if (rise > 0.dp) actionArc(with(density) { rise.toPx() }, above) else RoundedCornerShape(28.dp)
            Column(Modifier.absoluteOffset(x, y).size(width, height)
                .graphicsLayer {
                    alpha = opening.value.coerceIn(0f, 1f)
                    translationY = (1 - opening.value) * (if (above) 8.dp else (-8).dp).toPx()
                }
                .shadow(10.dp, shape).clip(shape).background(colors.surfaceContainer)
                .border(1.dp, colors.outlineVariant, shape)
                .verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
                for (row in items) {
                    Row(Modifier.fillMaxWidth().height(rowHeight + rise)) {
                        row.forEachIndexed { index, action ->
                            val outer = index != row.size / 2
                            val drop = if (outer == above) rise * .81f else 0.dp
                            Column(Modifier.weight(columnWidth(index).value).offset(y = drop).height(rowHeight)
                                .clip(RoundedCornerShape(22.dp))
                                .clickable(role = Role.Button) { choose(action) }
                                .semantics(mergeDescendants = true) { contentDescription = action.label.ui() }
                                .padding(horizontal = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center) {
                                WheelDisc(action.icon, action.accent, dark, 38.dp)
                                Text(action.caption, style = caption, color = colors.onSurface, modifier = Modifier.padding(top = 3.dp))
                            }
                        }
                    }
                }
            }
        }

        if (split) {
            band(listOf(rows.first()), top - arcHeight, arcHeight, true)
            band(listOf(rows.last()), bottom, arcHeight, false)
        } else {
            // At a page edge keep both rows together on the free side. A nearly full-page
            // selection may require covering its middle, leaving its endpoints reachable.
            val above = roomAbove >= roomBelow
            val room = maxOf(roomAbove, roomBelow)
            val inside = room < rowHeight
            val height = minOf(rowHeight * 2, if (inside) (maxHeight - margin * 2).coerceAtLeast(1.dp) else room)
            val y = if (inside) (maxHeight - height) / 2 else if (above) top - height else bottom
            band(rows, y, height, above)
        }
    }
}

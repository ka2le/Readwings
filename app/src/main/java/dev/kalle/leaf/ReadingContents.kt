package dev.kalle.leaf

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private fun percentage(value: Float) = ((value * 1000).roundToInt() / 10f).toString().removeSuffix(".0").decimalDisplay()
private fun String.validPercent() = replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() && it in 0f..100f }

// A tap on the painted handle can map to a different percentage even at its rounded
// pixel center. Leave down and movement to Slider; consume only a tap's release.
private fun Modifier.ignoreThumbTap() = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown()
        // Compose expands the thumb's touch area over the neighboring track.
        if (down.position.x in 0f..size.width.toFloat()) waitForUpOrCancellation()?.consume()
    }
}

/** Select after the first tap places its cursor. Later taps and arrow keys edit normally. */
@Composable
private fun jumpField(display: String, focused: Boolean, edited: Boolean): MutableState<TextFieldValue> {
    val field = remember { mutableStateOf(TextFieldValue(display)) }
    LaunchedEffect(display, edited, field.value.text) {
        if (!edited && field.value.text != display) field.value = TextFieldValue(display)
    }
    LaunchedEffect(focused) {
        if (focused) field.value = field.value.copy(selection = TextRange(0, field.value.text.length))
    }
    return field
}

/** One navigation surface; page numbers follow the reader's current pagination. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingContents(place: Place, isPdf: Boolean, chapters: List<String>, availableHeight: Dp,
    onPage: (Int) -> Unit, onProgress: (Float) -> Unit, onChapter: (Int) -> Unit,
    bookPages: BookPages = BookPages(), onRetryPages: () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val totalPages=if(isPdf) place.pages else bookPages.total
    val currentPage=if(isPdf) place.page+1 else bookPages.page(place.chapter,place.page)
    var percentFocused by remember { mutableStateOf(false) }
    var pageFocused by remember { mutableStateOf(false) }
    var percentEdited by remember { mutableStateOf(false) }
    var pageEdited by remember { mutableStateOf(false) }
    val displayedPercent = percentage(place.fraction)
    var percentField by jumpField(displayedPercent, percentFocused, percentEdited)
    var pageField by jumpField(currentPage?.toString().orEmpty(), pageFocused, pageEdited)
    val percent = percentField.text
    val page = pageField.text
    val fieldColors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent, errorContainerColor = Color.Transparent)
    val percentValue = percent.validPercent()
    val pageValue = page.toIntOrNull()?.takeIf { totalPages!=null && it in 1..totalPages }
    fun finish() {
        // Clearing a selection can synchronously send the old text back to onValueChange.
        // Release focus before marking both fields ready to follow the reader again.
        focus.clearFocus()
        keyboard?.hide()
        percentEdited = false
        pageEdited = false
    }
    fun goPercent() {
        val value = percentField.text.validPercent() ?: return
        // A rounded PDF readout (e.g. 41.7% at page 5/12) can lie just inside the next page.
        if (!isPdf || value != displayedPercent.validPercent()) onProgress(value / 100)
        finish()
    }
    fun goPage() { pageField.text.toIntOrNull()?.takeIf { totalPages!=null && it in 1..totalPages }?.let { onPage(it - 1); finish() } }

    TextField(percentField, {
        if (it.text != percentField.text) percentEdited = true
        percentField = it
    }, modifier = Modifier.fillMaxWidth().onFocusChanged { percentFocused = it.isFocused }
        .semantics {
            contentDescription = "Book percentage".ui()
            if (!isPdf && !bookPages.ready) stateDescription = "Estimated by section".ui()
        }, colors = fieldColors,
        label = { Text("Book position".ui()) }, suffix = { Text("%") }, singleLine = true,
        prefix = if (!isPdf && !bookPages.ready) ({ Text("≈") }) else null,
        isError = percent.isNotEmpty() && percentValue == null,
        supportingText = if (percentValue == null && percent.isNotEmpty()) ({ Text("Enter 0–100".ui()) })
            else null,
        trailingIcon = if (percentValue != null && (percentFocused || percent != displayedPercent)) ({
            TextButton(onClick = ::goPercent,
                modifier = Modifier.semantics { contentDescription = "Go to percentage".ui() }) { Text("Go".ui()) }
        }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { goPercent() }))
    val sliderInteractions = remember { MutableInteractionSource() }
    Slider((percentValue ?: (place.fraction * 100)).coerceIn(0f, 100f), {
        percentEdited = true
        percentField = TextFieldValue(percentage(it / 100))
    },
        onValueChangeFinished = ::goPercent, valueRange = 0f..100f,
        interactionSource = sliderInteractions,
        thumb = { SliderDefaults.Thumb(sliderInteractions, if (isPdf) Modifier.ignoreThumbTap() else Modifier) },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Book position slider".ui() })
    TextField(pageField, {
        if (it.text != pageField.text) pageEdited = true
        pageField = it
    }, modifier = Modifier.fillMaxWidth().onFocusChanged { pageFocused = it.isFocused }
        .semantics { contentDescription = if(isPdf) "Page number".ui() else "Book page number".ui() },
        colors = fieldColors,
        label = { Text(if(isPdf) "Page".ui() else "Book page".ui()) },
        suffix = if(totalPages!=null) ({ Text("/ $totalPages") }) else null, singleLine = true, enabled=totalPages!=null,
        isError = totalPages!=null && page.isNotEmpty() && pageValue == null,
        supportingText = when {
            !isPdf && totalPages==null -> ({ Text(if(bookPages.error!=null) "Book page count unavailable".ui() else ui("Counting book pages · @1/@2", bookPages.counted, chapters.size)) })
            pageValue==null && page.isNotEmpty() -> ({ Text(ui("Enter 1–@1", totalPages)) })
            else -> null
        },
        trailingIcon = if (pageValue != null && (pageFocused || page != currentPage?.toString())) ({
            TextButton(onClick = ::goPage,
                modifier = Modifier.semantics { contentDescription = "Go to page".ui() }) { Text("Go".ui()) }
        }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { goPage() }))

    if(!isPdf && bookPages.error!=null) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(bookPages.error.messageText(),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=colors.error)
        TextButton(onClick=onRetryPages) { Text("Retry".ui()) }
    }
    if (!isPdf && chapters.isNotEmpty()) {
        val chapterList = rememberLazyListState(initialFirstVisibleItemIndex = place.chapter.coerceIn(chapters.indices))
        LaunchedEffect(place.chapter) { chapterList.animateScrollToItem(place.chapter.coerceIn(chapters.indices)) }
        val pageWidth = maxOf(42.dp, with(LocalDensity.current) { (((bookPages.total?.toString()?.length ?: 4) + 2) * 7).sp.toDp() })
        LazyColumn(state = chapterList, modifier = Modifier.fillMaxWidth()
            .heightIn(max = availableHeight * .48f).padding(top = 6.dp)) {
            items(chapters.indices.toList(), key = { it }) { index ->
                val current = index == place.chapter
                val startPage = bookPages.page(index, 0)
                val start = chapterStartPercent(startPage?.minus(1) ?: index, bookPages.total ?: chapters.size).decimalDisplay()
                Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).clip(RoundedCornerShape(7.dp))
                    .background(if (current) colors.primaryContainer else Color.Transparent)
                    .clickable { finish(); onChapter(index) }.semantics {
                        selected = current
                        contentDescription = ui("@1, page @2", chapters[index], startPage?.toString() ?: "being counted".ui())
                        stateDescription = ui("Starts at @1% of book", start)
                    }.padding(start = 4.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(chapters[index], modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 18.sp),
                        color = if (current) colors.onPrimaryContainer else colors.onSurface,
                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
                    Text(ui("p.@1", startPage?.toString() ?: "…"), modifier = Modifier.padding(start = 8.dp).width(pageWidth),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp), textAlign = TextAlign.End, maxLines = 1,
                        color = if (current) colors.onPrimaryContainer else colors.onSurfaceVariant)
                    Text("$start%", modifier = Modifier.padding(start = 8.dp).widthIn(min = 42.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp), textAlign = TextAlign.End, maxLines = 1,
                        color = if (current) colors.onPrimaryContainer else colors.onSurfaceVariant)
                }
            }
        }
    }
}

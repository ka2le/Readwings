package dev.kalle.leaf

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.roundToInt

@Composable
internal fun ScreenBrightnessControl(brightness: Float, onBrightness: (Float) -> Unit, label: String = "Brightness".ui()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text("${(brightness * 100).roundToInt()}%", color = MaterialTheme.colorScheme.primary)
    }
    Slider(brightness, onBrightness, valueRange = .01f..1f,
        modifier = Modifier.semantics { contentDescription = "Screen brightness".ui() })
}

/** One tap and accessibility target for the entire preference, including its label. */
@Composable
internal fun SettingsSwitch(title: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .toggleable(checked, role = Role.Switch, onValueChange = change)
        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(vertical = 6.dp), style = MaterialTheme.typography.titleMedium)
        Switch(checked, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
    }
}

/** The page-turn and touch settings. Lives in Settings, and opens from the reading wheel's cog. */
@Composable
internal fun ReadingFeelContent(feel: ReadingFeel, haptics: Haptics, onFeel: (ReadingFeel) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    var turnsOpen by remember { mutableStateOf(false) }
    Column {
        SettingsSwitch("Fullscreen reading".ui(), feel.fullscreen) { onFeel(feel.copy(fullscreen = it)) }
        SettingsSwitch("Vibration".ui(), feel.haptics) { enabled ->
            onFeel(feel.copy(haptics = enabled))
            if (enabled) haptics.play(view, Haptics.Kind.TOGGLE)
        }
        Box {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { turnsOpen = true }
                .semantics { contentDescription = "Page turn".ui(); stateDescription = feel.turn.label.ui() }, verticalAlignment = Alignment.CenterVertically) {
                Text("Page turn".ui(), Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.titleMedium)
                Text(feel.turn.label.ui(), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Icon(LeafIcons.Expand, null, Modifier.padding(start = 8.dp).size(20.dp), tint = colors.onSurfaceVariant)
            }
            DropdownMenu(turnsOpen, { turnsOpen = false }) {
                TurnStyle.entries.forEach { option ->
                    DropdownMenuItem(text = { Text(option.label.ui()) }, onClick = {
                        turnsOpen = false
                        if (option != feel.turn) { haptics.play(view, Haptics.Kind.TOGGLE); onFeel(feel.copy(turn = option)) }
                    }, modifier = Modifier.semantics { selected = feel.turn == option; role = Role.RadioButton })
                }
            }
        }
        if (feel.turn != TurnStyle.INSTANT) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Turn duration".ui(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("${feel.turnMillis} ms", color = colors.primary)
            }
            var lastName by remember { mutableStateOf(feel.speedName) }
            Slider(feel.speed, { value ->
                val next = feel.copy(speed = value)
                if (next.speedName != lastName) { lastName = next.speedName; haptics.play(view, Haptics.Kind.DETENT) }
                onFeel(next)
            }, modifier = Modifier.semantics {
                contentDescription = "Turn duration".ui(); stateDescription = ui("@1 milliseconds", feel.turnMillis)
            })
        }
        LanguageChoices(haptics)
        DefinitionSettings()
    }
}

@Composable
private fun LanguageChoices(haptics: Haptics) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val view = LocalView.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val reveal = remember { BringIntoViewRequester() }
    val colors = MaterialTheme.colorScheme
    val options = listOf("en" to "English", "sv" to "Svenska")
    val current = options.first { it.first == AppLanguage.locale.language }.second
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { expanded = !expanded }
        .semantics { stateDescription = if (expanded) "Expanded".ui() else "Collapsed".ui() },
        verticalAlignment = Alignment.CenterVertically) {
        Text("App language".ui(), Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.titleMedium)
        if (!expanded) Text(current, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Icon(if (expanded) LeafIcons.Collapse else LeafIcons.Expand, null,
            Modifier.padding(start = 8.dp).size(20.dp), tint = colors.onSurfaceVariant)
    }
    if (expanded) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            reveal.bringIntoView()
        }
        Row(Modifier.fillMaxWidth().bringIntoViewRequester(reveal).selectableGroup()) {
            options.forEach { (code, name) ->
                val selected = code == AppLanguage.locale.language
                Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).selectable(selected, role = Role.RadioButton) {
                    if (!selected) {
                        haptics.play(view, Haptics.Kind.TOGGLE)
                        AppLanguage.select(context, code)
                    }
                }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected, onClick = null)
                    Text(name, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, letterSpacing = 1.4.sp,
        color = MaterialTheme.colorScheme.primary, modifier = modifier.padding(bottom = 10.dp))
}

internal typealias CollectionSettings = @Composable ((@Composable () -> Unit)?, @Composable () -> Unit) -> Unit

private enum class Group(val title: String, val icon: ImageVector) {
    READING("Reading", LeafIcons.Book),
    AUDIO("Audiobook", LeafIcons.Audio),
    COLLECTION("Collection", LeafIcons.Shelf),
    FILES("Files & folders", LeafIcons.Folder),
    WISHES("Books to get", LeafIcons.Checklist)
}

@Composable
private fun GroupHeader(group: Group, expanded: Boolean, availableHeight: Float, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val bring = remember { BringIntoViewRequester() }
    var reveal by remember { mutableStateOf(false) }
    var height by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    LaunchedEffect(reveal, expanded) {
        if (reveal) {
            // Wait for the previous section to disappear before locating the new header.
            withFrameNanos { }
            val room = (availableHeight - height).coerceAtLeast(0f)
            val preview = if (expanded) with(density) { 108.dp.toPx().coerceAtMost(room) } else 0f
            bring.bringIntoView(Rect(0f, 0f, 1f, height + preview))
            reveal = false
        }
    }
    HorizontalDivider(color = colors.outlineVariant)
    Row(Modifier.fillMaxWidth().bringIntoViewRequester(bring).onSizeChanged { height = it.height }
        .clickable(role = Role.Button) { toggle(); reveal = true }
        .semantics { heading(); stateDescription = if (expanded) "Expanded".ui() else "Collapsed".ui() }
        .heightIn(min = 54.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(group.icon, null, Modifier.size(22.dp), tint = colors.primary)
        Text(group.title.ui(), Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.titleMedium,
            color = if (expanded) colors.primary else colors.onSurface)
        Icon(if (expanded) LeafIcons.Collapse else LeafIcons.Expand, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
    }
}

/** The collection's Settings: appearance plus reading feel. */
@Composable
internal fun SettingsScreen(feel: ReadingFeel, dark: Boolean, haptics: Haptics, library: Library, onFeel: (ReadingFeel) -> Unit,
    brightness: Float, onBrightness: (Float) -> Unit, onDark: (Boolean) -> Unit, onBack: () -> Unit, collection: (@Composable () -> Unit)?,
    files: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    var open by rememberSaveable { mutableStateOf<Group?>(Group.READING) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var controlsPhone by remember { mutableStateOf(PhoneBrightness.allowed(library.context)) }
    LifecycleResumeEffect(library) {
        controlsPhone = PhoneBrightness.allowed(library.context)
        onPauseOrDispose { }
    }
    val scroll = rememberScrollState()
    var viewport by remember { mutableStateOf(Rect.Zero) }
    Column(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val ime = WindowInsets.ime
            val density = LocalDensity.current
            if (ime.getBottom(density) > 0) {
                IconAction("Hide keyboard".ui(), LeafIcons.Back, { keyboard?.hide() })
            } else IconAction("Back to books".ui(), LeafIcons.Back, onBack)
            Text("Settings".ui(), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 4.dp))
        }
        Column(Modifier.weight(1f).align(Alignment.CenterHorizontally).widthIn(max = 640.dp).fillMaxWidth().onGloballyPositioned { viewport = it.boundsInRoot() }
            .verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            SettingsSwitch("Night mode".ui(), dark) {
                haptics.play(view, Haptics.Kind.TOGGLE)
                onDark(it)
            }
            Spacer(Modifier.height(8.dp))
            ScreenBrightnessControl(brightness, onBrightness)
            if (controlsPhone) Text("Also changes phone brightness; adaptive brightness is off.".ui(),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Group.entries.forEach { group ->
                if (group == Group.COLLECTION && collection == null) return@forEach
                key(group) {
                    val expanded = open == group
                    GroupHeader(group, expanded, viewport.height) {
                        if (open == Group.WISHES) { focus.clearFocus(); keyboard?.hide() }
                        open = if (expanded) null else group
                    }
                    if (expanded || group == Group.AUDIO || group == Group.WISHES) {
                        Column(if (group == Group.WISHES) Modifier else Modifier.padding(start = 34.dp, bottom = if (expanded) 8.dp else 0.dp)) {
                            when (group) {
                                Group.READING -> ReadingFeelContent(feel, haptics, onFeel)
                                Group.AUDIO -> AudiobookSettings(AudioModels.get(library.context), divider = false, expanded = expanded)
                                Group.COLLECTION -> collection?.invoke()
                                Group.FILES -> files()
                                Group.WISHES -> BooksToGet(library, scroll, viewport, expanded)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A settings action named where it is used. */
@Composable
internal fun SettingsRow(title: String, enabled: Boolean = true, navigates: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = .38f))
        if (navigates && enabled) Icon(LeafIcons.Back, null, Modifier.size(20.dp).rotate(180f), tint = colors.onSurfaceVariant)
    }
}

/** A 48 dp icon target with touch/keyboard help and an accessible name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IconAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit,
    enabled: Boolean = true, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface) {
    TooltipBox(positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } }, state = rememberTooltipState()) {
        // Use foundation button semantics: Material's childSemantics can invalidate an
        // already detached icon when contextual selection controls are removed.
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = if (enabled) tint else tint.copy(alpha = .38f))
        }
    }
}

package dev.kalle.leaf

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
internal fun ScreenBrightnessControl(brightness: Float, onBrightness: (Float) -> Unit, label: String = "Brightness") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text("${(brightness * 100).roundToInt()}%", color = MaterialTheme.colorScheme.primary)
    }
    Slider(brightness, onBrightness, valueRange = .01f..1f,
        modifier = Modifier.semantics { contentDescription = "Screen brightness" })
}

/** The page-turn and touch settings. Lives in Settings, and opens from the reading wheel's cog. */
@Composable
internal fun ReadingFeelContent(feel: ReadingFeel, haptics: Haptics, onFeel: (ReadingFeel) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    var turnsOpen by remember { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min=52.dp), verticalAlignment=Alignment.CenterVertically) {
            Text("Fullscreen reading", Modifier.weight(1f), style=MaterialTheme.typography.titleMedium)
            Switch(feel.fullscreen, { onFeel(feel.copy(fullscreen=it)) },
                modifier=Modifier.semantics { contentDescription="Fullscreen reading" })
        }
        Box {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { turnsOpen = true }
                .semantics { contentDescription = "Page turn"; stateDescription = feel.turn.label }, verticalAlignment = Alignment.CenterVertically) {
                Text("Page turn", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(feel.turn.label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Icon(LeafIcons.Expand, null, Modifier.padding(start = 8.dp).size(18.dp), tint = colors.onSurfaceVariant)
            }
            DropdownMenu(turnsOpen, { turnsOpen = false }) {
                TurnStyle.entries.forEach { option ->
                    DropdownMenuItem(text = { Text(option.label) }, onClick = {
                        turnsOpen = false
                        if (option != feel.turn) { haptics.play(view, Haptics.Kind.TOGGLE); onFeel(feel.copy(turn = option)) }
                    }, modifier = Modifier.semantics { selected = feel.turn == option; role = Role.RadioButton })
                }
            }
        }
        if (feel.turn != TurnStyle.INSTANT) {
            Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Turn duration", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("${feel.turnMillis} ms", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            var lastName by remember { mutableStateOf(feel.speedName) }
            Slider(feel.speed, { value ->
                val next = feel.copy(speed = value)
                if (next.speedName != lastName) { lastName = next.speedName; haptics.play(view, Haptics.Kind.DETENT) }
                onFeel(next)
            }, modifier = Modifier.semantics {
                contentDescription = "Turn duration"; stateDescription = "${feel.turnMillis} milliseconds"
            })
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Vibration", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconAction(if (feel.haptics) "Vibration on" else "Vibration off",
                if (feel.haptics) LeafIcons.Vibration else LeafIcons.VibrationOff, onClick = {
                    val next = !feel.haptics
                    onFeel(feel.copy(haptics = next))
                    if (next) haptics.play(view, Haptics.Kind.TOGGLE)
                }, tint = if (feel.haptics) colors.primary else colors.onSurfaceVariant, toggled = feel.haptics)
        }
    }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, letterSpacing = 1.4.sp,
        color = MaterialTheme.colorScheme.primary, modifier = modifier.padding(bottom = 10.dp))
}

/** The collection's Settings: appearance plus reading feel. */
@Composable
internal fun SettingsScreen(feel: ReadingFeel, dark: Boolean, haptics: Haptics, library: Library, onFeel: (ReadingFeel) -> Unit,
    brightness: Float, onBrightness: (Float) -> Unit, onDark: (Boolean) -> Unit, onBack: () -> Unit, onFindBooks: () -> Unit, findingBooks: Boolean = false,
    extras: (@Composable ColumnScope.() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val scroll = rememberScrollState()
    var viewport by remember { mutableStateOf(Rect.Zero) }
    Column(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction("Back to books", LeafIcons.Back, onBack)
            Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 4.dp))
        }
        Column(Modifier.weight(1f).fillMaxWidth().widthIn(max = 640.dp).onGloballyPositioned { viewport = it.boundsInRoot() }
            .verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            BooksToGet(library, scroll, viewport)
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(colors.surfaceContainer).padding(4.dp)) {
                listOf(false to "Day", true to "Night").forEach { (value, label) ->
                    val chosen = dark == value
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (chosen) colors.surface else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable { if (!chosen) { haptics.play(view, Haptics.Kind.TOGGLE); onDark(value) } }
                        .semantics { role = Role.RadioButton; selected = chosen }.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (value) LeafIcons.Moon else LeafIcons.Sun, null, Modifier.size(18.dp),
                            tint = if (chosen) colors.primary else colors.onSurfaceVariant)
                        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp),
                            color = if (chosen) colors.onSurface else colors.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            ScreenBrightnessControl(brightness, onBrightness)
            Spacer(Modifier.height(24.dp))
            ReadingFeelContent(feel, haptics, onFeel)
            AudiobookSettings(AudioModels.get(library.context))
            if (extras != null) extras()
            else TextButton(onClick = onFindBooks, enabled = !findingBooks, modifier = Modifier.padding(top = 24.dp)) {
                Icon(LeafIcons.Search, null, Modifier.size(20.dp))
                Text(if (findingBooks) "Finding books…" else "Find EPUBs on this phone", Modifier.padding(start = 10.dp))
            }
        }
    }
}

/** A settings action named where it is used. */
@Composable
internal fun SettingsRow(title: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp).padding(vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = .38f))
    }
}

/** A 48 dp icon target with touch/keyboard help and an accessible name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IconAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit,
    enabled: Boolean = true, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface, toggled: Boolean? = null) {
    TooltipBox(positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } }, state = rememberTooltipState()) {
        // Use foundation button semantics: Material's childSemantics can invalidate an
        // already detached icon when contextual selection controls are removed.
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, role = if (toggled == null) Role.Button else Role.Switch, onClick = onClick)
            .semantics {
                contentDescription = label
                if (toggled != null) { toggleableState = ToggleableState(toggled); stateDescription = if (toggled) "On" else "Off" }
            }, contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = if (enabled) tint else tint.copy(alpha = .38f))
        }
    }
}

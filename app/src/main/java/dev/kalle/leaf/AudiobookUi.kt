package dev.kalle.leaf

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Shared verbatim by the overview Settings and the wheel's Settings popup. */
@Composable
internal fun AudiobookSettings(models: AudioModels,divider: Boolean=true, expanded: Boolean=true) {
    val state by models.state.collectAsState()
    val context=LocalContext.current
    val folder=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(models::chooseFolder) }
    var voicesOpen by remember { mutableStateOf(false) }
    var downloadsOpen by remember { mutableStateOf(false) }
    var linkError by remember { mutableStateOf<String?>(null) }
    val chooseFolder={ folder.launch(state.folder?.let(Uri::parse) ?: Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload")) }
    if(!expanded) {
        // Keep the launcher and ongoing operation available even under the folded header.
        AudiobookStatus(state, models::cancel, chooseFolder, linkError)
        return
    }
    if(divider) {
        HorizontalDivider(Modifier.padding(top=20.dp,bottom=20.dp))
        SectionLabel("Audiobook".ui())
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min=48.dp).clip(RoundedCornerShape(12.dp))
            .clickable(enabled=!state.busy,role=Role.Button,onClick=chooseFolder)
            .semantics { contentDescription="Audiobook model folder".ui(); stateDescription=state.displayFolder },
            verticalAlignment=Alignment.CenterVertically) {
            Text(state.displayFolder,Modifier.weight(1f).padding(vertical=10.dp),style=MaterialTheme.typography.titleMedium)
            Icon(LeafIcons.Back,null,Modifier.padding(start=8.dp).size(20.dp).rotate(180f),tint=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if(state.folder!=null) IconAction("Scan audiobook model folder".ui(),LeafIcons.Refresh,models::refresh,enabled=!state.busy)
    }
    if(state.models.isEmpty() && state.folder!=null && !state.busy && state.error==null) Text(
        state.status.messageText().ifBlank { "No compatible ZONOS3 bundles found. Add a bundle here or download one below.".ui() },
        style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    Column(Modifier.selectableGroup()) {
        state.models.forEach { model ->
            val selected=state.selected==model.uri
            val canSelect=state.models.size>1 || !selected
            Row(Modifier.fillMaxWidth().heightIn(min=52.dp)
                .then(if(canSelect) Modifier.clip(RoundedCornerShape(12.dp))
                    .clickable(enabled=!state.busy,role=Role.RadioButton) { models.select(model) }
                    .semantics { this.selected=selected } else Modifier),verticalAlignment=Alignment.CenterVertically) {
                Text(model.name,Modifier.weight(1f).padding(vertical=10.dp),style=MaterialTheme.typography.bodyMedium,
                    color=if(selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                if(canSelect) RadioButton(selected,null,enabled=!state.busy)
            }
        }
    }
    val model=state.model
    if(model!=null) {
        if(model.voices.isEmpty()) Text("No voices found. Add matching .embedding.npy voices beside this bundle, then scan again.".ui(),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
        else Box {
            val canChooseVoice=model.voices.size>1 || state.chosenVoice==null
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
                .then(if(canChooseVoice) Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled=!state.busy,role=Role.Button) { voicesOpen=true } else Modifier)
                .semantics { contentDescription="Audiobook voice".ui(); stateDescription=state.chosenVoice?.displayName.orEmpty() },verticalAlignment=Alignment.CenterVertically) {
                Text("Voice".ui(),Modifier.padding(end=12.dp),style=MaterialTheme.typography.titleMedium)
                Text(state.chosenVoice?.displayName ?: "Choose voice".ui(),Modifier.weight(1f).padding(vertical=10.dp),
                    style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(canChooseVoice) Icon(LeafIcons.Expand,null,Modifier.padding(start=8.dp).size(20.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(voicesOpen && canChooseVoice,{ voicesOpen=false },modifier=Modifier.heightIn(max=360.dp)) {
                model.voices.forEach { voice -> DropdownMenuItem(text={ Text(voice.displayName) },onClick={ models.voice(voice); voicesOpen=false },
                    modifier=Modifier.semantics { selected=voice.uri==state.voice; role=Role.RadioButton }) }
            }
        }
    }
    Row(Modifier.padding(top=8.dp),verticalAlignment=Alignment.CenterVertically) {
        Text("Playback speed".ui(),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
        Text(String.format(AppLanguage.locale,"%.1f×",state.speed),color=MaterialTheme.colorScheme.primary)
    }
    Slider(state.speed,models::speed,valueRange=.5f..2f,steps=14,modifier=Modifier.semantics {
        contentDescription="Audiobook playback speed".ui(); stateDescription=String.format(AppLanguage.locale,"%.1f times".ui(),state.speed)
    })
    AudiobookStatus(state, models::cancel, chooseFolder, linkError)
    if(state.models.isNotEmpty()) TextButton({ downloadsOpen=!downloadsOpen },enabled=!state.busy) { Text(if(downloadsOpen) "Hide downloads".ui() else "Get models".ui()) }
    if(state.models.isEmpty() || downloadsOpen) {
        val downloaded=state.models.any { it.name=="backbone-ptq.gguf" }
        Column(Modifier.padding(top=8.dp)) {
            Text("ZONOS3-Mini",style=MaterialTheme.typography.titleMedium)
            Text("1.12 GB · 27 voices".ui(),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                TextButton(models::download,enabled=state.folder!=null && !state.busy && !downloaded) { Text(if(downloaded) "Downloaded".ui() else "Download".ui()) }
                TextButton({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://huggingface.co/Zyphra/ZONOS3-Mini"))) }
                    .onFailure { linkError="No browser available to open the model source.".ui() } }) { Text("Source".ui()) }
            }
            if(state.folder==null) Text("Choose a model folder to download.".ui(),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AudiobookStatus(state: AudioModelState, cancel: () -> Unit, chooseFolder: () -> Unit, linkError: String?) {
    if(state.busy) {
        state.progress?.let { LinearProgressIndicator(progress={ it },modifier=Modifier.fillMaxWidth()) }
            ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(state.status.messageText(),Modifier.weight(1f).padding(vertical=8.dp),style=MaterialTheme.typography.bodySmall)
            state.progress?.let { Text("${(it*100).roundToInt()}%",style=MaterialTheme.typography.labelMedium,
                color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(start=8.dp)) }
            TextButton(cancel) { Text("Cancel".ui()) }
        }
    }
    (linkError ?: state.error)?.let { Text(it.messageText(),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall,modifier=Modifier.padding(vertical=8.dp)) }
    if(state.error!=null && state.problem==NarrationComponent.MODEL_ACCESS)
        TextButton(onClick=chooseFolder,enabled=!state.busy) { Text("Restore model folder access".ui()) }
    if(!state.busy && state.error==null && linkError==null && state.status.isNotBlank() && state.status!="ZONOS3-Mini is ready" && state.models.isNotEmpty())
        Text(state.status.messageText(),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun ReaderFontSettings(style: ReadingStyle, library: Library, change: (ReadingStyle)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Text size".ui(),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
        Text("${style.textSp.roundToInt()} sp",color=MaterialTheme.colorScheme.primary)
    }
    Slider(style.textSp,{ change(style.copy(textSp=it)) },valueRange=12f..48f,modifier=Modifier.semantics { contentDescription="Text size".ui() })
    val fonts=listOf("book" to "Book font".ui(),"default" to "Reader default".ui(),"literata" to "Literata","garamond" to "EB Garamond")
    Column(Modifier.selectableGroup()) { fonts.forEach { (id,label) ->
        val chosen=style.fontChoice==id
        val family=when(id) { "literata" -> FontFamily(Font(R.font.literata)); "garamond" -> FontFamily(Font(R.font.garamond)); "book" -> FontFamily.Serif; else -> FontFamily.SansSerif }
        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).clip(RoundedCornerShape(12.dp)).clickable(role=Role.RadioButton) {
            change(style.withFont(EpubFont(id, style.textSp)))
        }.semantics { selected=chosen },verticalAlignment=Alignment.CenterVertically) {
            Text(label,Modifier.weight(1f),fontFamily=family,style=MaterialTheme.typography.titleMedium)
            RadioButton(chosen,null)
        }
    } }
    // A snapshot, never a live link to later per-book edits.
    var startingFont by remember(library) { mutableStateOf(library.newEpubFont) }
    startingFont?.let { font ->
        val name = fonts.firstOrNull { it.first == font.choice }?.second ?: "Reader default".ui()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(ui("New EPUBs · @1 · @2 sp", name, font.size.roundToInt()), Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { library.newEpubFont = null; startingFont = null },
                modifier = Modifier.semantics { contentDescription = "Use the last font and size for new EPUBs".ui() }) {
                Text("Reset".ui())
            }
        }
    }
    if (style.epubFont != startingFont) TextButton(shape = RoundedCornerShape(8.dp), onClick = {
        library.newEpubFont = style.epubFont
        startingFont = style.epubFont
    }) { Text("Use this font and size for new EPUBs".ui()) }
}

/*
 * The player is the shelf's radio. It stays a flat Leaf panel with a few radio touches: a thin wooden cabinet
 * edge like the shelf boards, a small lamp that glows while it reads aloud, a tuning scale between the lamp and
 * settings whose needle sits at your place in the book, a dial for play/pause and two preset keys for the skips.
 * The power bubble that stops or dismisses sits in the bottom-right corner.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudiobookPlayer(state: AudiobookState,pause: ()->Unit,resume: ()->Unit,settings: (()->Unit)?,
    seek: (Int)->Unit,stop: ()->Unit, modifier: Modifier=Modifier, progress: Float?=null, haptics: Haptics?=null,
    repairFolder: (() -> Unit)?=null) {
    val dark=MaterialTheme.colorScheme.background.luminance()<.3f
    val wood=remember(dark) { woodFor(dark) }
    val view=LocalView.current
    // The dial turns a notch with each skip, like a tuning knob.
    var turns by remember { mutableIntStateOf(0) }
    Box(modifier.fillMaxWidth().drawBehind { drawCabinetEdge(wood,dark) }) {
        Column(Modifier.fillMaxWidth()) {
            // Recovery keeps its full width and remains available even during playback.
            if(state.error!=null) NarrationProblemNotice(state,settings,repairFolder)
            if(state.active) BoxWithConstraints(Modifier.fillMaxWidth().height(128.dp)) {
                Row(Modifier.fillMaxWidth().height(36.dp).padding(end=48.dp),verticalAlignment=Alignment.CenterVertically) {
                    RadioLamp(on=!state.paused,warming=state.preparing,dark=dark)
                    if(progress!=null) TuningScale(progress,Modifier.weight(1f).padding(horizontal=8.dp))
                }
                // Reserve the corners for settings/power, including on narrow screens.
                val transportWidth=(maxWidth-96.dp).coerceAtMost(272.dp)
                val keyWidth=((transportWidth-96.dp)/2).coerceIn(48.dp,66.dp)
                Row(Modifier.align(Alignment.BottomCenter).width(transportWidth).height(96.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                    PresetKey(false,dark,keyWidth) { haptics?.play(view,Haptics.Kind.TURN); turns--; seek(-30) }
                    PlayDial(state.paused,turns,wood,dark) {
                        haptics?.play(view,Haptics.Kind.TOGGLE)
                        if(state.paused) resume() else pause()
                    }
                    PresetKey(true,dark,keyWidth) { haptics?.play(view,Haptics.Kind.TURN); turns++; seek(30) }
                }
                if(settings!=null) Box(Modifier.align(Alignment.TopEnd)) { PlayerSettingsButton(settings) }
            } else Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(start=12.dp,end=48.dp),verticalAlignment=Alignment.CenterVertically) {
                if(state.error==null && state.message!=null) Text(state.message!!.messageText(),Modifier.weight(1f).heightIn(max=80.dp)
                    .verticalScroll(rememberScrollState()).semantics { liveRegion=LiveRegionMode.Polite },
                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                else Spacer(Modifier.weight(1f))
                if(settings!=null) IconAction("Audiobook settings".ui(),LeafIcons.Cog,settings)
            }
        }
        Box(Modifier.align(Alignment.BottomEnd)) { AudiobookPowerButton(state,stop,haptics=haptics) }
    }
}

/** Corner-aligned glyph with the same 48 dp target and tooltip as the reader's other icon actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSettingsButton(settings: ()->Unit) {
    val label="Audiobook settings".ui()
    TooltipBox(positionProvider=TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip={ PlainTooltip { Text(label) } },state=rememberTooltipState()) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)).clickable(role=Role.Button,onClick=settings)
            .semantics { contentDescription=label },contentAlignment=Alignment.TopEnd) {
            Icon(LeafIcons.Cog,null,Modifier.padding(top=7.dp,end=7.dp).size(22.dp),tint=MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** The dial's lines and the power glyph while on: the mustard of the icon's spines, deepened by day for contrast. */
private fun radioGold(dark: Boolean)=if(dark) Color(0xFFE9C46A) else Color(0xFF9E7424)

/** Key and knob face: the panel's own paper, lit from above. */
@Composable
private fun keyFace(dark: Boolean)=if(dark) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerHigh

/**
 * A small round power button in the player's bottom-right corner, always available: it stops the audiobook,
 * or dismisses a message when nothing is playing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudiobookPowerButton(state: AudiobookState,stop: ()->Unit,modifier: Modifier=Modifier,haptics: Haptics?=null) {
    val dark=MaterialTheme.colorScheme.background.luminance()<.3f
    val wood=remember(dark) { woodFor(dark) }
    val view=LocalView.current
    val label=if(state.active) "Stop audiobook".ui() else "Dismiss audiobook message".ui()
    val face=keyFace(dark)
    val glyph=if(state.active && !state.paused) radioGold(dark) else MaterialTheme.colorScheme.onSurfaceVariant
    TooltipBox(positionProvider=TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip={ PlainTooltip { Text(label) } },state=rememberTooltipState()) {
        Box(modifier.size(48.dp).clip(CircleShape)
            .clickable(role=Role.Button) { haptics?.play(view,Haptics.Kind.TOGGLE); stop() }
            .semantics { contentDescription=label }
            .drawBehind {
                val dp=density
                val r=15f*dp
                drawCircle(Color.Black.copy(alpha=if(dark) .35f else .12f),r+1f*dp,center+Offset(0f,1.5f*dp))
                drawCircle(Brush.verticalGradient(listOf(lerp(wood.top,Color.White,if(dark) .05f else .3f),wood.face,wood.edge),
                    startY=center.y-r,endY=center.y+r),r,center)
                val inner=r-2.5f*dp
                drawCircle(Brush.verticalGradient(listOf(lerp(face,Color.White,if(dark) .05f else .55f),face),
                    startY=center.y-inner,endY=center.y+inner*.3f),inner,center)
                val g=5.5f*dp
                val stroke=Stroke(1.6f*dp,cap=StrokeCap.Round)
                drawArc(glyph,-55f,290f,false,center-Offset(g,g),Size(2*g,2*g),style=stroke)
                drawLine(glyph,Offset(center.x,center.y-g-1.2f*dp),Offset(center.x,center.y-.8f*dp),strokeWidth=1.6f*dp,cap=StrokeCap.Round)
            })
    }
}

/** A thin strip of the shelf's wood along the top edge, like the lid of a radio cabinet. */
private fun DrawScope.drawCabinetEdge(wood: Wood,dark: Boolean) {
    val band=3f*density
    drawRect(wood.face,Offset.Zero,Size(size.width,band))
    drawRect(Color.White.copy(alpha=if(dark) .08f else .3f),Offset.Zero,Size(size.width,.8f*density))
    drawRect(wood.edge.copy(alpha=if(dark) .8f else .45f),Offset(0f,band-.6f*density),Size(size.width,.6f*density))
}

/** A small amber lamp: blinking while preparing, steadily glowing while reading, dark when paused. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RadioLamp(on: Boolean,warming: Boolean,dark: Boolean,modifier: Modifier=Modifier) {
    val amber=if(dark) Color(0xFFEBCB7E) else Color(0xFFE0A03C)
    val off=MaterialTheme.colorScheme.outline
    val glow by animateFloatAsState(if(on || warming) 1f else 0f,tween(420),label="lamp")
    val blink=if(warming) {
        val level by rememberInfiniteTransition(label="lamp loading").animateFloat(1f,.08f,
            infiniteRepeatable(keyframes { durationMillis=1000; 1f at 0; 1f at 350; .08f at 500; .08f at 850; 1f at 1000 }),label="blink")
        level
    } else 1f
    val label=when { warming -> "Preparing narration".ui(); on -> "Reading aloud".ui(); else -> "Paused".ui() }
    TooltipBox(positionProvider=TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip={ PlainTooltip { Text(label) } },state=rememberTooltipState()) {
        Box(modifier.size(36.dp).semantics { contentDescription="Audiobook status".ui(); stateDescription=label; liveRegion=LiveRegionMode.Polite },
            contentAlignment=Alignment.Center) {
            Canvas(Modifier.size(14.dp)) {
                val r=3.2f*density
                val level=glow*blink
                if(level>0f) drawCircle(Brush.radialGradient(listOf(amber.copy(alpha=.45f*level),Color.Transparent),center,r*2.2f),r*2.2f,center)
                drawCircle(lerp(off,amber,level),r,center)
                drawCircle(Color.White.copy(alpha=.35f*level),r*.38f,center+Offset(-r*.3f,-r*.3f))
            }
        }
    }
}

/** A radio's tuning scale; the needle sits at the current place in the book and drifts along as it is read. */
@Composable
private fun TuningScale(progress: Float,modifier: Modifier=Modifier) {
    val place=progress.coerceIn(0f,1f)
    val needle by animateFloatAsState(place,spring(stiffness=Spring.StiffnessLow),label="needle")
    val line=MaterialTheme.colorScheme.onSurfaceVariant
    val pointer=MaterialTheme.colorScheme.secondary
    val percent=(place*100).roundToInt()
    Canvas(modifier.height(16.dp).semantics { contentDescription="Place in book".ui(); stateDescription=ui("@1 percent", percent) }) {
        val dp=density
        val base=size.height-3f*dp
        val ticks=40
        for(i in 0..ticks) {
            val x=size.width*i/ticks
            val major=i%5==0
            drawLine(line.copy(alpha=if(major) .45f else .22f),Offset(x,base-(if(major) 7f else 3.5f)*dp),Offset(x,base),
                strokeWidth=(if(major) 1.2f else .9f)*dp,cap=StrokeCap.Round)
        }
        drawLine(line.copy(alpha=.3f),Offset(0f,base+1.5f*dp),Offset(size.width,base+1.5f*dp),strokeWidth=.8f*dp)
        val x=size.width*needle
        drawLine(pointer,Offset(x,1f*dp),Offset(x,size.height-.5f*dp),strokeWidth=2f*dp,cap=StrokeCap.Round)
    }
}

/** Play/pause as a radio dial: a wooden bezel with a notch, a softly domed knob with gold lines and a tick scale around it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayDial(paused: Boolean,turns: Int,wood: Wood,dark: Boolean,click: ()->Unit) {
    val label=if(paused) "Resume audiobook".ui() else "Pause audiobook".ui()
    val colors=MaterialTheme.colorScheme
    val press=remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed) .95f else 1f,spring(dampingRatio=.6f,stiffness=700f),label="dial press")
    val angle by animateFloatAsState(turns*24f,spring(dampingRatio=.55f,stiffness=260f),label="dial turn")
    val tick=colors.onSurfaceVariant
    val face=keyFace(dark)
    val gold=radioGold(dark)
    val notch=if(dark) inkFor(true).copy(alpha=.75f) else lerp(wood.edge,Color.Black,.25f)
    Box(Modifier.size(96.dp),contentAlignment=Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val dp=density
            // 270° of scale with the usual gap at the bottom of a dial.
            for(i in 0..27) {
                val a=Math.toRadians(-225.0+i*10.0)
                val major=i%3==0
                val r0=(if(major) 44f else 45f)*dp; val r1=47f*dp
                val dir=Offset(cos(a).toFloat(),sin(a).toFloat())
                drawLine(tick.copy(alpha=if(major) .42f else .2f),center+dir*r0,center+dir*r1,
                    strokeWidth=(if(major) 1.3f else 1f)*dp,cap=StrokeCap.Round)
            }
        }
        TooltipBox(positionProvider=TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip={ PlainTooltip { Text(label) } },state=rememberTooltipState()) {
            Box(Modifier.size(84.dp).graphicsLayer { scaleX=scale; scaleY=scale }.clip(CircleShape)
                .clickable(interactionSource=press,indication=ripple(),role=Role.Button,onClick=click)
                .semantics { contentDescription=label }
                .drawBehind {
                    val r=size.minDimension/2
                    drawCircle(Brush.verticalGradient(listOf(lerp(wood.top,Color.White,if(dark) .05f else .3f),wood.face,wood.edge)),r,center)
                    val inner=r-4.5f*density
                    drawCircle(Brush.verticalGradient(listOf(lerp(face,Color.White,if(dark) .06f else .6f),face,lerp(face,Color.Black,if(dark) .12f else .05f)),
                        startY=center.y-inner,endY=center.y+inner),inner,center)
                    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha=if(dark) .06f else .35f),Color.Transparent),
                        center+Offset(0f,-inner*.45f),inner*.75f),inner,center)
                    rotate(angle,center) { drawCircle(notch,1.6f*density,Offset(center.x,center.y-r+2.3f*density)) }
                },contentAlignment=Alignment.Center) {
                Crossfade(paused,label="dial icon") { p ->
                    Icon(if(p) LeafIcons.Play else LeafIcons.Pause,null,Modifier.size(40.dp),tint=gold)
                }
            }
        }
    }
}

/** A 30-second skip as a radio preset key: a raised key that sinks when pressed, with a drawn arrow and a serif 30. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PresetKey(forward: Boolean,dark: Boolean,width: androidx.compose.ui.unit.Dp,click: ()->Unit) {
    val label=if(forward) "Forward about 30 seconds".ui() else "Back about 30 seconds".ui()
    val colors=MaterialTheme.colorScheme
    val press=remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val sink by animateDpAsState(if(pressed) 2.dp else 0.dp,spring(stiffness=1200f),label="key press")
    val face=if(dark) colors.surfaceContainerHighest else colors.surfaceContainerHigh
    val side=lerp(face,Color.Black,if(dark) .38f else .13f)
    val ink=colors.onSurface
    val shape=RoundedCornerShape(16.dp)
    TooltipBox(positionProvider=TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip={ PlainTooltip { Text(label) } },state=rememberTooltipState()) {
        Box(Modifier.size(width=width,height=54.dp).clip(shape)
            .clickable(interactionSource=press,indication=ripple(),role=Role.Button,onClick=click)
            .semantics { contentDescription=label }
            .drawBehind {
                val lip=3f*density
                val down=sink.toPx()
                val corner=CornerRadius(15f*density)
                val faceSize=Size(size.width,size.height-lip)
                drawRoundRect(side,Offset(0f,lip),faceSize,corner)
                drawRoundRect(Brush.verticalGradient(listOf(lerp(face,Color.White,if(dark) .05f else .55f),face),
                    startY=down,endY=down+faceSize.height*.55f),Offset(0f,down),faceSize,corner)
            },contentAlignment=Alignment.Center) {
            Box(Modifier.offset(y=sink-1.5.dp),contentAlignment=Alignment.Center) {
                Canvas(Modifier.size(30.dp)) {
                    val dp=density
                    val r=11f*dp
                    val stroke=Stroke(1.7f*dp,cap=StrokeCap.Round,join=StrokeJoin.Round)
                    withTransform({ if(forward) scale(-1f,1f,center) }) {
                        // Back: the arrow leaves the top heading left and comes round clockwise; forward is its mirror.
                        drawArc(ink,-90f,272f,false,center-Offset(r,r),Size(2*r,2*r),style=stroke)
                        val top=center.y-r
                        val tip=Offset(center.x-3.2f*dp,top)
                        drawPath(Path().apply {
                            moveTo(center.x+.3f*dp,top-3.4f*dp); lineTo(tip.x,tip.y); lineTo(center.x+.3f*dp,top+3.4f*dp)
                            moveTo(center.x,top); lineTo(tip.x,tip.y)
                        },ink,style=stroke)
                    }
                }
                Text("30",Modifier.clearAndSetSemantics { },color=ink,fontFamily=FontFamily.Serif,fontWeight=FontWeight.Medium,
                    fontSize=11.sp,lineHeight=11.sp)
            }
        }
    }
}

/** The active session reserves its own row; transport never navigates or changes shelf selection. */
@Composable
internal fun LibraryNarrationRow(library: Library, open: (Book) -> Unit) {
    val context=LocalContext.current
    val audio=remember { Audiobook.get(context) }
    val state by audio.controls.collectAsState()
    if(!state.active) return
    val book=library.books.firstOrNull { it.id==state.bookId }
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).then(if(book!=null) Modifier.clickable(onClickLabel="Return to narrated book".ui()) { open(book) } else Modifier)
            .padding(vertical=8.dp)) {
            Text(state.title,style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            state.message?.let { Text(it.messageText(),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        IconAction(if(state.paused) "Resume narration".ui() else "Pause narration".ui(),if(state.paused) LeafIcons.Play else LeafIcons.Pause,
            { if(state.paused) audio.resume() else audio.pause() })
        IconAction("Stop narration".ui(),LeafIcons.Stop,audio::stop)
    }
}

@Composable
private fun NarrationProblemNotice(state: AudiobookState, settings: (() -> Unit)?, repairFolder: (() -> Unit)?) {
    var details by remember(state.error) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp)) {
        Text(state.problem?.explanation?.ui() ?: "Narration failed.".ui(),style=MaterialTheme.typography.bodySmall,
            color=MaterialTheme.colorScheme.error,modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite })
        androidx.compose.foundation.layout.FlowRow {
            if(state.problem==NarrationComponent.MODEL_ACCESS && repairFolder!=null)
                TextButton(onClick=repairFolder) { Text("Restore model folder access".ui()) }
            else if(state.problem==NarrationComponent.VOICE && settings!=null)
                TextButton(onClick=settings) { Text("Choose voice".ui()) }
            TextButton(onClick={ details=!details }) { Text(if(details) "Hide details".ui() else "Details".ui()) }
        }
        if(details) Text(state.error.orEmpty().messageText(),style=MaterialTheme.typography.bodySmall,
            modifier=Modifier.heightIn(max=120.dp).verticalScroll(rememberScrollState()))
    }
}

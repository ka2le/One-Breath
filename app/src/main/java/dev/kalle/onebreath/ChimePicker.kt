@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.onebreath

import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

private data class QueueItem(val event: ChimeEvent, val index: Int)
private data class QueueDrop(val event: ChimeEvent, val index: Int)

@Composable
fun ChimePicker(cues: Map<ChimeEvent, ChimeCue>, event: ChimeEvent, running: Boolean, intervalEnabled: Boolean, onDismiss: () -> Unit,
    onEventChange: (ChimeEvent) -> Unit, onChange: (Map<ChimeEvent, ChimeCue>) -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val activity = LocalActivity.current
    val owner = LocalLifecycleOwner.current
    val feedback = remember { ChimeFeedback(context.applicationContext) }
    var view by rememberSaveable { mutableStateOf("queues") }
    var previewing by remember { mutableStateOf<String?>(null) }
    val latestCues by rememberUpdatedState(cues)
    var removal by remember { mutableStateOf<ChimeRemoval?>(null) }
    val change by rememberUpdatedState<(Map<ChimeEvent, ChimeCue>) -> Unit> { next ->
        // Dropping a grip back in its original slot is not a queue edit.
        if (next != latestCues) removal = null
        onChange(next)
    }
    val selectEvent by rememberUpdatedState(onEventChange)
    val scroll = rememberScrollState()
    val sections = remember { mutableStateMapOf<ChimeEvent, Rect>() }
    val rows = remember { mutableStateMapOf<QueueItem, Rect>() }
    var viewport by remember { mutableStateOf(Rect.Zero) }
    var dragging by remember { mutableStateOf<QueueItem?>(null) }
    var reveal by remember { mutableStateOf<QueueItem?>(null) }
    var dragSound by remember { mutableStateOf(ChimeStep()) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var dragAnchor by remember { mutableFloatStateOf(0f) }
    var dragHeight by remember { mutableFloatStateOf(0f) }
    fun dropAt(y: Float): QueueDrop? {
        if (y < viewport.top || y > viewport.bottom) return null
        val target = ChimeEvent.entries.firstOrNull { sections[it]?.let { area -> y >= area.top && y <= area.bottom } == true }
            ?: return null
        val queue = latestCues.getValue(target).entries
        val index = queue.indices.firstOrNull { i -> rows[QueueItem(target, i)]?.let { y < it.center.y } == true } ?: queue.size
        return QueueDrop(target, index)
    }
    val drop = if (dragging != null) dropAt(pointer.y) else null
    fun stopPreview() { feedback.stop(); previewing = null }
    fun preview(key: String, cue: ChimeCue) {
        if (previewing == key) stopPreview()
        else { previewing = key; feedback.play(cue) { previewing = null } }
    }
    fun backToList() { stopPreview(); view = "queues" }
    DisposableEffect(owner, activity) {
        val previous = activity?.volumeControlStream
        activity?.volumeControlStream = AudioManager.STREAM_MUSIC
        val observer = LifecycleEventObserver { _, next -> if (next == Lifecycle.Event.ON_STOP) { stopPreview(); dragging = null } }
        owner.lifecycle.addObserver(observer)
        onDispose {
            feedback.stop(); owner.lifecycle.removeObserver(observer)
            if (previous != null) activity.volumeControlStream = previous
        }
    }
    LaunchedEffect(running) { if (running) stopPreview() }
    LaunchedEffect(dragging != null) {
        val edge = with(density) { 64.dp.toPx() }
        var previous = withFrameNanos { it }
        while (dragging != null && isActive) {
            val now = withFrameNanos { it }
            val seconds = ((now - previous) / 1_000_000_000f).coerceAtMost(.05f)
            previous = now
            val direction = when {
                pointer.y < viewport.top + edge -> -((viewport.top + edge - pointer.y) / edge).coerceIn(0f, 1f)
                pointer.y > viewport.bottom - edge -> ((pointer.y - viewport.bottom + edge) / edge).coerceIn(0f, 1f)
                else -> 0f
            }
            if (direction != 0f) scroll.scrollBy(direction * edge * 6 * seconds)
        }
    }
    // Reopening focuses the last edited section; the picker itself always opens the combined list.
    LaunchedEffect(Unit) {
        val area = snapshotFlow { sections[event] }.filterNotNull().first()
        scroll.scrollTo((scroll.value + area.top - viewport.top).toInt().coerceAtLeast(0))
    }
    LaunchedEffect(reveal, view) {
        val item = reveal
        if(item != null && view == "queues") {
            withFrameNanos { }
            val area = snapshotFlow { rows[item] }.filterNotNull().first()
            if(area.bottom > viewport.bottom) scroll.animateScrollBy(area.bottom - viewport.bottom + with(density) { 8.dp.toPx() })
            else if(area.top < viewport.top) scroll.animateScrollBy(area.top - viewport.top)
            reveal = null
        }
    }
    val undo = removal?.takeIf { it.remaining == cues && view == "queues" }
    SettingsSheet(onDismissRequest=onDismiss, handleAction = if (undo == null) null else ({
        TextButton(onClick = {
            if (removal !== undo) return@TextButton
            val restored = undo.restore(latestCues) ?: return@TextButton
            stopPreview()
            change(restored)
            onEventChange(undo.event)
            reveal = QueueItem(undo.event, undo.index)
        }, enabled = dragging == null, contentPadding = PaddingValues(horizontal = 6.dp),
            modifier = Modifier.height(48.dp).semantics {
                contentDescription = uiText("Undo removal of ${undo.event.label} ${undo.step.description}, item ${undo.index + 1}",
                    "Ångra borttagning av ${undo.event.label} ${undo.step.description}, plats ${undo.index + 1}")
            }) { Text(uiText("Undo", "Ångra"), color = Sage) }
    })) {
        BackHandler(view != "queues") { backToList() }
        Box(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal=16.dp).padding(bottom=12.dp)
            .onGloballyPositioned { viewport = Rect(it.positionInRoot(), it.size.toSize()) }) {
            if (view == "queues") {
                Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    ChimeEvent.entries.forEach { section ->
                        Column(Modifier.fillMaxWidth().onGloballyPositioned {
                            sections[section] = Rect(it.positionInRoot(), it.size.toSize())
                        }.padding(bottom=8.dp), verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth().heightIn(min=48.dp), verticalAlignment=Alignment.CenterVertically) {
                                Text(section.queueHeading(intervalEnabled), color=Paper, fontSize=16.sp, modifier=Modifier.weight(1f))
                                IconAction(Mark.ADD, (if (AppLanguage.swedish) "Lägg till signal för ${section.label}" else "Add ${section.label} chime")) {
                                    stopPreview(); onEventChange(section); view="sounds"
                                }
                            }
                            val queue = cues.getValue(section).entries
                            if (queue.isEmpty()) Box(Modifier.fillMaxWidth().height(48.dp)
                                .border(1.dp, if(drop?.event==section) Sage else Line, RoundedCornerShape(16.dp))
                                .semantics { contentDescription=(if (AppLanguage.swedish) "${section.label}, ljud av" else "${section.label} sound Off") }, contentAlignment=Alignment.Center) {
                                BreathIcon(Mark.MUTE, color=Quiet)
                            }
                            queue.forEachIndexed { index, sound ->
                                val item = QueueItem(section,index)
                                key(item) {
                                if (drop == QueueDrop(section,index)) HorizontalDivider(color=Sage, thickness=2.dp)
                                Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
                                    .onGloballyPositioned { rows[item] = Rect(it.positionInRoot(), it.size.toSize()) }
                                    .graphicsLayer { alpha = if(dragging == item) .3f else 1f }
                                    .background(Well, RoundedCornerShape(16.dp))
                                    .semantics {
                                        contentDescription=(if (AppLanguage.swedish) "${section.label}, signal ${sound.description}, plats ${index+1}" else "${section.label} chime ${sound.description}, item ${index+1}")
                                        customActions = buildList {
                                            if(index>0) add(CustomAccessibilityAction(uiText("Move earlier", "Flytta upp")) { stopPreview(); change(cues.moveChime(section,index,section,index-1)); true })
                                            if(index<queue.lastIndex) add(CustomAccessibilityAction(uiText("Move later", "Flytta ned")) { stopPreview(); change(cues.moveChime(section,index,section,index+2)); true })
                                            ChimeEvent.entries.filter { it!=section }.forEach { target ->
                                                add(CustomAccessibilityAction((if (AppLanguage.swedish) "Flytta till ${target.label}" else "Move to ${target.label}")) { stopPreview(); change(cues.moveChime(section,index,target,cues.getValue(target).entries.size)); onEventChange(target); true })
                                            }
                                        }
                                    }, verticalAlignment=Alignment.CenterVertically) {
                                    Box(Modifier.size(48.dp).semantics { contentDescription=(if (AppLanguage.swedish) "Flytta ${section.label} ${sound.description} ${index+1}" else "Move ${section.label} ${sound.description} ${index+1}"); stateDescription=if(dragging==item) uiText("Dragging", "Drar") else uiText("Drag to move", "Dra för att flytta") }
                                        .pointerInput(item) {
                                            detectDragGestures(onDragStart={ local ->
                                                stopPreview()
                                                val row = rows[item] ?: return@detectDragGestures
                                                dragging=item; dragSound=latestCues.getValue(section).entries[index]
                                                pointer=Offset(row.left+local.x,row.top+(row.height-48.dp.toPx())/2+local.y)
                                                dragAnchor=pointer.y-row.top; dragHeight=row.height
                                            }, onDrag={ gesture, amount -> gesture.consume(); pointer += amount },
                                                onDragCancel={dragging=null}, onDragEnd={
                                                    val source=dragging
                                                    val target=dropAt(pointer.y)
                                                    if(source!=null && target!=null) {
                                                        change(latestCues.moveChime(source.event,source.index,target.event,target.index)); selectEvent(target.event)
                                                    }
                                                    dragging=null
                                                })
                                        }, contentAlignment=Alignment.Center) { BreathIcon(Mark.DRAG,color=Quiet) }
                                    if(sound.sound == ChimeSound.OFF) BreathIcon(Mark.VIBRATION, modifier=Modifier.padding(end=8.dp).size(20.dp), color=Quiet)
                                    Text(sound.label, Modifier.weight(1f).padding(vertical=8.dp), fontSize=14.sp)
                                    val key="queue:${section.key}:$index"
                                    IconButton(onClick={onEventChange(section); preview(key,ChimeCue(sound))}, enabled=!running, modifier=Modifier.size(48.dp)
                                        .semantics { contentDescription="${if(previewing==key) uiText("Stop", "Stoppa") else uiText("Play", "Spela upp")} ${section.label} ${sound.description} ${index+1}" }) {
                                        BreathIcon(if(previewing==key) Mark.STOP else Mark.PLAY, color=if(running) Quiet.copy(alpha=.35f) else Quiet)
                                    }
                                    IconAction(Mark.CLOSE,(if (AppLanguage.swedish) "Ta bort ${section.label} ${sound.description} ${index+1}" else "Remove ${section.label} ${sound.description} ${index+1}")) {
                                        stopPreview()
                                        val removed = ChimeRemoval(cues, section, index)
                                        removal = removed
                                        onChange(removed.remaining)
                                        onEventChange(section)
                                    }
                                }
                            }
                            }
                            if (drop == QueueDrop(section,queue.size) && queue.isNotEmpty()) HorizontalDivider(color=Sage, thickness=2.dp)
                        }
                        if(section!=ChimeEvent.END) HorizontalDivider(color=Line)
                    }
                }
            } else Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp), verticalAlignment=Alignment.CenterVertically) {
                    IconAction(Mark.BACK,uiText("Back to chime list", "Tillbaka till signallistan")) { backToList() }
                    Text(event.label,Modifier.weight(1f),color=Quiet,fontSize=16.sp)
                    IconButton(onClick={stopPreview(); view="sounds"}, modifier=Modifier.size(48.dp).semantics {contentDescription=uiText("Add sounds", "Lägg till ljud"); selected=view=="sounds"}) {
                        BreathIcon(Mark.BELL,color=if(view=="sounds") Sage else Quiet)
                    }
                    IconButton(onClick={stopPreview(); view="vibrations"}, modifier=Modifier.size(48.dp).semantics {contentDescription=uiText("Add vibrations", "Lägg till vibrationer"); selected=view=="vibrations"}) {
                        BreathIcon(Mark.VIBRATION,color=if(view=="vibrations") Sage else Quiet)
                    }
                }
                key(view,event) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top=12.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        val choices=if(view=="sounds") ChimeSound.entries.filter {it!=ChimeSound.OFF}.map {ChimeStep(it)}
                            else ChimeVibration.entries.filter {it!=ChimeVibration.OFF}.map {ChimeStep(vibration=it)}
                        choices.forEach { step ->
                            val type=if(step.sound==ChimeSound.OFF) "vibration" else uiText("sound", "ljud")
                            val previewKey="option:${step.key}"
                            Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clip(RoundedCornerShape(16.dp))
                                .background(Well), verticalAlignment=Alignment.CenterVertically) {
                                Row(Modifier.weight(1f).heightIn(min=48.dp).clickable {
                                    stopPreview(); reveal=QueueItem(event,cues.getValue(event).entries.size)
                                    change(cues+(event to cues.getValue(event).addStep(step))); view="queues"
                                }.semantics { contentDescription=(if (AppLanguage.swedish) "Lägg till ${step.description} i ${event.label}" else "Add ${step.description} to ${event.label}") }.padding(horizontal=12.dp,vertical=8.dp),
                                    verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                    if(step.sound==ChimeSound.OFF) BreathIcon(Mark.VIBRATION,color=Quiet)
                                    Text(step.label,Modifier.weight(1f),fontSize=14.sp)
                                    BreathIcon(Mark.ADD,color=Quiet)
                                }
                                IconButton(onClick={preview(previewKey,ChimeCue(step))}, enabled=!running,
                                    modifier=Modifier.size(48.dp).semantics { contentDescription="${if(previewing==previewKey) uiText("Stop", "Stoppa") else uiText("Preview", "Förhandslyssna")} $type ${step.label}" }) {
                                    BreathIcon(if(previewing==previewKey) Mark.STOP else Mark.PLAY,color=if(running) Quiet.copy(alpha=.35f) else Quiet)
                                }
                            }
                        }
                    }
                }
            }
            if(dragging!=null) Surface(Modifier.fillMaxWidth().offset { androidx.compose.ui.unit.IntOffset(0,(pointer.y-dragAnchor-viewport.top).toInt()) }
                .height(with(density) { dragHeight.toDp() }), shape=RoundedCornerShape(16.dp), color=Panel,
                border=BorderStroke(1.dp,Sage), shadowElevation=8.dp) {
                // The grip stays exactly where it was in the row.
                Row(Modifier.padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    BreathIcon(Mark.DRAG,color=Sage); Text(dragSound.label,fontSize=14.sp,color=Sage)
                }
            }
        }
    }
}

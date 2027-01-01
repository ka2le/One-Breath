@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.onebreath

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.snapping.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Duration and interval edits apply immediately without closing the sheet. */
@Composable
fun TimePicker(value: Int, chime: Int, onChimes: () -> Unit, onChange: (minutes: Int, chime: Int) -> Unit) {
    val fittedBell=snapChime(chime,value)
    fun duration(minutes: Int) {
        onChange(minutes,resizeChime(fittedBell,value,minutes))
    }
    var reset by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().height(240.dp),verticalAlignment=Alignment.CenterVertically) {
            WheelWithUnit("min",240.dp,Modifier.weight(1f)) { width ->
                NumberWheel(value,1..180,reset,width) { duration(it) }
            }
            Spacer(Modifier.width(12.dp))
            ChimeSlider(value,fittedBell,Modifier.width(72.dp).fillMaxHeight(),onChimes) { onChange(value,it) }
        }
        Segments(Modifier.padding(vertical=16.dp),color=Well) {
            listOf(5,10,20,30).forEach { minutes ->
                Segment("$minutes",value==minutes,Modifier.semantics {
                    contentDescription=(if (AppLanguage.swedish) "Förval på $minutes min" else "$minutes minute preset")
                }) { duration(minutes); reset++ }
            }
        }
    }
}


/** Vertical slider over practical second/minute intervals that fit the duration. Off is at the bottom. */
@Composable
private fun ChimeSlider(minutes: Int, value: Int, modifier: Modifier, onChimes: () -> Unit, onChange: (Int) -> Unit) {
    val choices=remember(minutes) {chimeIntervals(minutes)}
    val index=choices.indexOf(value).coerceAtLeast(0)
    Column(modifier,horizontalAlignment=Alignment.CenterHorizontally) {
        // Use the existing bell and value area, leaving the entire slider track to VerticalSteps.
        val tint = if (value == 0) Quiet else Sky
        Column(Modifier.sizeIn(minWidth=48.dp, minHeight=48.dp).clip(RoundedCornerShape(16.dp))
            .clickable(role=Role.Button, onClick=onChimes)
            .semantics {
                contentDescription=uiText("Interval chime settings", "Inställningar för intervallsignal")
                stateDescription=chimeLabel(value)
            }, horizontalAlignment=Alignment.CenterHorizontally) {
            BreathIcon(if(value==0) Mark.MUTE else Mark.BELL, color=tint)
            Text(chimeLabel(value),fontSize=13.sp,color=tint,modifier=Modifier.padding(top=4.dp,bottom=6.dp))
        }
        key(choices) {
            VerticalSteps(index, choices.indices, Modifier.weight(1f).fillMaxWidth(),
                uiText("Interval chime slider", "Reglage för intervallsignal"),
                if(value==0) uiText("Off", "Av") else (if (AppLanguage.swedish) "Intervall: ${chimeLabel(value)}" else "Every ${chimeLabel(value)}")
            ) { onChange(choices[it]) }
        }
    }
}

@Composable
internal fun VerticalSteps(value: Int, range: IntRange, modifier: Modifier, description: String,
                           state: String, ticks: Int = 4, onPreview: ((Int?) -> Unit)? = null,
                           onChange: (Int) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val preview by rememberUpdatedState(onPreview)
    val steps = range.last - range.first
    Canvas(modifier
            .pointerInput(range) {
                awaitEachGesture {
                    val top=10.dp.toPx(); val bottom=size.height-10.dp.toPx()
                    var last = value
                    fun pick(y: Float) {
                        last = range.first + ((1f-(y-top)/(bottom-top)).coerceIn(0f,1f)*steps).roundToInt()
                        val show = preview
                        if (show == null) change(last) else show(last)
                    }
                    val down=awaitFirstDown()
                    down.consume()
                    try {
                        pick(down.position.y)
                        val released = drag(down.id) { it.consume(); pick(it.position.y) }
                        if (released && preview != null) change(last)
                    } finally {
                        preview?.invoke(null)
                    }
                }
            }
            .semantics {
                contentDescription=description
                stateDescription=state
                progressBarRangeInfo=ProgressBarRangeInfo(value.toFloat(),range.first.toFloat()..range.last.toFloat(),steps-1)
                setProgress { v -> change(v.roundToInt().coerceIn(range)); true }
            }
            .onKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                val delta = when(it.key) {
                    Key.DirectionUp -> 1
                    Key.DirectionDown -> -1
                    else -> return@onKeyEvent false
                }
                change((value + delta).coerceIn(range))
                true
            }.focusable()) {
            val x=size.width/2; val top=10.dp.toPx(); val bottom=size.height-10.dp.toPx()
            val y=bottom-(bottom-top)*(value-range.first)/steps
            drawLine(Line,Offset(x,top),Offset(x,bottom),3.dp.toPx(),StrokeCap.Round)
            for(tick in 1 until ticks) {
                val ty=bottom-(bottom-top)*tick/ticks
                drawCircle(Quiet.copy(alpha=.7f),1.25.dp.toPx(),Offset(x,ty))
            }
            if(value>range.first) drawLine(Sky,Offset(x,y),Offset(x,bottom),3.dp.toPx(),StrokeCap.Round)
            drawSeedHead(Offset(x,y),11.dp.toPx(),if(value==0) Quiet else Sky,Panel)
    }
}

@Composable
fun NumberWheel(value: Int, range: IntRange, reset: Int, modifier: Modifier,
    description: String = uiText("Meditation minutes wheel", "Minuthjul för meditation"), unit: String = uiText("minutes", "minuter"), height: Dp = 240.dp,
    valueText: (Int) -> String = { it.toString() }, singularUnit: String = unit, onSelect: (Int) -> Unit) {
    val state=rememberLazyListState(initialFirstVisibleItemIndex=value-range.first)
    val selected by rememberUpdatedState(onSelect)
    var synchronizing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun pick(number: Int) {
        selected(number)
        scope.launch {
            synchronizing = true
            try { state.animateScrollToItem(number - range.first) } finally { synchronizing = false }
        }
    }
    var previousReset by remember { mutableIntStateOf(reset) }
    LaunchedEffect(reset) {
        if(previousReset!=reset) {
            synchronizing=true
            try { state.scrollToItem(value-range.first) } finally { synchronizing=false }
            previousReset=reset
        }
    }
    LaunchedEffect(state) {
        snapshotFlow {
            if(!state.isScrollInProgress || synchronizing) null else {
                val layout=state.layoutInfo
                val center=(layout.viewportStartOffset+layout.viewportEndOffset)/2
                layout.visibleItemsInfo.minByOrNull { abs(it.offset+it.size/2-center) }?.index
            }
        }.distinctUntilChanged().collect { index -> if(index!=null) selected(index+range.first) }
    }
    LazyColumn(modifier.height(height).semantics {
        contentDescription=description
        stateDescription="${valueText(value)} ${if (value == 1) singularUnit else unit}"
        customActions=listOf(
            CustomAccessibilityAction((if (AppLanguage.swedish) "Öka $unit" else "Increase $unit")) { pick((value+1).coerceAtMost(range.last)); true },
            CustomAccessibilityAction((if (AppLanguage.swedish) "Minska $unit" else "Decrease $unit")) { pick((value-1).coerceAtLeast(range.first)); true })
    },state=state,contentPadding=PaddingValues(vertical=(height-48.dp)/2),
        flingBehavior=rememberSnapFlingBehavior(state,snapPosition=SnapPosition.Center)) {
        items(range.count(),key={it}) { index ->
            val number=index+range.first
            Box(Modifier.fillMaxWidth().height(48.dp).clickable {
                pick(number)
            },contentAlignment=Alignment.Center) {
                // Neighbours recede with distance, so the wheel reads as a curve rather than a list.
                val distance=abs(number-value)
                Text(valueText(number),fontSize=when(distance) {0 -> 36.sp; 1 -> 25.sp; else -> 22.sp},
                    fontWeight=FontWeight.Light,color=when(distance) {0 -> Sage; 1 -> Quiet.copy(alpha=.7f); else -> Quiet.copy(alpha=.4f)})
            }
        }
    }
    // A tapped row and accessibility adjustments should also physically center the wheel.
    LaunchedEffect(value,state.isScrollInProgress) {
        if(!state.isScrollInProgress && !synchronizing) state.scrollToItem(value-range.first)
    }
}

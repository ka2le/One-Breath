@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.onebreath

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
fun TimePicker(value: Int, chime: Int, onChange: (minutes: Int, chime: Int) -> Unit) {
    val fittedBell=snapChime(chime,value)
    fun duration(minutes: Int) {
        onChange(minutes,resizeChime(fittedBell,value,minutes))
    }
    var reset by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().height(240.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight(),contentAlignment=Alignment.Center) {
                Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(16.dp)).background(Sage.copy(alpha=0.08f)))
                Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically) {
                    NumberWheel(value,1..180,reset,Modifier.weight(1f)) { duration(it) }
                    Text("min",fontSize=15.sp,color=Quiet,modifier=Modifier.width(48.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            ChimeSlider(value,fittedBell,Modifier.width(72.dp).fillMaxHeight()) { onChange(value,it) }
        }
        Row(Modifier.fillMaxWidth().padding(vertical=16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf(5,10,20,30).forEach { minutes ->
                FilterChip(selected=value==minutes,onClick={ duration(minutes); reset++ },
                    label={ Text("$minutes",fontSize=15.sp) },modifier=Modifier.weight(1f).heightIn(min=48.dp)
                        .semantics {contentDescription=(if (AppLanguage.swedish) "Förval på $minutes min" else "$minutes minute preset")},
                    colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Sage.copy(alpha=.14f),selectedLabelColor=Sage))
            }
        }
    }
}


/** Vertical slider over practical second/minute intervals that fit the duration. Off is at the bottom. */
@Composable
private fun ChimeSlider(minutes: Int, value: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    val choices=remember(minutes) {chimeIntervals(minutes)}
    val index=choices.indexOf(value).coerceAtLeast(0)
    val change by rememberUpdatedState(onChange)
    Column(modifier,horizontalAlignment=Alignment.CenterHorizontally) {
        BreathIcon(if(value==0) Mark.MUTE else Mark.BELL,color=if(value==0) Quiet else Sky)
        Text(chimeLabel(value),fontSize=13.sp,color=if(value==0) Quiet else Sky,modifier=Modifier.padding(top=4.dp,bottom=6.dp))
        Canvas(Modifier.weight(1f).fillMaxWidth()
            .pointerInput(choices) {
                awaitEachGesture {
                    val top=10.dp.toPx(); val bottom=size.height-10.dp.toPx()
                    fun pick(y: Float) = change(choices[((1f-(y-top)/(bottom-top)).coerceIn(0f,1f)*choices.lastIndex).roundToInt()])
                    val down=awaitFirstDown(); down.consume(); pick(down.position.y)
                    drag(down.id) { it.consume(); pick(it.position.y) }
                }
            }
            .semantics {
                contentDescription=uiText("Interval chime slider", "Reglage för intervallsignal")
                stateDescription=if(value==0) uiText("Off", "Av") else (if (AppLanguage.swedish) "Intervall: ${chimeLabel(value)}" else "Every ${chimeLabel(value)}")
                progressBarRangeInfo=ProgressBarRangeInfo(index.toFloat(),0f..choices.lastIndex.toFloat(),choices.size-2)
                setProgress { v -> change(choices[v.roundToInt().coerceIn(0,choices.lastIndex)]); true }
            }) {
            val x=size.width/2; val top=10.dp.toPx(); val bottom=size.height-10.dp.toPx()
            val y=bottom-(bottom-top)*index/choices.lastIndex
            drawLine(Line,Offset(x,top),Offset(x,bottom),4.dp.toPx(),StrokeCap.Round)
            if(value>0) drawLine(Sky,Offset(x,y),Offset(x,bottom),4.dp.toPx(),StrokeCap.Round)
            for(fraction in listOf(.25f,.5f,.75f)) {
                val ty=bottom-(bottom-top)*fraction
                drawLine(Quiet.copy(alpha=.35f),Offset(x+8.dp.toPx(),ty),Offset(x+13.dp.toPx(),ty),1.dp.toPx(),StrokeCap.Round)
            }
            drawCircle(if(value==0) Quiet else Sky,11.dp.toPx(),Offset(x,y))
            drawCircle(Panel,4.dp.toPx(),Offset(x,y))
        }
    }
}

@Composable
fun NumberWheel(value: Int, range: IntRange, reset: Int, modifier: Modifier,
    description: String = uiText("Meditation minutes wheel", "Minuthjul för meditation"), unit: String = uiText("minutes", "minuter"), height: Dp = 240.dp,
    valueText: (Int) -> String = { it.toString() }, onSelect: (Int) -> Unit) {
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
        stateDescription="${valueText(value)} $unit"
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
                Text(valueText(number),fontSize=if(number==value) 36.sp else 25.sp,
                    fontWeight=FontWeight.Light,color=if(number==value) Sage else Quiet.copy(alpha=.45f))
            }
        }
    }
    // A tapped row and accessibility adjustments should also physically center the wheel.
    LaunchedEffect(value,state.isScrollInProgress) {
        if(!state.isScrollInProgress && !synchronizing) state.scrollToItem(value-range.first)
    }
}

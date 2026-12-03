package dev.kalle.onebreath

import android.app.KeyguardManager
import android.os.PowerManager
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private enum class HistoryMetric(val label: String,val mark: Mark) {
    MEDITATION("Meditation",Mark.MEDITATE), LIMITS("Limits",Mark.BLOCK), USAGE("App time",Mark.HISTORY)
}

@Composable
fun HistoryScreen(store: BreathStore,usageReady: Boolean,onUsageAccess: () -> Unit) {
    val history by store.history.collectAsStateWithLifecycle()
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    var today by remember { mutableStateOf(LocalDate.now()) }
    var month by rememberSaveable { mutableStateOf(false) }
    var metricIndex by rememberSaveable { mutableIntStateOf(0) }
    var selectedEpochDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var usageFailed by remember { mutableStateOf(false) }
    LaunchedEffect(owner,usageReady) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while(isActive) {
                today=LocalDate.now()
                if(usageReady && context.getSystemService(PowerManager::class.java).isInteractive &&
                    !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
                    val result=withContext(Dispatchers.IO) { runCatching { readAppUsageDays(context) } }
                    usageFailed=result.isFailure
                    result.getOrNull()?.let(store::saveUsageTotals)
                }
                delay(30_000)
            }
        }
    }
    val count=if(month) 30 else 7
    val selectedDay=LocalDate.ofEpochDay(selectedEpochDay).coerceAtMost(today)
    val end=historyPeriodEnd(today,selectedDay,count)
    val start=end.minusDays(count-1L)
    val days=List(count) {start.plusDays(it.toLong())}
    val metric=HistoryMetric.entries[metricIndex]
    fun value(day: LocalDate): Long? {
        val record=history[day]
        return when(metric) {
            HistoryMetric.MEDITATION -> if(day<store.historySince) null else record?.meditationMs ?: 0
            HistoryMetric.LIMITS -> completedLimitValue(day,today,record)
            HistoryMetric.USAGE -> record?.appUsageMs
        }
    }
    val values=days.map(::value)
    val delta=periodDelta(values,days.map {value(it.minusDays(count.toLong()))})
    val index=java.time.temporal.ChronoUnit.DAYS.between(start,selectedDay).toInt().coerceIn(0,count-1)
    fun selectIndex(value: Int) { selectedEpochDay=days[value.coerceIn(0,count-1)].toEpochDay() }
    val day=days[index]
    val dayRecord=history[day]
    val limitStatuses=days.map {limitDayStatus(it,today,history[it])}
    val detail=when(metric) {
        HistoryMetric.MEDITATION -> values[index]?.let {
            val sessions=dayRecord?.sessions ?: 0
            "${durationLabel(it)} · $sessions ${if(sessions==1) "session" else "sessions"}"
        } ?: "No data"
        HistoryMetric.LIMITS -> limitStatuses[index].label
        HistoryMetric.USAGE -> values[index]?.let(::durationLabel) ?: "No data"
    }
    val meditationStreak=streak(history.filterValues {it.sessions>0}.keys,today)
    val longestLimitStreak=streak(history.filterValues {it.withinLimits}.keys,today,completedDaysOnly=true).longest
    val currentLimitDays=currentLimitStreak(history,today)
    val dateFormat=DateTimeFormatter.ofPattern("d MMM",Locale.getDefault())
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Panel).padding(4.dp)) {
            listOf(false to "Week",true to "Month").forEach { (isMonth,label) ->
                Box(Modifier.weight(1f).heightIn(min=48.dp).clip(RoundedCornerShape(20.dp)).background(if(month==isMonth) Sage.copy(alpha=.13f) else Color.Transparent)
                    .selectable(month==isMonth,role=Role.Tab) {month=isMonth},contentAlignment=Alignment.Center) {
                    Text(label,color=if(month==isMonth) Sage else Quiet)
                }
            }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            IconAction(Mark.BACK,"Previous period") {selectedEpochDay=end.minusDays(count.toLong()).toEpochDay()}
            Text("${start.format(dateFormat)} – ${end.format(dateFormat)}",Modifier.weight(1f),color=Quiet,
                textAlign=androidx.compose.ui.text.style.TextAlign.Center,fontSize=14.sp)
            if(selectedDay != today) TextButton(onClick={selectedEpochDay=today.toEpochDay()},modifier=Modifier.heightIn(min=48.dp)) {Text("Today")}
            IconButton(onClick={selectedEpochDay=end.plusDays(count.toLong()).coerceAtMost(today).toEpochDay()},enabled=end<today,modifier=Modifier.size(48.dp).semantics {contentDescription="Next period"}) {
                BreathIcon(Mark.ARROW,color=if(end<today) Quiet else Line)
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            HistoryMetric.entries.forEachIndexed { i,item ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(if(i==metricIndex) Sage.copy(alpha=.1f) else Panel)
                    .selectable(i==metricIndex,role=Role.Tab) {metricIndex=i}
                    .semantics {contentDescription="${item.label} graph"}.padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    BreathIcon(item.mark,modifier=Modifier.size(20.dp),color=if(i==metricIndex) Sage else Quiet)
                    Text(item.label,fontSize=12.sp,color=if(i==metricIndex) Sage else Quiet,modifier=Modifier.padding(top=6.dp))
                }
            }
        }
        Surface(shape=RoundedCornerShape(24.dp),color=Panel,border=BorderStroke(1.dp,Line)) {
            Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if(values.all {it==null}) "—" else if(metric==HistoryMetric.LIMITS) dayLabel(values.filterNotNull().sum().toInt()) else durationLabel(values.filterNotNull().sum()),
                            fontSize=26.sp,color=Paper)
                        if(metric==HistoryMetric.USAGE) Text("${values.count {it!=null}}/$count days available",fontSize=12.sp,color=Quiet)
                    }
                    Text(if(delta==null) "Δ —" else "Δ ${if(delta>0) "+" else ""}${delta.roundToInt()}%",fontSize=14.sp,color=Quiet)
                }
                Text("vs previous $count days",fontSize=12.sp,color=Quiet)
                Canvas(Modifier.fillMaxWidth().height(150.dp)
                    .pointerInput(days,metric) {detectTapGestures {selectIndex((it.x/size.width*count).toInt())}}
                    .semantics {
                        contentDescription="Daily ${metric.label.lowercase()} chart"
                        stateDescription="${day.format(dateFormat)}: $detail"
                        progressBarRangeInfo=ProgressBarRangeInfo(index.toFloat(),0f..(count-1).toFloat(),count-2)
                        setProgress {selectIndex(it.roundToInt()); true}
                        customActions=listOf(CustomAccessibilityAction("Previous day") {selectIndex(index-1);true},
                            CustomAccessibilityAction("Next day") {selectIndex(index+1);true})
                    }) {
                    val cell=size.width/count; val max=(values.filterNotNull().maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
                    values.forEachIndexed { i,v ->
                        val w=cell*if(month) .55f else .58f
                        val h=if(v==null || v==0L) 3.dp.toPx() else (size.height-8.dp.toPx())*v/max
                        val color=when {
                            metric==HistoryMetric.LIMITS && limitStatuses[i]==LimitDayStatus.OVER_LIMIT -> OverAllowance
                            metric==HistoryMetric.LIMITS && limitStatuses[i]==LimitDayStatus.ON_TRACK -> Sage.copy(alpha=.5f)
                            v==null -> Quiet.copy(alpha=.2f)
                            else -> if(i==index) Sage else Sage.copy(alpha=.5f)
                        }
                        drawRoundRect(color,Offset(i*cell+(cell-w)/2,size.height-h),Size(w,h),CornerRadius(4.dp.toPx()))
                        if(i==index) drawCircle(Paper,2.dp.toPx(),Offset((i+.5f)*cell,2.dp.toPx()))
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(start.format(dateFormat),fontSize=12.sp,color=Quiet); Text(end.format(dateFormat),fontSize=12.sp,color=Quiet)
                }
                Text("${day.format(dateFormat)} · $detail",fontSize=14.sp,color=if(metric==HistoryMetric.LIMITS && dayRecord?.limitExceeded==true) OverAllowance else Sage)
                if(metric==HistoryMetric.USAGE && !usageReady) TextButton(onClick=onUsageAccess,modifier=Modifier.heightIn(min=48.dp)) {Text("Usage access")}
                if(metric==HistoryMetric.USAGE && usageFailed) Text("Usage unavailable",fontSize=13.sp,color=Quiet)
            }
        }
        StatsCard(Mark.MEDITATE,"Meditation",listOf(
            "Current streak" to dayLabel(meditationStreak.current), "Longest streak" to dayLabel(meditationStreak.longest),
            "Total time" to durationLabel(history.values.sumOf {it.meditationMs}), "Sessions" to "${history.values.sumOf {it.sessions}}"))
        StatsCard(Mark.BLOCK,"Limits",listOf(
            "Current streak" to dayLabel(currentLimitDays), "Longest streak" to dayLabel(longestLimitStreak),
            "Days within limits" to "${history.count {it.key<today && it.value.withinLimits}}",
            "Total opens" to "${history.values.sumOf {it.opens}}"))
        val usageValues=days.mapNotNull {history[it]?.appUsageMs}
        StatsCard(Mark.HISTORY,"App time · $count days",listOf(
            "Total time · ${usageValues.size}/$count days available" to if(usageValues.isEmpty()) "—" else durationLabel(usageValues.sum()),
            "Daily average" to if(usageValues.isEmpty()) "—" else durationLabel(usageValues.sum()/usageValues.size)))
    }
}

@Composable
private fun StatsCard(mark: Mark,label: String,values: List<Pair<String,String>>) {
    Surface(shape=RoundedCornerShape(24.dp),color=Panel,border=BorderStroke(1.dp,Line)) {
        Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                BreathIcon(mark,modifier=Modifier.size(20.dp)); Text(label,Modifier.padding(start=10.dp),fontSize=14.sp,color=Sage)
            }
            values.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    row.forEach { (name,value) ->
                        Column(Modifier.weight(1f)) {
                            Text(value,fontSize=23.sp,color=Paper)
                            Text(name,fontSize=12.sp,color=Quiet,modifier=Modifier.padding(top=4.dp))
                        }
                    }
                    if(row.size==1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

fun durationLabel(ms: Long): String {
    if(ms in 1..59_999) return "<1 min"
    val minutes=ms/60_000
    return if(minutes<60) "$minutes min" else "${minutes/60} h ${minutes%60} min"
}

private fun dayLabel(value: Int) = "$value ${if(value==1) "day" else "days"}"

package dev.kalle.onebreath

import android.app.KeyguardManager
import android.os.PowerManager
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private enum class HistoryMetric(private val labelEn: String,val mark: Mark) {
    MEDITATION("Meditation",Mark.MEDITATE), LIMITS("Limits",Mark.BLOCK), USAGE("App time",Mark.HISTORY);

    val label: String get() = enumText(labelEn)
}

@Composable
fun HistoryScreen(store: BreathStore,usageReady: Boolean,month: Boolean,onUsageAccess: () -> Unit) {
    val undo = remember { SnackbarHostState() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { undo.currentSnackbarData?.dismiss() }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        HistoryContent(store, usageReady, month, onUsageAccess, undo, Modifier.weight(1f))
        SnackbarHost(undo) { data ->
            Snackbar(modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                shape = RoundedCornerShape(20.dp), containerColor = Line, contentColor = Paper,
                action = {
                    Button(onClick = data::performAction, contentPadding = PaddingValues(horizontal = 16.dp)) {
                        Text(data.visuals.actionLabel.orEmpty())
                    }
                }) { Text(data.visuals.message) }
        }
    }
}

@Composable
private fun HistoryContent(store: BreathStore, usageReady: Boolean, month: Boolean, onUsageAccess: () -> Unit,
                           undo: SnackbarHostState, modifier: Modifier) {
    val history by store.history.collectAsStateWithLifecycle()
    val streakGap by store.meditationStreakGap.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    var today by remember { mutableStateOf(LocalDate.now()) }
    var metricIndex by rememberSaveable { mutableIntStateOf(0) }
    var selectedEpochDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var usageFailed by remember { mutableStateOf(false) }
    var registering by rememberSaveable { mutableStateOf(false) }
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
            HistoryMetric.MEDITATION -> if(day<store.historySince && (record?.completedSessions ?: 0)==0) null else record?.meditationMs ?: 0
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
            val sessions=dayRecord?.completedSessions ?: 0
            val registered=dayRecord?.registeredSessions ?: 0
            (if (AppLanguage.swedish) "${durationLabel(it)} · $sessions pass" else "${durationLabel(it)} · $sessions ${if(sessions==1) "session" else "sessions"}") +
                if(registered>0) (if (AppLanguage.swedish) " · $registered ${if (registered == 1) "registrerat" else "registrerade"}" else " · $registered registered") else ""
        } ?: uiText("No data", "Inga uppgifter")
        HistoryMetric.LIMITS -> limitStatuses[index].label
        HistoryMetric.USAGE -> values[index]?.let(::durationLabel) ?: uiText("No data", "Inga uppgifter")
    }
    val meditationStreak=meditationStreak(history.filterValues {it.completedSessions>0}.keys,today,streakGap)
    val longestLimitStreak=streak(history.filterValues {it.withinLimits}.keys,today,completedDaysOnly=true).longest
    val currentLimitDays=currentLimitStreak(history,today)
    val dateFormat=DateTimeFormatter.ofPattern("d MMM",AppLanguage.locale)
    // The period above already names both ends. Labels only identify the bars they stand under.
    val measurer=rememberTextMeasurer()
    val axisStyle=LocalTextStyle.current.copy(fontSize=12.sp,lineHeight=16.sp)
    val axis=remember(start,count,AppLanguage.locale,axisStyle,measurer) {
        days.mapIndexed { i,date ->
            val label=when {
                !month -> date.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW,AppLanguage.locale)
                (count-1-i)%7==0 -> date.dayOfMonth.toString()
                else -> null
            }
            label?.let {measurer.measure(it,axisStyle)}
        }
    }
    val axisHeight=with(LocalDensity.current) {16.sp.toDp()}+12.dp
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            // Both arrows touch the range they move. The outer glyphs line up with the card edges.
            IconAction(Mark.BACK,uiText("Previous period", "Föregående period"),Modifier.offset(x=4.dp-settingsInset())) {selectedEpochDay=end.minusDays(count.toLong()).toEpochDay()}
            Text("${start.format(dateFormat)} – ${end.format(dateFormat)}",Modifier.weight(1f),color=Paper,
                textAlign=TextAlign.Center,fontSize=15.sp,lineHeight=19.sp)
            IconButton(onClick={selectedEpochDay=end.plusDays(count.toLong()).coerceAtMost(today).toEpochDay()},enabled=end<today,modifier=Modifier.size(48.dp).semantics {contentDescription=uiText("Next period", "Nästa period")}) {
                BreathIcon(Mark.ARROW,color=if(end<today) Quiet else Quiet.copy(alpha=.35f))
            }
            TextButton(enabled=selectedDay != today, onClick={selectedEpochDay=today.toEpochDay()},modifier=Modifier.offset(x=12.dp).heightIn(min=48.dp)) {Text(uiText("Today", "I dag"))}
        }
        // The measure selects what this card shows, so it heads the card.
        Surface(shape=RoundedCornerShape(24.dp),color=Panel,border=BorderStroke(1.dp,Line)) {
            Column(Modifier.fillMaxWidth()) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(6.dp)) {
                val density=LocalDensity.current
                val stacked = maxWidth < with(density) { 12.sp.toDp() * 14 } + 12.dp
                val even = (maxWidth - 8.dp) / 3 >= with(density) { 12.sp.toDp() * 6.5f }
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp),
                    verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    HistoryMetric.entries.forEachIndexed { i,item ->
                        val cell = if (stacked && i == 0) Modifier.fillMaxWidth()
                            else Modifier.weight(if(even) 1f else when(i) { 0 -> 1.24f; 1 -> .86f; else -> 1f })
                        Column(cell.clip(RoundedCornerShape(18.dp)).background(if(i==metricIndex) Sage.copy(alpha=.13f) else Color.Transparent)
                            .selectable(i==metricIndex,role=Role.Tab) {metricIndex=i}
                            .semantics {contentDescription=(if (AppLanguage.swedish) "Diagram för ${item.label.lowercase()}" else "${item.label} graph")}.padding(vertical=9.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                            BreathIcon(item.mark,modifier=Modifier.size(22.dp),color=if(i==metricIndex) Sage else Quiet)
                            Text(item.label,fontSize=12.sp,lineHeight=16.sp,textAlign=TextAlign.Center,color=if(i==metricIndex) Sage else Quiet,modifier=Modifier.padding(top=4.dp))
                        }
                    }
                }
            }
            val plotInset = 20.dp
            val insetContent = Modifier.padding(horizontal = plotInset)
            Column(Modifier.fillMaxWidth().padding(top=10.dp,bottom=18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Row(insetContent.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1.15f)) {
                        Text(if(values.all {it==null}) "—" else if(metric==HistoryMetric.LIMITS) dayLabel(values.filterNotNull().sum().toInt()) else durationLabel(values.filterNotNull().sum()),
                            fontSize=28.sp,lineHeight=34.sp,fontWeight=FontWeight.Light,color=Paper)
                        if(metric==HistoryMetric.USAGE) Text((if (AppLanguage.swedish) "Data för ${values.count {it!=null}} av $count dagar" else "${values.count {it!=null}}/$count days available"),fontSize=12.sp,lineHeight=16.sp,color=Quiet)
                    }
                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.End) {
                        Text(if(delta==null) "Δ —" else "Δ ${if(delta>0) "+" else ""}${delta.roundToInt()}%",fontSize=15.sp,lineHeight=20.sp,color=if(delta==null) Quiet else Paper)
                        Text((if (AppLanguage.swedish) "jämfört med föregående $count dagar" else "vs previous $count days"),fontSize=12.sp,lineHeight=16.sp,color=Quiet,textAlign=TextAlign.End)
                    }
                }
                Canvas(Modifier.fillMaxWidth().height(150.dp+axisHeight)
                    // End labels can extend into the card padding. Keep the plot and its drag
                    // coordinates inset, but let taps reach the full printed date.
                    .pointerInput(days, metric, axis, axisHeight) {
                        val inset = plotInset.roundToPx()
                        detectTapGestures { tap ->
                            val onAxis = month && tap.y >= size.height - axisHeight.toPx()
                            historyChartTap(tap.x - inset, size.width - 2f * inset, count) { i ->
                                if (onAxis) axis[i]?.size?.width ?: 0 else 0
                            }?.let(::selectIndex)
                        }
                    }
                    .then(insetContent)
                    .pointerInput(days,metric) {
                        detectHorizontalDragGestures { change, _ ->
                            selectIndex((change.position.x/size.width*count).toInt())
                        }
                    }
                    .semantics {
                        contentDescription=(if (AppLanguage.swedish) "Dagligt diagram över ${metric.label.lowercase()}" else "Daily ${metric.label.lowercase()} chart")
                        stateDescription="${day.format(dateFormat)}: $detail"
                        progressBarRangeInfo=ProgressBarRangeInfo(index.toFloat(),0f..(count-1).toFloat(),count-2)
                        setProgress {selectIndex(it.roundToInt()); true}
                        customActions=listOf(CustomAccessibilityAction(uiText("Previous day", "Föregående dag")) {selectIndex(index-1);true},
                            CustomAccessibilityAction(uiText("Next day", "Nästa dag")) {selectIndex(index+1);true})
                    }) {
                    val cell=size.width/count; val max=(values.filterNotNull().maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
                    val ground=size.height-axisHeight.toPx()
                    // One quiet column ties the selected bar to its day.
                    val column=min(cell,40.dp.toPx())
                    drawRoundRect(Sage.copy(alpha=.08f),Offset((index+.5f)*cell-column/2,0f),Size(column,size.height),
                        CornerRadius(min(column/2,14.dp.toPx())))
                    drawLine(Line,Offset(0f,ground),Offset(size.width,ground),1.dp.toPx())
                    values.forEachIndexed { i,v ->
                        axis.getOrNull(i)?.let { label ->
                            val x=(i+.5f)*cell-label.size.width/2f
                            drawText(label,if(i==index) Sage else Quiet,Offset(x,ground+(size.height-ground-label.size.height)/2))
                        }
                        val w=min(cell*.55f,14.dp.toPx())
                        val lift=ground-3.dp.toPx()
                        // Missing days are a dot, measured zeroes a dash.
                        if(v==null && !(metric==HistoryMetric.LIMITS && limitStatuses[i]!=LimitDayStatus.NOT_TRACKED)) {
                            drawCircle(Quiet.copy(alpha=.45f),1.5.dp.toPx(),Offset((i+.5f)*cell,lift-1.5.dp.toPx()))
                            return@forEachIndexed
                        }
                        val h=if(v==null || v==0L) 3.dp.toPx() else ((lift-10.dp.toPx())*v/max).coerceAtLeast(3.dp.toPx())
                        val color=when {
                            metric==HistoryMetric.LIMITS && limitStatuses[i]==LimitDayStatus.OVER_LIMIT -> OverAllowance
                            metric==HistoryMetric.LIMITS && limitStatuses[i]==LimitDayStatus.ON_TRACK -> Sage.copy(alpha=.5f)
                            else -> if(i==index) Sage else Sage.copy(alpha=.5f)
                        }
                        drawRoundRect(color,Offset(i*cell+(cell-w)/2,lift-h),Size(w,h),CornerRadius(min(w,h)/2))
                    }
                }
                Text("${day.format(dateFormat)} · $detail",insetContent,fontSize=14.sp,color=if(metric==HistoryMetric.LIMITS && dayRecord?.limitExceeded==true) OverAllowance else Sage)
                if(metric==HistoryMetric.USAGE && !usageReady) TextButton(onClick=onUsageAccess,modifier=insetContent.heightIn(min=48.dp)) {Text(uiText("Usage access", "Åtkomst till användningsdata"))}
                if(metric==HistoryMetric.USAGE && usageFailed) Text(uiText("Usage unavailable", "Användningsdata saknas"),insetContent,fontSize=13.sp,color=Quiet)
            }
            }
        }
        MeditationHistoryCard(meditationStreak, streakGap, history, onGapChange=store::meditationStreakGap, onRegister={
            undo.currentSnackbarData?.dismiss()
            registering = true
        })
        StatsCard(Mark.BLOCK,uiText("Limits", "Gränser"),listOf(
            uiText("Current streak", "Pågående svit") to dayLabel(currentLimitDays), uiText("Longest streak", "Längsta svit") to dayLabel(longestLimitStreak),
            uiText("Days within limits", "Dagar inom gränserna") to "${history.count {it.key<today && it.value.withinLimits}}",
            uiText("Total opens", "Antal öppningar") to "${history.values.sumOf {it.opens}}"))
        val usageValues=days.mapNotNull {history[it]?.appUsageMs}
        StatsCard(Mark.HISTORY,(if (AppLanguage.swedish) "Apptid · $count dagar" else "App time · $count days"),listOf(
            (if (AppLanguage.swedish) "Total tid · data för ${usageValues.size} av $count dagar" else "Total time · ${usageValues.size}/$count days available") to if(usageValues.isEmpty()) "—" else durationLabel(usageValues.sum()),
            uiText("Daily average", "Dagligt snitt") to if(usageValues.isEmpty()) "—" else durationLabel(usageValues.sum()/usageValues.size)))
    }
    if(registering) RegisterMeditationPicker(selectedDay, today, history, onDismiss={registering=false}) { change ->
        if(store.changeRegistration(change)) {
            selectedEpochDay=change.day.toEpochDay()
            metricIndex=HistoryMetric.MEDITATION.ordinal
            registering=false
            scope.launch {
                val date = change.day.format(DateTimeFormatter.ofPattern("d MMM uuuu", AppLanguage.locale))
                val result = if (change.removed) uiText("Removed", "Borttagen") else uiText("Registered", "Registrerad")
                val action = undo.showSnackbar("$result\n$date", uiText("Undo", "Ångra"), duration = SnackbarDuration.Short)
                if (action == SnackbarResult.ActionPerformed) store.changeRegistration(change.inverse())
            }
        }
    }
}

/** Coordinates are relative to the plot. Only the printed dates can reach into its margins. */
internal fun historyChartTap(x: Float, width: Float, count: Int, labelWidth: (Int) -> Int): Int? {
    val cell = width / count
    for (i in 0 until count) {
        if (abs(x - (i + .5f) * cell) < labelWidth(i) / 2f) return i
    }
    return if (x in 0f..width && width > 0f) (x / width * count).toInt().coerceAtMost(count - 1) else null
}

@Composable
private fun StatsCard(mark: Mark,label: String,values: List<Pair<String,String>>) {
    Surface(shape=RoundedCornerShape(24.dp),color=Panel,border=BorderStroke(1.dp,Line)) {
        Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                BreathIcon(mark,modifier=Modifier.size(22.dp)); Text(label,Modifier.padding(start=10.dp),fontSize=14.sp,color=Sage)
            }
            values.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    row.forEach { (name,value) ->
                        Column(Modifier.weight(1f)) {
                            Text(value,fontSize=24.sp,lineHeight=30.sp,fontWeight=FontWeight.Light,color=Paper)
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

private fun dayLabel(value: Int) = (if (AppLanguage.swedish) "$value ${if(value==1) "dag" else "dagar"}" else "$value ${if(value==1) "day" else "days"}")

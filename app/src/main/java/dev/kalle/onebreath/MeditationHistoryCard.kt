@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.onebreath

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun MeditationHistoryCard(
    streak: Streak, gapDays: Int, history: Map<LocalDate, DayRecord>,
    onGapChange: (Int) -> Unit, onRegister: () -> Unit
) {
    var help by rememberSaveable { mutableStateOf(false) }
    Surface(shape=RoundedCornerShape(24.dp),color=Panel,border=BorderStroke(1.dp,Line)) {
        Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                BreathIcon(Mark.MEDITATE,modifier=Modifier.size(22.dp))
                Text("Meditation",Modifier.weight(1f).padding(start=10.dp),fontSize=14.sp,color=Sage)
                IconAction(Mark.INFO,uiText("About meditation streaks", "Om meditationssviter"),Modifier.offset(x=12.dp)) {help=true}
            }
            val narrow = with(LocalDensity.current) {
                androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() < 360.dp || fontScale > 1.2f
            }
            val register: @Composable (Modifier) -> Unit = { modifier ->
                FilledTonalButton(onClick=onRegister,modifier=modifier.heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=16.dp),
                    colors=ButtonDefaults.filledTonalButtonColors(containerColor=Sage.copy(alpha=.14f),contentColor=Sage)) {
                    Text(uiText("Register meditation", "Registrera meditation"),textAlign=TextAlign.Center)
                }
            }
            val current = uiText("Current streak", "Pågående svit")
            if (narrow) {
                MeditationStat(current,dayLabel(streak.current))
                register(Modifier.fillMaxWidth())
            } else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                MeditationStat(current,dayLabel(streak.current),Modifier.weight(1f))
                register(Modifier)
            }
            val gapLabel = uiText("Streak gap", "Tillåtet uppehåll")
            if (narrow) Text(gapLabel,fontSize=14.sp,color=Quiet)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                if (!narrow) Text(gapLabel,Modifier.weight(1f),fontSize=14.sp,color=Quiet)
                // Plus ends on the card's inner edge, like the button and info glyph above.
                Row(Modifier.offset(x=if(narrow) 0.dp else 14.dp),verticalAlignment=Alignment.CenterVertically) {
                    val shorter=gapDays>1; val longer=gapDays<MAX_MEDITATION_STREAK_GAP
                    IconButton(onClick={onGapChange(gapDays-1)},enabled=shorter,modifier=Modifier.size(48.dp)
                        .semantics {contentDescription=uiText("Shorter meditation streak gap", "Kortare uppehåll i meditationssviten")}) {
                        BreathIcon(Mark.MINUS,color=if(shorter) Sage else Quiet.copy(alpha=.4f))
                    }
                    Text(dayLabel(gapDays),fontSize=15.sp,color=Paper,textAlign=TextAlign.Center,
                        modifier=Modifier.widthIn(min=with(LocalDensity.current) {15.sp.toDp()*3.6f}).semantics {
                            contentDescription=(if (AppLanguage.swedish) "Uppehåll i meditationssviten: ${dayLabel(gapDays)}" else "Meditation streak gap: ${dayLabel(gapDays)}")
                        })
                    IconButton(onClick={onGapChange(gapDays+1)},enabled=longer,modifier=Modifier.size(48.dp)
                        .semantics {contentDescription=uiText("Longer meditation streak gap", "Längre uppehåll i meditationssviten")}) {
                        BreathIcon(Mark.ADD,color=if(longer) Sage else Quiet.copy(alpha=.4f))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                MeditationStat(uiText("Longest streak", "Längsta svit"),dayLabel(streak.longest),Modifier.weight(1f))
                MeditationStat(uiText("Sessions", "Pass"),"${history.values.sumOf {it.completedSessions}}",Modifier.weight(1f))
            }
            MeditationStat(uiText("Time in app", "Tid i appen"),durationLabel(history.values.sumOf {it.meditationMs}))
        }
    }
    if(help) SettingsSheet(onDismissRequest={help=false}) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=28.dp).padding(bottom=28.dp),verticalArrangement=Arrangement.spacedBy(18.dp)) {
            Text(uiText("The streak counts days with a completed meditation. More than one session on the same day still adds one streak day. Missed days add no days to the count.", "Sviten räknar dagar med slutförd meditation. Flera pass samma dag räknas som en enda dag i sviten. Överhoppade dagar läggs inte till."))
            Text(uiText("Streak gap is the maximum calendar-day distance between meditations. With 3 days, meditating on Monday and again on Thursday keeps the streak running. You have until the end of Thursday; on Friday it ends if you have not meditated. Changing the gap recalculates current and longest streaks.", "Tillåtet uppehåll är det största avståndet i kalenderdagar mellan meditationerna. Med tre dagar behåller du sviten om du mediterar på måndag och igen på torsdag. Du har till slutet av torsdagen på dig. På fredag bryts sviten om du inte har mediterat. När du ändrar uppehållet räknas både pågående och längsta svit om."))
            Text(uiText("Register meditation adds one completed session on the chosen date, including before you installed the app. It counts for streaks and reminder eligibility, without adding minutes. To remove an entry later, choose its date under Register meditation and tap Remove 1. Undo appears briefly after each change. In-app sessions and recorded time stay intact.", "Registrera meditation lägger till ett slutfört pass på valt datum, även före installationen. Passet räknas för sviter och påminnelser utan att lägga till minuter. Vill du ta bort en registrering senare väljer du datumet under Registrera meditation och trycker på Ta bort 1. Ångra visas en kort stund efter varje ändring. Pass i appen och uppmätt tid finns kvar."))
        }
    }
}

@Composable
private fun MeditationStat(name: String,value: String,modifier: Modifier=Modifier) {
    Column(modifier) {
        Text(value,fontSize=24.sp,lineHeight=30.sp,fontWeight=FontWeight.Light,color=Paper)
        Text(name,fontSize=12.sp,color=Quiet,modifier=Modifier.padding(top=4.dp))
    }
}

private fun dayLabel(value: Int) = (if (AppLanguage.swedish) "$value ${if(value==1) "dag" else "dagar"}" else "$value ${if(value==1) "day" else "days"}")

@Composable
fun RegisterMeditationPicker(initialDay: LocalDate,today: LocalDate,history: Map<LocalDate, DayRecord>,
                             onDismiss: () -> Unit,onConfirm: (RegistrationChange) -> Unit) {
    // Material date-picker milliseconds describe UTC dates, not instants in the user's zone.
    val picker=rememberDatePickerState(
        initialSelectedDateMillis=initialDay.coerceAtMost(today).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates=remember(today) {object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()<=today
            override fun isSelectableYear(year: Int) = year<=today.year
        }})
    val selected=picker.selectedDateMillis?.let {Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()}
    // DatePickerDialog forces a 360dp surface even on smaller windows. Keep the Material
    // calendar, month swipes and year picker inside the real available width instead.
    Dialog(onDismissRequest=onDismiss, properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.widthIn(max=400.dp).fillMaxWidth(), shape=RoundedCornerShape(24.dp), color=Panel) {
            Column {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill=false)) {
                    val narrow = maxWidth < 360.dp
                    val shortMonth = with(LocalDensity.current) { maxWidth < 116.dp + 14.sp.toDp() * 9.5f }
                    // Material adds 12dp on each side of its seven day columns.
                    val cell = ((maxWidth - 24.dp) / 7).coerceIn(40.dp,48.dp)
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides cell) {
                        DatePicker(picker,title=null,showModeToggle=false,
                            modifier=Modifier.verticalScroll(rememberScrollState()),
                            colors=DatePickerDefaults.colors(containerColor=Panel),
                            dateFormatter=DatePickerDefaults.dateFormatter(yearSelectionSkeleton=if(shortMonth) "yMMM" else "yMMMM"),
                            headline={
                                val format = DateTimeFormatter.ofPattern(if(narrow && !shortMonth) "d MMM uuuu" else "d MMMM uuuu", AppLanguage.locale)
                                Text(selected?.format(format).orEmpty(), Modifier.padding(horizontal=20.dp, vertical=12.dp),
                                    fontSize=22.sp, lineHeight=28.sp, color=Sage)
                            })
                    }
                }
                RegistrationActions(selected, today, history, onDismiss, onConfirm)
            }
        }
    }
}

@Composable
private fun RegistrationActions(selected: LocalDate?, today: LocalDate, history: Map<LocalDate, DayRecord>,
                                onDismiss: () -> Unit, onConfirm: (RegistrationChange) -> Unit) {
    val current = history[selected]
    val fullest = remember(history) {
        history.values.firstOrNull { it.registeredSessions > 0 }
            ?: history.values.firstOrNull { it.completedSessions > 0 }
    }
    val actions: @Composable (DayRecord?, Boolean) -> Unit = { record, active ->
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (selected != null && (record?.registeredSessions ?: 0) > 0) {
                val date = selected.format(DateTimeFormatter.ofPattern("d MMM uuuu", AppLanguage.locale))
                TextButton(onClick = { onConfirm(RegistrationChange(selected, removed = true)) }, enabled = active,
                    modifier = Modifier.semantics {
                        contentDescription = uiText("Remove 1 registration for $date", "Ta bort 1 registrering för $date")
                    }) { Text(uiText("Remove 1", "Ta bort 1"), color = OverAllowance) }
            }
            TextButton(onClick = onDismiss, enabled = active) { Text(uiText("Cancel", "Avbryt")) }
            TextButton(onClick = { selected?.let { onConfirm(RegistrationChange(it)) } },
                enabled = active && selected != null && selected <= today) {
                val another = (record?.completedSessions ?: 0) > 0
                Text(if (another) uiText("Add another", "Lägg till ett till") else uiText("Confirm", "Bekräfta"))
            }
        }
    }
    // Measure the longest available set with the actual localized buttons. Only place the
    // current actions, bottom-aligned, so switching dates cannot recenter the calendar.
    Layout(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), content = {
        actions(current, true)
        if (fullest != null && (current?.registeredSessions ?: 0) == 0) actions(fullest, false)
    }) { rows, constraints ->
        val visible = rows.first().measure(constraints)
        val height = maxOf(visible.height, rows.getOrNull(1)?.measure(constraints)?.height ?: 0)
        layout(visible.width, height) { visible.placeRelative(0, height - visible.height) }
    }
}

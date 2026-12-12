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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun MeditationHistoryCard(
    streak: Streak, gapDays: Int, history: Map<LocalDate, DayRecord>, undoDay: LocalDate?,
    onGapChange: (Int) -> Unit, onRegister: () -> Unit, onUndo: () -> Unit
) {
    var help by rememberSaveable { mutableStateOf(false) }
    Surface(shape=RoundedCornerShape(24.dp),color=Panel,border=BorderStroke(1.dp,Line)) {
        Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                BreathIcon(Mark.MEDITATE,modifier=Modifier.size(20.dp))
                Text("Meditation",Modifier.weight(1f).padding(start=10.dp),fontSize=14.sp,color=Sage)
                IconAction(Mark.INFO,uiText("About meditation streaks", "Om meditationssviter")) {help=true}
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                MeditationStat(uiText("Current streak", "Pågående svit"),dayLabel(streak.current),Modifier.weight(1f))
                TextButton(onClick=onRegister,modifier=Modifier.weight(1f).heightIn(min=48.dp)) {Text(uiText("Register meditation", "Registrera meditation"))}
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(uiText("Streak gap", "Tillåtet uppehåll"),Modifier.weight(1f),fontSize=14.sp,color=Quiet)
                IconButton(onClick={onGapChange(gapDays-1)},enabled=gapDays>1,modifier=Modifier.size(48.dp)
                    .semantics {contentDescription=uiText("Shorter meditation streak gap", "Kortare uppehåll i meditationssviten")}) {Text("−",fontSize=24.sp)}
                Text(dayLabel(gapDays),fontSize=14.sp,color=Paper,modifier=Modifier.semantics {
                    contentDescription=(if (AppLanguage.swedish) "Uppehåll i meditationssviten: ${dayLabel(gapDays)}" else "Meditation streak gap: ${dayLabel(gapDays)}")
                })
                IconButton(onClick={onGapChange(gapDays+1)},enabled=gapDays<MAX_MEDITATION_STREAK_GAP,modifier=Modifier.size(48.dp)
                    .semantics {contentDescription=uiText("Longer meditation streak gap", "Längre uppehåll i meditationssviten")}) {BreathIcon(Mark.ADD)}
            }
            if(undoDay!=null) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text((if (AppLanguage.swedish) "${undoDay.format(DateTimeFormatter.ofPattern("d MMM uuuu", AppLanguage.locale))} · registrerad" else "${undoDay.format(DateTimeFormatter.ofPattern("d MMM uuuu", AppLanguage.locale))} · registered"),Modifier.weight(1f),fontSize=13.sp,color=Sage)
                TextButton(onClick=onUndo,modifier=Modifier.heightIn(min=48.dp)) {Text(uiText("Undo", "Ångra"))}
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
            Text(uiText("Register meditation adds one completed session on the chosen date, including before you installed the app. It counts for streaks and reminder eligibility, without adding minutes. Undo removes only the latest registration and keeps other sessions and recorded time.", "Registrera meditation lägger till ett slutfört pass på valt datum, även före installationen. Passet räknas för sviter och påminnelser utan att lägga till minuter. Ångra tar bara bort den senaste registreringen. Övriga pass och registrerad tid finns kvar."))
        }
    }
}

@Composable
private fun MeditationStat(name: String,value: String,modifier: Modifier=Modifier) {
    Column(modifier) {
        Text(value,fontSize=23.sp,color=Paper)
        Text(name,fontSize=12.sp,color=Quiet,modifier=Modifier.padding(top=4.dp))
    }
}

private fun dayLabel(value: Int) = (if (AppLanguage.swedish) "$value ${if(value==1) "dag" else "dagar"}" else "$value ${if(value==1) "day" else "days"}")

@Composable
fun RegisterMeditationPicker(initialDay: LocalDate,today: LocalDate,onDismiss: () -> Unit,onConfirm: (LocalDate) -> Unit) {
    // Material date-picker milliseconds describe UTC dates, not instants in the user's zone.
    val picker=rememberDatePickerState(
        initialSelectedDateMillis=initialDay.coerceAtMost(today).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates=remember(today) {object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()<=today
            override fun isSelectableYear(year: Int) = year<=today.year
        }})
    val selected=picker.selectedDateMillis?.let {Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()}
    DatePickerDialog(onDismissRequest=onDismiss,confirmButton={
        TextButton(onClick={selected?.let(onConfirm)},enabled=selected!=null && selected<=today) {Text(uiText("Confirm", "Bekräfta"))}
    },dismissButton={TextButton(onClick=onDismiss) {Text(uiText("Cancel", "Avbryt"))}}) {
        DatePicker(picker,title=null,showModeToggle=false,modifier=Modifier.verticalScroll(rememberScrollState()))
    }
}

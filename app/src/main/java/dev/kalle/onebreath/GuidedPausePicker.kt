package dev.kalle.onebreath

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Uses the ordinary snapping duration wheel, with practice pause seconds as its value. */
@Composable
fun GuidedPausePicker(recording: GuidedRecording, seconds: Int, onChange: (Int) -> Unit, wheelHeight: androidx.compose.ui.unit.Dp = 240.dp) {
    var reset by remember(recording.id) { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
        Text(pauseLabel(recording.id),fontSize=14.sp,color=Quiet,modifier=Modifier.padding(top=8.dp))
        Box(Modifier.fillMaxWidth().height(wheelHeight),contentAlignment=Alignment.Center) {
            Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(16.dp)).background(Sage.copy(alpha=.08f)))
            Row(verticalAlignment=Alignment.CenterVertically) {
                key(recording.id) {
                    NumberWheel(seconds,0..GuidedPauses.MAX_SECONDS,reset,Modifier.weight(1f),uiText("Guided pause seconds wheel", "Sekundhjul för guidade pauser"),uiText("seconds", "sekunder"),
                        height=wheelHeight) { onChange(it) }
                }
                Text("s",fontSize=15.sp,color=Quiet,modifier=Modifier.width(48.dp))
            }
        }
        GuidedDurationShortcuts(recording.id,seconds,true,inSheet=true) { onChange(it); reset++ }
    }
}


@Composable
fun GuidedDurationShortcuts(id: String, seconds: Int, enabled: Boolean, inSheet: Boolean = false, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        listOf(10,15,20,30).forEach { minutes ->
            val pause = GuidedPauses.forMinutes(id,minutes)
            if(inSheet) FilterChip(selected=seconds==pause,onClick={onChange(pause)},enabled=enabled,
                label={Text("$minutes",fontSize=15.sp)},modifier=Modifier.weight(1f).heightIn(min=48.dp)
                    .semantics { contentDescription=(if (AppLanguage.swedish) "Guidat förval på $minutes min" else "$minutes minute guided preset") },
                colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Sage.copy(alpha=.14f),selectedLabelColor=Sage))
            else Surface(onClick={onChange(pause)},enabled=enabled,shape=RoundedCornerShape(20.dp),
                color=if(seconds==pause && enabled) Sage.copy(alpha=.12f) else Panel,
                modifier=Modifier.weight(1f).heightIn(min=48.dp).semantics { contentDescription=(if (AppLanguage.swedish) "Guidat förval på $minutes min" else "$minutes minute guided preset") }) {
                Text("$minutes",modifier=Modifier.padding(vertical=13.dp),fontSize=15.sp,
                    textAlign=androidx.compose.ui.text.style.TextAlign.Center,
                    color=if(seconds==pause && enabled) Sage else Quiet)
            }
        }
    }
}

internal fun pauseLabel(id: String) = if (Studio[id] == null) uiText("Pause", "Paus")
    else uiText("Avg. pause", "Snittpaus")

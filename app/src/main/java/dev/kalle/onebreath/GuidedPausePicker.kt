package dev.kalle.onebreath

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Uses the ordinary snapping duration wheel, with practice pause seconds as its value. */
@Composable
fun GuidedPausePicker(recording: GuidedRecording, seconds: Int, onChange: (Int) -> Unit, wheelHeight: androidx.compose.ui.unit.Dp = 240.dp) {
    var reset by remember(recording.id) { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
        Text(pauseLabel(recording.id),fontSize=14.sp,color=Quiet,modifier=Modifier.padding(top=8.dp))
        WheelWithUnit("s",wheelHeight,Modifier.fillMaxWidth()) { width ->
            key(recording.id) {
                NumberWheel(seconds,0..GuidedPauses.MAX_SECONDS,reset,width,uiText("Guided pause seconds wheel", "Sekundhjul för guidade pauser"),uiText("seconds", "sekunder"),
                    height=wheelHeight) { onChange(it) }
            }
        }
        GuidedDurationShortcuts(recording.id,seconds,true,inSheet=true) { onChange(it); reset++ }
    }
}


@Composable
internal fun GuidedSectionPicker(id: String, seconds: Int, sections: Int, preview: GuidedPreview,
                                 previewPause: (Int?) -> Unit, previewCount: (Int?) -> Unit,
                                 onPause: (Int) -> Unit, onShortcut: (Int) -> Unit, onSections: (Int) -> Unit) {
    val pause = uiText("Average pause", "Snittpaus")
    val amount = uiText("Amount of guidance", "Mängd guidning")
    val range = Guidance.range(id)
    val full = range.last
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            for (label in listOf(pause, amount)) {
                Text(label, Modifier.weight(1f), color = Quiet, fontSize = 14.sp, textAlign = TextAlign.Center)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Text("$seconds s", Modifier.weight(1f), color = Sky, fontSize = 18.sp, textAlign = TextAlign.Center)
            Text("$sections / $full", Modifier.weight(1f), color = Sky, fontSize = 18.sp, textAlign = TextAlign.Center)
        }
        Row(Modifier.fillMaxWidth().height(192.dp), horizontalArrangement = Arrangement.SpaceAround) {
            val track = Modifier.width(72.dp).fillMaxHeight()
            VerticalSteps(seconds, 0..GuidedPauses.MAX_SECONDS, track, pause,
                uiText("$seconds seconds", "$seconds sekunder"), onPreview = previewPause, onChange = onPause)
            VerticalSteps(sections, range, track, amount,
                uiText("$sections of $full sections", "$sections av $full avsnitt"),
                ticks = full - range.first, onPreview = previewCount, onChange = onSections)
        }
        GuidedDurationShortcuts(id, seconds, true, true, preview, sections, onShortcut)
    }
}

@Composable
internal fun GuidedDurationShortcuts(id: String, seconds: Int, enabled: Boolean, inSheet: Boolean = false,
                                     preview: GuidedPreview? = null, sections: Int = Guidance.full(id),
                                     onChange: (Int) -> Unit) {
    val full = Guidance.full(id)
    val shortcuts = remember(id, preview) {
        listOf(10,15,20,30).map { minutes ->
            minutes to (preview?.nearest(id, full, minutes * 60_000L) ?: GuidedPauses.forMinutes(id, minutes))
        }
    }
    Segments(Modifier.padding(top=8.dp),color=if(inSheet) Well else Panel) {
        shortcuts.forEach { (minutes, pause) ->
            Segment("$minutes",sections == full && seconds == pause,Modifier.semantics {
                contentDescription=uiText("$minutes minute guided preset", "Guidat förval på $minutes min")
                stateDescription=uiText("Full guidance, $full sections", "Full guidning, $full avsnitt")
            },enabled=enabled) {onChange(pause)}
        }
    }
}

internal fun pauseLabel(id: String) = if (Studio[id] == null) uiText("Pause", "Paus")
    else uiText("Avg. pause", "Snittpaus")

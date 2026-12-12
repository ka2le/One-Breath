@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.onebreath

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun BlockAllPicker(apps: List<InstalledApp>, loading: Boolean, exceptions: Set<String>, initialMinutes: Int,
    remaining: Long, ready: Boolean, onDismiss: () -> Unit, onSetup: () -> Unit,
    onToggleException: (String) -> Unit, onMinutesChange: (Int) -> Unit, onStart: (Int) -> Unit, onRemove: () -> Unit) {
    var minutes by rememberSaveable { mutableIntStateOf(initialMinutes) }
    var reset by remember { mutableIntStateOf(0) }
    // Expiry must not turn an already-open settings view into a new-start action.
    val editingActive = rememberSaveable { remaining > 0 }
    val density=LocalDensity.current
    SettingsSheet(onDismissRequest=onDismiss) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Panel)
            .imePadding()) {
        val keyboard=WindowInsets.ime.getBottom(density)>0
        val compact=maxHeight<620.dp
        Column(Modifier.fillMaxSize().padding(horizontal=16.dp).padding(top=4.dp,bottom=8.dp),
            horizontalAlignment=Alignment.CenterHorizontally) {
            if(editingActive && !keyboard) {
                Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(blockAllTime(remaining),fontSize=28.sp,color=Sage,modifier=Modifier.weight(1f))
                    TextButton(onClick=onRemove,modifier=Modifier.heightIn(min=48.dp)) { Text(uiText("Remove Block", "Ta bort blockering"),color=OverAllowance) }
                    IconAction(Mark.CLOSE,uiText("Close block settings", "Stäng blockeringsinställningar"),onClick=onDismiss)
                }
            } else if(!keyboard) {
                val wheelHeight=if(compact) 96.dp else 144.dp
                Row(Modifier.fillMaxWidth().height(if(compact) 96.dp else 156.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                        Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(16.dp)).background(Sage.copy(alpha=.08f)))
                        NumberWheel(minutes,1..180,reset,Modifier.fillMaxWidth(),uiText("Block all minutes wheel", "Minuthjul för Blockera allt"),height=wheelHeight) {minutes=it; onMinutesChange(it)}
                    }
                    Text("min",fontSize=14.sp,color=Quiet,modifier=Modifier.padding(horizontal=8.dp))
                    if(!compact) Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        listOf(15,30,60).forEach { value ->
                            Surface(onClick={minutes=value; reset++; onMinutesChange(value)},shape=RoundedCornerShape(14.dp),
                                color=if(minutes==value) Sage.copy(alpha=.12f) else Panel,border=BorderStroke(1.dp,Line),
                                modifier=Modifier.width(64.dp).heightIn(min=48.dp).semantics {contentDescription=(if (AppLanguage.swedish) "Blockera i $value min" else "$value minute block")}) {
                                Box(contentAlignment=Alignment.Center) {Text("$value",color=if(minutes==value) Sage else Quiet)}
                            }
                        }
                    }
                    IconAction(Mark.CLOSE,uiText("Close block settings", "Stäng blockeringsinställningar"),modifier=Modifier.align(Alignment.Top),onClick=onDismiss)
                }
            }
            Box(Modifier.weight(1f)) {
                AppsScreen(apps,exceptions,loading,DailyOpens(""),emptyMap(),
                    onSelect=onToggleException,onSettings=onToggleException,exceptionMode=true,showChosen=!keyboard)
            }
            Spacer(Modifier.height(10.dp))
            FilledIconButton(onClick={
                if(editingActive) onDismiss()
                else if(!ready) onSetup()
                else onStart(minutes)
            },enabled=!loading,modifier=Modifier.fillMaxWidth().height(56.dp),shape=RoundedCornerShape(22.dp),
                colors=IconButtonDefaults.filledIconButtonColors(containerColor=Sage,contentColor=Ink)) {
                if(!ready && !editingActive) Text(uiText("Set up blocking", "Ställ in blockering"),color=Ink)
                else BreathIcon(if(editingActive) Mark.CHECK else Mark.PLAY,
                    if(editingActive) uiText("Done with block settings", "Klar med blockeringsinställningarna") else uiText("Start block all", "Starta Blockera allt"),color=Ink)
            }
        }
        }
    }
}

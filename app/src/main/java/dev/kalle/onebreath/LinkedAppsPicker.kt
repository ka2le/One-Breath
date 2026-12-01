package dev.kalle.onebreath

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun LinkedAppsPicker(source: InstalledApp, apps: List<InstalledApp>, selected: Set<String>, linked: Set<String>,
    groups: LinkedApps, ruleSummary: String,
    linkOutcome: (String) -> AppDailyUsage?,
    onLink: (String) -> Unit, onUnlink: (String) -> Unit, onBack: () -> Unit) {
    var search by rememberSaveable(source.packageName) { mutableStateOf("") }
    var info by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().fillMaxHeight().imePadding().padding(horizontal=20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
            IconAction(Mark.BACK,"Back to app settings",onClick=onBack)
            Image(source.icon.asImageBitmap(),source.label,Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
            Spacer(Modifier.weight(1f))
            IconAction(Mark.INFO,"About linked apps") {info=!info}
        }
        if(info) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical=20.dp),verticalArrangement=Arrangement.spacedBy(20.dp)) {
                Text("Linked apps share the rule you are editing: mode, both saved pairs of values, Task unlock and a combined count. Linking an unblocked app also adds it to Block. Linking an existing group joins all of its apps.",lineHeight=24.sp)
                Text("Usage limits combines today's approvals. One approval unlocks every linked app for the same window. Repeat opens counts visits to any linked app in one fixed window; switching between linked apps counts too. Approval ignores pauses for the whole group until that window ends.",color=Quiet,lineHeight=24.sp)
                Text("Tap a checked app to unlink it. Its settings and own daily approvals remain. The current repeat window stays with the remaining apps; the detached app starts fresh on its next visit. Unlinking never extends an approved usage window or changes History totals. Removing an app from Block also unlinks it.",color=Quiet,lineHeight=24.sp)
                Text("A + count means the whole group joins. A red shared count means linking would put today's combined approvals above this daily allowance and mark today over limit. Unlinking keeps the adopted rule; it does not restore earlier settings or undo that outcome.",color=Quiet,lineHeight=24.sp)
            }
        } else {
            Text(ruleSummary,color=Sage,fontSize=13.sp,modifier=Modifier.fillMaxWidth().padding(top=8.dp)
                .semantics {contentDescription="Linked apps adopt this rule: $ruleSummary"})
            OutlinedTextField(search,{search=it},modifier=Modifier.fillMaxWidth().padding(top=12.dp),singleLine=true,
                shape=RoundedCornerShape(22.dp),placeholder={Text("Search",color=Quiet)},
                leadingIcon={BreathIcon(Mark.SEARCH,color=Quiet)},
                trailingIcon={if(search.isNotEmpty()) IconAction(Mark.CLOSE,"Clear search") {search=""}},
                colors=OutlinedTextFieldDefaults.colors(unfocusedBorderColor=Line,focusedBorderColor=Sage,
                    unfocusedContainerColor=Panel,focusedContainerColor=Panel))
            val candidates=apps.filter {it.packageName!=source.packageName &&
                (it.label.contains(search,true) || it.packageName.contains(search,true))}
            val sections=listOf("Linked apps" to candidates.filter {it.packageName in linked},
                "Blocked apps" to candidates.filter {it.packageName in selected && it.packageName !in linked},
                "Other apps" to candidates.filter {it.packageName !in selected})
            LazyVerticalGrid(GridCells.Adaptive(72.dp),Modifier.weight(1f).fillMaxWidth().semantics {contentDescription="Apps to link"},
                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp),
                contentPadding=PaddingValues(top=12.dp,bottom=28.dp),overscrollEffect=null) {
                sections.forEach { (label, members) ->
                    if(members.isNotEmpty()) {
                        item(key=label,span={GridItemSpan(maxLineSpan)}) {
                            Text(label,color=Quiet,fontSize=13.sp,modifier=Modifier.padding(top=8.dp,bottom=4.dp))
                        }
                        items(members,key={it.packageName}) {app ->
                            val checked=app.packageName in linked
                            val joining=groups.members(app.packageName)-linked
                            val outcome=if(checked) null else linkOutcome(app.packageName)
                            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                            AppTile(app,null,Modifier.fillMaxWidth().semantics {
                                stateDescription=if(checked) "Unlink; keeps adopted settings" else "${joining.size} ${if(joining.size==1) "app adopts" else "apps adopt"} $ruleSummary" +
                                    (outcome?.let { ", shared ${it.counter}${if(it.exceeded) ", marks today over limit" else ""}" } ?: "")
                            },compact=true,
                                actionDescription=if(checked) "Unlink ${app.label}" else "Link ${app.label}",checked=checked) {
                                if(checked) onUnlink(app.packageName) else onLink(app.packageName)
                            }
                            if(!checked && joining.size>1) Text("+${joining.size}",fontSize=12.sp,color=Quiet)
                            if(outcome?.exceeded==true) Text(outcome.counter,fontSize=12.sp,color=OverAllowance)
                            }
                        }
                    }
                }
                if(candidates.isEmpty()) item(span={GridItemSpan(maxLineSpan)}) {
                    Text("No matches",color=Quiet,modifier=Modifier.padding(24.dp))
                }
            }
        }
    }
}

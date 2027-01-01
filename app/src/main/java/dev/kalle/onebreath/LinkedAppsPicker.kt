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
            IconAction(Mark.BACK,uiText("Back to app settings", "Tillbaka till appinställningar"),onClick=onBack)
            Image(source.icon.asImageBitmap(),source.label,Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
            Spacer(Modifier.weight(1f))
            IconAction(Mark.INFO,uiText("About linked apps", "Om länkade appar")) {info=!info}
        }
        if(info) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical=20.dp),verticalArrangement=Arrangement.spacedBy(20.dp)) {
                Text(uiText("Linked apps share the rule you are editing: mode, both saved pairs of values, Task unlock and a combined count. Linking an unblocked app also adds it to Block. Linking an existing group joins all of its apps.", "Länkade appar delar regeln du redigerar, inklusive läge, båda sparade värdeparen, uppgift för upplåsning och en gemensam räknare. Om du länkar en oblockerad app läggs den också till under Blockera. Länkar du en grupp följer alla dess appar med."),lineHeight=24.sp)
                Text(uiText("Usage limits combines today's approvals. One approval unlocks every linked app for the same window. Repeat opens counts visits to any linked app in one fixed window; switching between linked apps counts too. Approval ignores pauses for the whole group until that window ends.", "Användningsgränser räknar ihop dagens godkännanden. Ett godkännande låser upp alla länkade appar lika länge. Upprepade öppningar räknar alla besök i länkade appar under en fast period. Även byten mellan apparna räknas. Ett godkännande hoppar över pauser för hela gruppen tills perioden är slut."),color=Quiet,lineHeight=24.sp)
                Text(uiText("Tap a checked app to unlink it. Its settings and own daily approvals remain. The current repeat window stays with the remaining apps; the detached app starts fresh on its next visit. Unlinking never extends an approved usage window or changes History totals. Removing an app from Block also unlinks it.", "Tryck på en markerad app för att ta bort länken. Appen behåller sina inställningar och dagens egna godkännanden. Övriga appar behåller den pågående perioden. Den bortkopplade appen börjar om vid nästa besök. Att ta bort länken förlänger aldrig en upplåsning och ändrar inte historiken. Om du tar bort en app från Blockera tas även länken bort."),color=Quiet,lineHeight=24.sp)
                Text(uiText("Tap a + count to see which apps would join. Tap the app itself to link the whole group. A red shared count means linking would put today's combined approvals above this daily allowance and mark today over limit. Unlinking keeps the adopted rule; it does not restore earlier settings or undo that outcome.", "Tryck på ett plustecken med en siffra för att se vilka appar som skulle följa med. Tryck på appen för att länka hela gruppen. En röd räknare betyder att dagens gemensamma godkännanden skulle överskrida dagsgränsen och dagen markeras som över gränsen. Tar du bort länken behålls den nya regeln. Tidigare inställningar och dagens resultat återställs inte."),color=Quiet,lineHeight=24.sp)
            }
        } else {
            Text(ruleSummary,color=Sage,fontSize=13.sp,modifier=Modifier.fillMaxWidth().padding(top=8.dp)
                .semantics {contentDescription=(if (AppLanguage.swedish) "Länkade appar får den här regeln: $ruleSummary" else "Linked apps adopt this rule: $ruleSummary")})
            OutlinedTextField(search,{search=it},modifier=Modifier.fillMaxWidth().padding(top=12.dp),singleLine=true,
                shape=RoundedCornerShape(22.dp),placeholder={Text(uiText("Search", "Sök"),color=Quiet)},
                leadingIcon={BreathIcon(Mark.SEARCH,color=Quiet)},
                trailingIcon={if(search.isNotEmpty()) IconAction(Mark.CLOSE,uiText("Clear search", "Rensa sökning")) {search=""}},
                colors=OutlinedTextFieldDefaults.colors(unfocusedBorderColor=Line,focusedBorderColor=Sage,
                    unfocusedContainerColor=Panel,focusedContainerColor=Panel))
            val candidates=apps.filter {it.packageName!=source.packageName &&
                (it.label.contains(search,true) || it.packageName.contains(search,true))}
            val labels = remember(candidates) { candidates.map { it.label } }
            val sections=listOf(uiText("Linked apps", "Länkade appar") to candidates.filter {it.packageName in linked},
                uiText("Blocked apps", "Blockerade appar") to candidates.filter {it.packageName in selected && it.packageName !in linked},
                uiText("Other apps", "Övriga appar") to candidates.filter {it.packageName !in selected})
            LazyVerticalGrid(GridCells.Adaptive(72.dp),Modifier.weight(1f).fillMaxWidth().semantics {contentDescription=uiText("Apps to link", "Appar att länka")},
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
                            AppTile(app,labels,null,Modifier.fillMaxWidth().semantics {
                                stateDescription=if(checked) uiText("Unlink; keeps adopted settings", "Ta bort länk och behåll de nya inställningarna") else "${joining.size} ${if(joining.size==1) uiText("app adopts", "app får") else uiText("apps adopt", "appar får")} $ruleSummary" +
                                    (outcome?.let { (if (AppLanguage.swedish) ", gemensamt ${it.counter}${if(it.exceeded) ", markerar dagen som över gränsen" else ""}" else ", shared ${it.counter}${if(it.exceeded) ", marks today over limit" else ""}") } ?: "")
                            },compact=true,
                                actionDescription=if(checked) (if (AppLanguage.swedish) "Ta bort länken till ${app.label}" else "Unlink ${app.label}") else (if (AppLanguage.swedish) "Länka ${app.label}" else "Link ${app.label}"),checked=checked) {
                                if(checked) onUnlink(app.packageName) else onLink(app.packageName)
                            }
                            if (!checked && joining.size > 1) {
                                GroupMemberPreview(app, joining, apps)
                            }
                            if(outcome?.exceeded==true) Text(outcome.counter,fontSize=12.sp,color=OverAllowance)
                            }
                        }
                    }
                }
                if(candidates.isEmpty()) item(span={GridItemSpan(maxLineSpan)}) {
                    Text(uiText("No matches", "Inga träffar"),color=Quiet,modifier=Modifier.padding(24.dp))
                }
            }
        }
    }
}

@Composable
private fun GroupMemberPreview(app: InstalledApp, joining: Set<String>, apps: List<InstalledApp>) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { expanded = true },
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
                contentDescription = (if (AppLanguage.swedish) "Visa ${joining.size} appar länkade till ${app.label}" else "Show ${joining.size} apps linked with ${app.label}")
            }
        ) { Text("+${joining.size}", color = Sage, fontSize = 12.sp) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            val labels = apps.associate { it.packageName to it.label }
            val members = joining.sortedWith(compareBy({ labels[it] ?: it }, { it }))
            val labelCounts = members.groupingBy { labels[it] ?: it }.eachCount()
            members.forEach { pkg ->
                val label = labels[pkg] ?: pkg
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(label)
                    if (labelCounts[label] != 1 && label != pkg) Text(pkg, color = Quiet, fontSize = 12.sp)
                }
            }
        }
    }
}

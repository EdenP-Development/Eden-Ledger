package com.edenpractical.ledger

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable internal fun WidgetOptionsDialog(initial:WidgetPrivacy,close:()->Unit,save:(WidgetPrivacy)->Unit){
    var names by remember(initial){mutableStateOf(initial.names)}
    var amounts by remember(initial){mutableStateOf(initial.amounts)}
    AlertDialog(onDismissRequest=close,title={Text("Home-screen widgets")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Touch and hold an empty area of your Android home screen, choose Widgets, then find Eden Ledger.")
            Text("Calendar · Upcoming bills · Next payday · Quick actions",style=MaterialTheme.typography.bodyMedium)
            HorizontalDivider()
            Text("What can be visible on your home screen?",style=MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Checkbox(checked=names,onCheckedChange={names=it})
                Text("Show bill names")
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Checkbox(checked=amounts,onCheckedChange={amounts=it})
                Text("Show amounts and projected balance")
            }
            Text("Both are off by default. Anyone viewing your screen may see selected details. Launchers can retain widget previews. Calendar always shows dates and status only. Quick actions never display your records.",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={TextButton(onClick={save(WidgetPrivacy(names,amounts))}){Text("Save widget settings")}},dismissButton={TextButton(onClick=close){Text("Cancel")}})
}

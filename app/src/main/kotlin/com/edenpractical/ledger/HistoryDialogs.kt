package com.edenpractical.ledger

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.edenpractical.ledger.core.Ledger.HistoricalPayment
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

private fun historicalMoney(cents:Long)=NumberFormat.getCurrencyInstance(Locale.US).format(BigDecimal.valueOf(cents,2))
@Composable internal fun HistoryImportDialog(preview:HistoryImportPreview,close:()->Unit,submit:(List<HistoricalPayment>)->Unit){
    var selected by remember(preview){mutableStateOf(preview.ready.mapNotNull{it.payment?.id}.toSet())}
    AlertDialog(onDismissRequest=close,title={Text("Review historical payments")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("${selected.size} selected · ${preview.rows.size-preview.ready.size} skipped or need review")
            Text("Past payments are added to bill history and reports only. They do not change the opening balance or current forecast.",style=MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=340.dp)){
                items(preview.rows){row->
                    val p=row.payment
                    Row(Modifier.fillMaxWidth().padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
                        if(p!=null)Checkbox(checked=p.id in selected,onCheckedChange={checked->selected=if(checked)selected+p.id else selected-p.id})
                        Column(Modifier.weight(1f)){
                            Text(row.label,style=MaterialTheme.typography.titleSmall)
                            if(p!=null)Text(p.date.toString()+" · "+historicalMoney(p.cents),style=MaterialTheme.typography.bodySmall)
                            else Text(row.reason.orEmpty(),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            row.sourceLabel?.let{Text("Source label: "+it,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                            row.reviewNote?.let{Text(it,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    },confirmButton={TextButton(onClick={submit(preview.ready.mapNotNull{it.payment}.filter{it.id in selected})},enabled=selected.isNotEmpty()){Text("Import ${selected.size} payments")}},dismissButton={TextButton(onClick=close){Text("Cancel")}})
}

@Composable internal fun ManageHistoryDialog(payments:List<HistoricalPayment>,busy:Boolean,close:()->Unit,remove:(HistoricalPayment)->Unit){
    var pending by remember{mutableStateOf<HistoricalPayment?>(null)}
    AlertDialog(onDismissRequest=close,title={Text("Imported payments")},text={
        if(payments.isEmpty())Text("No imported payments for this bill.")
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max=320.dp)){
            items(payments.sortedByDescending{it.date},key={it.id}){p->
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                    Column(Modifier.weight(1f)){Text(p.date.toString());Text(historicalMoney(p.cents),modifier=Modifier.testTag("imported-amount:"+p.id),style=MaterialTheme.typography.bodySmall)}
                    TextButton(onClick={pending=p},enabled=!busy){Text("Remove")}
                }
                HorizontalDivider()
            }
        }
    },confirmButton={TextButton(onClick=close){Text("Close imported payments")}})
    pending?.let{p->AlertDialog(onDismissRequest={pending=null},title={Text("Remove historical payment?")},text={Text("Remove "+historicalMoney(p.cents)+" on "+p.date+" from history only?")},confirmButton={TextButton(onClick={pending=null;remove(p)},enabled=!busy){Text("Remove payment")}},dismissButton={TextButton(onClick={pending=null}){Text("Cancel")}})}
}

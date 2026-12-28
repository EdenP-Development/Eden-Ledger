package com.edenpractical.ledger

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.edenpractical.ledger.core.FinancialReport
import com.edenpractical.ledger.core.Ledger
import java.text.NumberFormat
import java.math.BigDecimal
import java.time.YearMonth
import java.util.Locale

private fun reportMoney(n:Long?)=n?.let{NumberFormat.getCurrencyInstance(Locale.US).format(BigDecimal.valueOf(it,2))} ?: "Not recorded"

@Composable internal fun ReportOptionsDialog(initial:YearMonth,close:()->Unit,prepare:(YearMonth,YearMonth,Boolean)->Unit){
    var first by remember{mutableStateOf(initial.toString())}
    var count by remember{mutableStateOf(1)}
    var details by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=close,title={Text("Financial report")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("For financial advisors or budgeting apps. This is not a backup.")
            OutlinedTextField(first,{first=it;error=""},label={Text("First month (YYYY-MM)")},singleLine=true)
            Text("Months to include",style=MaterialTheme.typography.labelLarge)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                listOf(1,3,6,12).forEach{n->FilterChip(selected=count==n,onClick={count=n},label={Text(n.toString())})}
            }
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                Checkbox(details,{details=it});Text("Include bill names and payment details")
            }
            Text(if(details)"Bill names may contain personal information. Review before sharing." else "Summary only. Bill names, links and app identifiers omitted.",style=MaterialTheme.typography.bodySmall)
            if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton(onClick={
        try{
            val start=YearMonth.parse(first);val end=start.plusMonths((count-1).toLong())
            require(Ledger.validDate(start.atDay(1))&&Ledger.validDate(end.atEndOfMonth()))
            prepare(start,end,details)
        }catch(_:Exception){error="Enter a valid month from 2000 to 2100."}
    }){Text("Preview report")}},dismissButton={TextButton(onClick=close){Text("Cancel")}})
}
@Composable internal fun ReportPreviewDialog(snapshot:FinancialReport.Snapshot,busy:Boolean,close:()->Unit,export:(ReportFormat)->Unit){
    AlertDialog(onDismissRequest={if(!busy)close()},title={Text("Review financial report")},text={
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            item{
                Text(snapshot.first.toString()+" through "+snapshot.last+" · USD")
                Text("Generated "+snapshot.generated,style=MaterialTheme.typography.bodySmall)
                Text("Recorded = manually marked paid or received or imported historical payments, not bank verified. Imported history does not affect current forecasts. No events means unknown actual activity, not zero. Unsettled planned amounts include remaining partial payments. Estimated amounts are a subset of planned amounts.",style=MaterialTheme.typography.bodySmall)
            }
            items(snapshot.months){m->
                HorizontalDivider()
                Text(m.month.toString(),style=MaterialTheme.typography.titleMedium)
                ReportLine("Recorded income",reportMoney(if(m.recordedIncomeCount==0)null else m.recordedIncome)+" ("+m.recordedIncomeCount+")")
                ReportLine("Recorded expenses",reportMoney(if(m.recordedExpenseCount==0)null else m.recordedExpenses)+" ("+m.recordedExpenseCount+")")
                ReportLine("Planned income",reportMoney(m.plannedIncome))
                ReportLine("Estimated income (subset)",reportMoney(m.estimatedIncome))
                ReportLine("Planned expenses",reportMoney(m.plannedExpenses))
                ReportLine("Estimated expenses (subset)",reportMoney(m.estimatedExpenses))
                ReportLine("Projected opening",reportMoney(m.projectedOpening))
                ReportLine("Projected closing",reportMoney(m.projectedClosing))
                ReportLine("Projected lowest",reportMoney(m.projectedLowest))
                ReportLine("First shortfall",m.projectedShortfall?.toString()?:"Not identified")
            }
            item{
                HorizontalDivider()
                Text(if(snapshot.includeDetails)"Bill-level detail included: "+snapshot.details.size+" rows. Review names before sharing." else "Bill-level details omitted.",style=MaterialTheme.typography.bodySmall)
            }
            if(snapshot.includeDetails)items(snapshot.details){d->
                Text(d.date.toString()+" · "+d.name.map{if(it.isISOControl())' ' else it}.joinToString("")+" · "+d.direction.name+" · "+reportMoney(d.cents)+" · "+(if(d.recorded)"RECORDED" else "PLANNED")+(if(d.estimated)" (estimate)" else "")+" · "+d.kind,style=MaterialTheme.typography.bodySmall)
            }
            item{Text("Save to a private location. You choose if and where to share the file.",style=MaterialTheme.typography.bodySmall)}
        }
    },confirmButton={Column{
        TextButton(onClick={export(ReportFormat.JSON)},enabled=!busy){Text("Export JSON")}
        TextButton(onClick={export(ReportFormat.TEXT)},enabled=!busy){Text("Export text")}
    }},dismissButton={TextButton(onClick=close,enabled=!busy){Text("Close")}})
}
@Composable private fun ReportLine(label:String,value:String){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
        Text(label,Modifier.weight(1f));Text(value)
    }
}

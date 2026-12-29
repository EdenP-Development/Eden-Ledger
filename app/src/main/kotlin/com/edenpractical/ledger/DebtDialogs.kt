package com.edenpractical.ledger

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.edenpractical.ledger.core.Ledger
import com.edenpractical.ledger.core.Ledger.*
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

private fun debtMoney(cents:Long)=NumberFormat.getCurrencyInstance(Locale.US).format(BigDecimal.valueOf(cents,2))
private fun amount(cents:Long?)=cents?.let{BigDecimal.valueOf(it,2).toPlainString()}?:""
private fun debtCents(text:String):Long{
    require(text.trim().matches(Regex("\\d{1,8}(\\.\\d{1,2})?")))
    return BigDecimal(text.trim()).movePointRight(2).longValueExact().also{require(it in 0L..Ledger.MAX_CENTS)}
}
internal fun DebtType.label()=when(this){
    DebtType.CREDIT_CARD->"Credit card";DebtType.VEHICLE->"Vehicle loan";DebtType.BNPL->"Buy now, pay later"
    DebtType.PERSONAL->"Personal loan";DebtType.MORTGAGE->"Mortgage";DebtType.STUDENT->"Student loan"
    DebtType.MEDICAL->"Medical debt";DebtType.OTHER->"Other"
}
private fun DebtType.defaultGroup()=when(this){
    DebtType.CREDIT_CARD->"Credit cards";DebtType.VEHICLE->"Vehicle loans";DebtType.BNPL->"Installments"
    DebtType.PERSONAL->"Personal loans";DebtType.MORTGAGE->"Mortgages";DebtType.STUDENT->"Student loans"
    DebtType.MEDICAL->"Medical debt";DebtType.OTHER->"Other debt"
}
internal fun LazyListScope.debtItems(plan:Plan,busy:Boolean,edit:(Debt)->Unit,delete:(Debt)->Unit,compare:()->Unit){
    val totals=Ledger.debtTotals(plan.debts)
    item {
        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer,contentColor=MaterialTheme.colorScheme.onPrimaryContainer)){
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text("Total outstanding debt",style=MaterialTheme.typography.labelLarge)
                Text(debtMoney(totals.balanceCents),style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.SemiBold)
                Text("${totals.activeCount} active account(s) · ${plan.debts.size-totals.activeCount} paid off",style=MaterialTheme.typography.bodySmall)
                if(totals.activeCount>0)Text(if(totals.unknownMinimumCount==totals.activeCount)"Minimums not recorded" else "Known minimums: "+debtMoney(totals.knownMinimumCents)+(if(totals.unknownMinimumCount>0)" · ${totals.unknownMinimumCount} unknown" else ""),style=MaterialTheme.typography.bodyMedium)
            }
        }
        OutlinedButton(onClick=compare,enabled=!busy&&totals.activeCount>0,modifier=Modifier.fillMaxWidth().padding(top=8.dp)){Text("Compare consolidation loan")}
        Text("Balances are snapshots, separate from scheduled bills. Minimums may have different frequencies.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(top=8.dp))
    }
    if(plan.debts.isEmpty())item{
        OutlinedCard(Modifier.fillMaxWidth()){
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text("No debt accounts yet",style=MaterialTheme.typography.titleMedium)
                Text("Add cards, loans or installments. Give accounts a group to compare balances together.",style=MaterialTheme.typography.bodyMedium)
            }
        }
    }
    plan.debts.groupBy{it.group.lowercase(Locale.ROOT)}.toSortedMap().forEach{(key,accounts)->
        val groupTotals=Ledger.debtTotals(accounts)
        item(key="debt-group:"+key){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text(accounts.first().group,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                    Text("${groupTotals.activeCount} active",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(debtMoney(groupTotals.balanceCents),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
            }
        }
        items(accounts.sortedWith(compareBy<Debt>{it.balanceCents==0L}.thenBy{it.name.lowercase(Locale.ROOT)}),key={"debt:"+it.id}){d->
            OutlinedCard(Modifier.fillMaxWidth().clickable(enabled=!busy){edit(d)}){
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Text(d.name,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Medium)
                        Text(debtMoney(d.balanceCents),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                    }
                    Text(d.type.label()+" · "+if(d.balanceCents==0L)"Paid off" else "As of "+d.balanceDate,style=MaterialTheme.typography.bodySmall)
                    if(d.minimumCents!=null&&d.balanceCents>0)Text("Minimum: "+debtMoney(d.minimumCents),style=MaterialTheme.typography.bodySmall)
                    if(d.remainingInstallments!=null&&d.balanceCents>0)Text("${d.remainingInstallments} installments remaining (entered)",style=MaterialTheme.typography.bodySmall)
                    if(d.nextDue!=null&&d.balanceCents>0)Text("Next due (entered): "+d.nextDue,style=MaterialTheme.typography.bodySmall)
                    d.linkedEntryId?.let{id->plan.entries.firstOrNull{it.id==id}?.let{Text("Linked bill: "+it.name,style=MaterialTheme.typography.bodySmall)}}
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                        TextButton(onClick={edit(d)},enabled=!busy){Text("Edit")}
                        TextButton(onClick={delete(d)},enabled=!busy){Text("Delete",color=MaterialTheme.colorScheme.error)}
                    }
                }
            }
        }
    }
}
@Composable internal fun DebtDialog(plan:Plan,old:Debt?,busy:Boolean,close:()->Unit,submit:(Debt)->Unit){
    var name by remember{mutableStateOf(old?.name?:"")}
    var type by remember{mutableStateOf(old?.type?:DebtType.CREDIT_CARD)}
    var group by remember{mutableStateOf(old?.group?:DebtType.CREDIT_CARD.defaultGroup())}
    var balance by remember{mutableStateOf(amount(old?.balanceCents))}
    var date by remember{mutableStateOf((old?.balanceDate?:LocalDate.now()).toString())}
    var minimum by remember{mutableStateOf(amount(old?.minimumCents))}
    var apr by remember{mutableStateOf(old?.aprBps?.let{BigDecimal.valueOf(it.toLong(),2).stripTrailingZeros().toPlainString()}?:"")}
    var remaining by remember{mutableStateOf(old?.remainingInstallments?.toString()?:"")}
    var due by remember{mutableStateOf(old?.nextDue?.toString()?:"")}
    var linked by remember{mutableStateOf(old?.linkedEntryId)}
    var typeMenu by remember{mutableStateOf(false)}
    var groupMenu by remember{mutableStateOf(false)}
    var chooseBill by remember{mutableStateOf(false)}
    var details by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    val groups=plan.debts.map{it.group}.distinctBy{it.lowercase(Locale.ROOT)}.sorted()
    AlertDialog(onDismissRequest=close,title={Text(if(old==null)"Add debt" else "Edit debt")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(name,{name=it},modifier=Modifier.testTag("debt-name"),label={Text("Account name")},singleLine=true)
            OutlinedTextField(balance,{balance=it},modifier=Modifier.testTag("debt-balance"),label={Text("Balance owed ($)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
            OutlinedTextField(date,{date=it},label={Text("Balance as of (YYYY-MM-DD)")},singleLine=true)
            Box{
                OutlinedButton(onClick={typeMenu=true},modifier=Modifier.fillMaxWidth()){Text(type.label())}
                DropdownMenu(expanded=typeMenu,onDismissRequest={typeMenu=false}){
                    DebtType.values().forEach{v->DropdownMenuItem(text={Text(v.label())},onClick={
                        if(group.isBlank()||group==type.defaultGroup())group=v.defaultGroup()
                        type=v;typeMenu=false
                    })}
                }
            }
            OutlinedTextField(group,{group=it},modifier=Modifier.testTag("debt-group"),label={Text("Group")},singleLine=true)
            if(groups.isNotEmpty())Box{
                TextButton(onClick={groupMenu=true}){Text("Choose existing group")}
                DropdownMenu(expanded=groupMenu,onDismissRequest={groupMenu=false}){groups.forEach{g->DropdownMenuItem(text={Text(g)},onClick={group=g;groupMenu=false})}}
            }
            TextButton(onClick={details=!details}){Text(if(details)"Hide optional details" else "Optional details")}
            if(details){
                OutlinedTextField(minimum,{minimum=it},label={Text("Minimum per payment ($)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                OutlinedTextField(apr,{apr=it},label={Text("APR (%)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                OutlinedTextField(remaining,{remaining=it},label={Text("Remaining installments")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
                OutlinedTextField(due,{due=it},label={Text("Next due (YYYY-MM-DD)")},singleLine=true)
                OutlinedButton(onClick={chooseBill=true},modifier=Modifier.fillMaxWidth()){Text(if(linked==null)"Link existing bill" else "Change linked bill")}
                linked?.let{id->Text(plan.entries.firstOrNull{it.id==id}?.name?:"Linked bill");TextButton(onClick={linked=null}){Text("Unlink bill")}}
                Text("Optional details are informational. Linking does not create a payment or reduce this balance automatically.",style=MaterialTheme.typography.bodySmall)
            }
            Text("Enter zero when paid off. Keep updating the balance from your statement.",style=MaterialTheme.typography.bodySmall)
            if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton(enabled=!busy,onClick={
        try{
            val d=LocalDate.parse(date);require(!d.isAfter(LocalDate.now()))
            val rate=if(apr.isBlank())null else BigDecimal(apr.trim()).movePointRight(2).intValueExact()
            submit(Debt(old?.id?:UUID.randomUUID().toString(),name,type,group,debtCents(balance),d,
                if(minimum.isBlank())null else debtCents(minimum),rate,remaining.trim().takeIf{it.isNotEmpty()}?.toInt(),due.trim().takeIf{it.isNotEmpty()}?.let{LocalDate.parse(it)},linked))
        }catch(_:Exception){error="Check the name, group, balance and optional details. Balance date cannot be in the future."}
    }){Text("Save debt")}},dismissButton={TextButton(onClick=close){Text("Cancel")}})
    if(chooseBill){
        val occupied=plan.debts.filter{it.id!=old?.id}.mapNotNull{it.linkedEntryId}.toSet()
        DebtBillPicker(plan.entries.filter{it.direction==Direction.EXPENSE&&it.id !in occupied},{chooseBill=false}){id->linked=id;chooseBill=false}
    }
}
@Composable private fun DebtBillPicker(entries:List<Entry>,close:()->Unit,select:(String)->Unit){
    var query by remember{mutableStateOf("")}
    val rows=entries.filter{it.name.contains(query.trim(),ignoreCase=true)}.sortedBy{it.name.lowercase(Locale.ROOT)}
    AlertDialog(onDismissRequest=close,title={Text("Choose a bill")},text={
        Column{
            OutlinedTextField(query,{query=it},label={Text("Search bills")},singleLine=true)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=280.dp)){
                items(rows,key={it.id}){e->TextButton(onClick={select(e.id)},modifier=Modifier.fillMaxWidth()){Text(e.name+" · "+debtMoney(e.cents))}}
                if(rows.isEmpty())item{Text("No matching unlinked bills.")}
            }
        }
    },confirmButton={TextButton(onClick=close){Text("Cancel")}})
}

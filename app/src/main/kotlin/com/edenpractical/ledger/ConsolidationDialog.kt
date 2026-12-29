package com.edenpractical.ledger

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.edenpractical.ledger.core.Consolidation
import com.edenpractical.ledger.core.Ledger
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

private fun loanMoney(cents:Long)=NumberFormat.getCurrencyInstance(Locale.US).format(BigDecimal.valueOf(cents,2))
private fun loanCents(value:String):Long {
    require(value.trim().matches(Regex("\\d{1,12}(\\.\\d{1,2})?")))
    return BigDecimal(value.trim()).movePointRight(2).longValueExact()
}
@Composable private fun LoanField(value:String,change:(String)->Unit,label:String,tag:String,integer:Boolean=false){
    OutlinedTextField(value,change,modifier=Modifier.fillMaxWidth().testTag(tag),label={Text(label)},singleLine=true,
        keyboardOptions=KeyboardOptions(keyboardType=if(integer)KeyboardType.Number else KeyboardType.Decimal))
}
@Composable private fun LoanLine(label:String,value:String){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        Text(value,style=MaterialTheme.typography.bodyMedium)
    }
}
@Composable internal fun ConsolidationDialog(plan:Ledger.Plan,close:()->Unit){
    val active=plan.debts.filter{it.balanceCents>0}
    var selected by remember{mutableStateOf(setOf<String>())}
    val accounts=active.filter{it.id in selected}
    var stage by remember{mutableIntStateOf(0)}
    var rate by remember{mutableStateOf("")}
    var term by remember{mutableStateOf("")}
    var fee by remember{mutableStateOf("")}
    var financed by remember{mutableStateOf(false)}
    var currentMonthly by remember{mutableStateOf("")}
    var currentTotal by remember{mutableStateOf("")}
    var result by remember{mutableStateOf<Consolidation.Result?>(null)}
    var error by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=close,title={Text(when(stage){0->"Choose debts";1->"Loan terms";else->"Loan comparison"})},
        text={key(stage){
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                when(stage){
                    0->{
                        Text("Choose only the accounts you would include. Eligibility is not assumed.",style=MaterialTheme.typography.bodySmall)
                        Text("${accounts.size} selected · ${loanMoney(accounts.sumOf{it.balanceCents})}",style=MaterialTheme.typography.titleMedium)
                        active.groupBy{it.group.lowercase(Locale.ROOT)}.toSortedMap().values.forEach{group->
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                Text(group.first().group,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                                TextButton(onClick={
                                    val ids=group.map{it.id}.toSet()
                                    selected=if(selected.containsAll(ids))selected-ids else selected+ids
                                }){Text(if(group.all{it.id in selected})"Clear" else "Select all")}
                            }
                            group.forEach{debt->
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                    Checkbox(checked=debt.id in selected,onCheckedChange={checked->selected=if(checked)selected+debt.id else selected-debt.id},modifier=Modifier.testTag("consolidation-account:"+debt.id))
                                    Column(Modifier.weight(1f)){
                                        Text(debt.name,style=MaterialTheme.typography.bodyMedium)
                                        Text(debt.type.label()+" · "+loanMoney(debt.balanceCents)+" · as of "+debt.balanceDate,style=MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    1->{
                        Text("Selected balance: "+loanMoney(accounts.sumOf{it.balanceCents}),style=MaterialTheme.typography.titleMedium)
                        LoanField(rate,{rate=it},"Annual interest rate (%)","consolidation-rate")
                        LoanField(term,{term=it},"Term in months","consolidation-term",true)
                        LoanField(fee,{fee=it},"One-time fee ($, optional)","consolidation-fee")
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Checkbox(checked=financed,onCheckedChange={financed=it})
                            Text("Add fee to loan instead of paying upfront")
                        }
                        Text("Optional comparison",style=MaterialTheme.typography.titleSmall)
                        LoanField(currentMonthly,{currentMonthly=it},"Current monthly payments ($)","consolidation-current-monthly")
                        LoanField(currentTotal,{currentTotal=it},"Current total remaining payments ($)","consolidation-current-total")
                        Text("Use the fixed annual interest rate; APR may already include fees. Enter current payments only if known, for these selected debts.",style=MaterialTheme.typography.bodySmall)
                        if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
                    }
                    else->result?.let{r->
                        Text(loanMoney(r.monthly),style=MaterialTheme.typography.headlineMedium)
                        Text("Estimated regular monthly payment",style=MaterialTheme.typography.bodySmall)
                        HorizontalDivider()
                        LoanLine("Selected balances",loanMoney(r.balance))
                        LoanLine("Amount financed",loanMoney(r.financed))
                        LoanLine("One-time fee",loanMoney(r.fee))
                        LoanLine("Payment count",r.paymentCount.toString())
                        LoanLine("Final payment",loanMoney(r.lastPayment))
                        LoanLine("Total interest",loanMoney(r.interest))
                        LoanLine("Total paid incl. fee",loanMoney(r.totalOutlay))
                        r.monthlyDifference?.let{LoanLine("Monthly difference",loanMoney(kotlin.math.abs(it))+(if(it>=0)" less" else " more"))}
                        r.totalDifference?.let{LoanLine("Total difference",loanMoney(kotlin.math.abs(it))+(if(it>=0)" less" else " more"))}
                        Text("Estimate uses fixed monthly interest and cent rounding. Actual lender terms may differ. Nothing was changed in your ledger.",style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }},
        confirmButton={TextButton(enabled=stage!=0||accounts.isNotEmpty(),onClick={
            when(stage){
                0->stage=1
                1->try{
                    val bps=loanCents(rate).toIntExact()
                    val months=term.trim().toInt()
                    result=Consolidation.compare(accounts,bps,months,if(fee.isBlank())0L else loanCents(fee),financed,
                        currentMonthly.takeIf{it.isNotBlank()}?.let(::loanCents),currentTotal.takeIf{it.isNotBlank()}?.let(::loanCents))
                    error="";stage=2
                }catch(_:Exception){error="Enter a valid interest rate, 1–360 months and nonnegative amounts."}
                else->close()
            }
        }){Text(when(stage){0->"Loan terms";1->"Compare loan";else->"Done"})}},
        dismissButton={TextButton(onClick={if(stage==0)close() else stage--}){Text(if(stage==0)"Cancel" else "Back")}})
}
private fun Long.toIntExact():Int=Math.toIntExact(this)

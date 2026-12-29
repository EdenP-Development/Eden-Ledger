package com.edenpractical.ledger

import com.edenpractical.ledger.core.FinancialReport
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

internal const val MAX_REPORT_BYTES = 2 * 1024 * 1024
internal enum class ReportFormat(val mime:String,val extension:String) {
    TEXT("text/plain","txt"), JSON("application/json","json")
}
internal data class ReportDocument(val filename:String,val content:String,val format:ReportFormat)

internal object ReportCodec {
    private const val DISCLAIMER="Recorded amounts are manually marked paid/received or imported historical payments, not bank-verified. Imported history before the opening date does not change projected balances. No recorded events means unknown, not zero actual activity. Planned amounts include unpaid forecasts and remaining partial payments; projected balances combine recorded and planned events. Estimated amounts are a subset of planned amounts. Not a full transaction record, debt payoff quote, or restore file."
    private fun amount(n:Long?)=n?.let{ "$"+BigDecimal.valueOf(it,2).toPlainString() } ?: "Not recorded"
    private fun actual(n:Long,count:Int):Long?=if(count==0)null else n
    private fun safe(s:String)=s.map{if(it.isISOControl())' ' else it}.joinToString("")
    fun document(snapshot:FinancialReport.Snapshot,format:ReportFormat):ReportDocument{
        val content=if(format==ReportFormat.JSON)json(snapshot) else plain(snapshot)
        require(content.toByteArray(Charsets.UTF_8).size<=MAX_REPORT_BYTES){"Report is too large. Choose fewer months or omit bill details."}
        return ReportDocument("Eden-Ledger-Report-"+snapshot.first+"-to-"+snapshot.last+"."+format.extension,content,format)
    }
    private fun json(s:FinancialReport.Snapshot):String=JSONObject().apply{
        put("format","eden-ledger-financial-report");put("version",2);put("currency","USD")
        put("generatedDate",s.generated.toString());put("from",s.first.atDay(1).toString());put("through",s.last.atEndOfMonth().toString())
        put("billDetailsIncluded",s.includeDetails);put("debtSummaryIncluded",s.debt!=null);put("limitations",DISCLAIMER)
        put("months",JSONArray().apply{s.months.forEach{m->put(JSONObject().apply{
            put("month",m.month.toString())
            put("recordedIncomeCents",actual(m.recordedIncome,m.recordedIncomeCount)?:JSONObject.NULL)
            put("recordedExpenseCents",actual(m.recordedExpenses,m.recordedExpenseCount)?:JSONObject.NULL)
            put("recordedIncomeCount",m.recordedIncomeCount);put("recordedExpenseCount",m.recordedExpenseCount)
            put("plannedIncomeCents",m.plannedIncome);put("plannedExpenseCents",m.plannedExpenses)
            put("plannedIncomeCount",m.plannedIncomeCount);put("plannedExpenseCount",m.plannedExpenseCount)
            put("estimatedIncomeCents",m.estimatedIncome);put("estimatedExpenseCents",m.estimatedExpenses)
            put("projectedOpeningCents",m.projectedOpening?:JSONObject.NULL)
            put("projectedClosingCents",m.projectedClosing?:JSONObject.NULL)
            put("projectedLowestCents",m.projectedLowest?:JSONObject.NULL)
            put("projectedShortfallDate",m.projectedShortfall?.toString()?:JSONObject.NULL)
        })}})
        s.debt?.let{d->put("debtSnapshot",JSONObject().apply{
            put("scope","Entered debt balances as of their individual dates; separate from report period and cash flow")
            put("accountCount",d.accountCount);put("activeCount",d.totals.activeCount)
            put("outstandingBalanceCents",if(d.accountCount==0)JSONObject.NULL else d.totals.balanceCents)
            put("knownMinimumCents",if(d.totals.activeCount-d.totals.unknownMinimumCount==0)JSONObject.NULL else d.totals.knownMinimumCents)
            put("unknownMinimumCount",d.totals.unknownMinimumCount)
            put("oldestBalanceDate",d.oldestBalanceDate?.toString()?:JSONObject.NULL);put("newestBalanceDate",d.newestBalanceDate?.toString()?:JSONObject.NULL)
            put("minimaNote","Amounts may have different frequencies; not a monthly total.")
            put("accountDetailsIncluded",d.includeDetails)
            put("types",JSONArray().apply{d.types.forEach{g->put(debtGroup(g))}})
            if(d.includeDetails){
                put("groups",JSONArray().apply{d.groups.forEach{g->put(debtGroup(g))}})
                put("accounts",JSONArray().apply{d.details.forEach{a->put(JSONObject().apply{
                    put("name",safe(a.name));put("group",safe(a.group));put("type",a.type.name)
                    put("balanceCents",a.balanceCents);put("balanceDate",a.balanceDate.toString())
                    put("minimumCents",a.minimumCents?:JSONObject.NULL);put("aprBps",a.aprBps?:JSONObject.NULL)
                    put("remainingInstallments",a.remainingInstallments?:JSONObject.NULL);put("nextDue",a.nextDue?.toString()?:JSONObject.NULL)
                })}})
            }
        })}
        if(s.includeDetails)put("billDetails",JSONArray().apply{s.details.forEach{d->put(JSONObject().apply{
            put("name",safe(d.name));put("date",d.date.toString());put("direction",d.direction.name);put("amountCents",d.cents)
            put("status",if(d.recorded)"RECORDED" else "PLANNED");put("estimated",d.estimated);put("kind",d.kind)
        })}})
    }.toString(2)
    private fun debtGroup(g:FinancialReport.DebtGroup)=JSONObject().apply{
        put("label",safe(g.label));put("outstandingBalanceCents",g.totals.balanceCents);put("activeCount",g.totals.activeCount)
        put("knownMinimumCents",if(g.totals.activeCount-g.totals.unknownMinimumCount==0)JSONObject.NULL else g.totals.knownMinimumCents)
        put("unknownMinimumCount",g.totals.unknownMinimumCount)
    }
    private fun plain(s:FinancialReport.Snapshot)=buildString{
        appendLine("Eden Ledger — Financial report (USD)")
        appendLine("Generated: "+s.generated);appendLine("Period: "+s.first.atDay(1)+" to "+s.last.atEndOfMonth())
        appendLine(DISCLAIMER);appendLine()
        s.debt?.let{d->
            appendLine("Debt snapshot (entered balances; separate from report period and cash flow)")
            appendLine("Accounts recorded: "+d.accountCount+"; active: "+d.totals.activeCount)
            appendLine("Outstanding balance: "+amount(if(d.accountCount==0)null else d.totals.balanceCents))
            appendLine("Balance dates: "+(d.oldestBalanceDate?.toString()?:"Not recorded")+" through "+(d.newestBalanceDate?.toString()?:"Not recorded"))
            appendLine("Known minimums: "+amount(if(d.totals.activeCount-d.totals.unknownMinimumCount==0)null else d.totals.knownMinimumCents)+"; unknown: "+d.totals.unknownMinimumCount+". Minimums may have different frequencies; not monthly total.")
            d.types.forEach{g->appendLine("Type: "+safe(g.label)+" | "+amount(g.totals.balanceCents))}
            if(d.includeDetails){
                d.groups.forEach{g->appendLine("Group: "+safe(g.label)+" | "+amount(g.totals.balanceCents))}
                d.details.forEach{a->appendLine(safe(a.name)+" | "+safe(a.group)+" | "+a.type.name+" | "+amount(a.balanceCents)+" as of "+a.balanceDate+" | minimum "+amount(a.minimumCents)+" | APR "+(a.aprBps?.let{BigDecimal.valueOf(it.toLong(),2).toPlainString()+"%"}?:"Not recorded")+" | installments "+(a.remainingInstallments?.toString()?:"Not recorded")+" | next due "+(a.nextDue?.toString()?:"Not recorded"))}
            }else appendLine("Debt account and custom group names omitted.")
            appendLine()
        }?:appendLine("Debt snapshot omitted.").also{appendLine()}
        s.months.forEach{m->
            appendLine(m.month.toString())
            appendLine("Recorded income: "+amount(actual(m.recordedIncome,m.recordedIncomeCount))+" ("+m.recordedIncomeCount+" events)")
            appendLine("Recorded expenses: "+amount(actual(m.recordedExpenses,m.recordedExpenseCount))+" ("+m.recordedExpenseCount+" events)")
            appendLine("Unsettled planned income: "+amount(m.plannedIncome)+"; estimated subset: "+amount(m.estimatedIncome))
            appendLine("Unsettled planned expenses: "+amount(m.plannedExpenses)+"; estimated subset: "+amount(m.estimatedExpenses))
            appendLine("Projected opening: "+amount(m.projectedOpening)+"; projected closing: "+amount(m.projectedClosing))
            appendLine("Projected lowest: "+amount(m.projectedLowest)+"; first shortfall: "+(m.projectedShortfall?.toString()?:"Not identified"))
            appendLine()
        }
        if(s.includeDetails){
            appendLine("Bill-level details (names included)")
            s.details.forEach{d->appendLine(d.date.toString()+" | "+safe(d.name)+" | "+d.direction.name+" | "+amount(d.cents)+" | "+(if(d.recorded)"RECORDED" else "PLANNED")+(if(d.estimated)" (estimate)" else "")+" | "+d.kind)}
        } else appendLine("Bill-level names and details omitted.")
    }
}

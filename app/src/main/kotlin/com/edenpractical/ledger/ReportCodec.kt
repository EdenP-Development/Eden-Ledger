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
        put("format","eden-ledger-financial-report");put("version",1);put("currency","USD")
        put("generatedDate",s.generated.toString());put("from",s.first.atDay(1).toString());put("through",s.last.atEndOfMonth().toString())
        put("billDetailsIncluded",s.includeDetails);put("limitations",DISCLAIMER)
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
        if(s.includeDetails)put("billDetails",JSONArray().apply{s.details.forEach{d->put(JSONObject().apply{
            put("name",safe(d.name));put("date",d.date.toString());put("direction",d.direction.name);put("amountCents",d.cents)
            put("status",if(d.recorded)"RECORDED" else "PLANNED");put("estimated",d.estimated);put("kind",d.kind)
        })}})
    }.toString(2)
    private fun plain(s:FinancialReport.Snapshot)=buildString{
        appendLine("Eden Ledger — Financial report (USD)")
        appendLine("Generated: "+s.generated);appendLine("Period: "+s.first.atDay(1)+" to "+s.last.atEndOfMonth())
        appendLine(DISCLAIMER);appendLine()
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

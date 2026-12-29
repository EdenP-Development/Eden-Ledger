package com.edenpractical.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.edenpractical.ledger.core.FinancialReport
import com.edenpractical.ledger.core.Ledger.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.YearMonth

@RunWith(AndroidJUnit4::class)
class ReportTest{
    @Test fun debtDisclosureIsExplicit(){
        val day=LocalDate.parse("2027-01-07")
        val bill=Entry("private-link","Fictional payment",day,2500L,Direction.EXPENSE,Repeat.MONTHLY,false,"https://example.com/pay")
        val debt=Debt("private-debt-id","Private fictional debt",DebtType.CREDIT_CARD,"Private group name",100000L,day,2500L,1999,null,day,bill.id)
        val plan=Plan(day,10000L,listOf(bill),emptyList(),emptyList(),listOf(debt))
        val month=YearMonth.from(day)
        val omitted=JSONObject(ReportCodec.document(FinancialReport.build(plan,month,month,day,false),ReportFormat.JSON).content)
        assertFalse(omitted.getBoolean("debtSummaryIncluded"));assertFalse(omitted.has("debtSnapshot"))
        val summary=FinancialReport.build(plan,month,month,day,false,true,false)
        val summaryJson=ReportCodec.document(summary,ReportFormat.JSON).content
        val summaryText=ReportCodec.document(summary,ReportFormat.TEXT).content
        for(value in listOf("Private fictional debt","Private group name","private-debt-id","private-link","https://example.com/pay")){
            assertFalse(summaryJson.contains(value));assertFalse(summaryText.contains(value))
        }
        val root=JSONObject(summaryJson);assertEquals(2,root.getInt("version"))
        val snapshot=root.getJSONObject("debtSnapshot");assertEquals(100000L,snapshot.getLong("outstandingBalanceCents"))
        assertFalse(snapshot.has("accounts"));assertFalse(snapshot.has("groups"))
        val details=FinancialReport.build(plan,month,month,day,false,true,true)
        val json=ReportCodec.document(details,ReportFormat.JSON).content
        val text=ReportCodec.document(details,ReportFormat.TEXT).content
        assertTrue(json.contains("Private fictional debt"));assertTrue(text.contains("Private group name"))
        for(value in listOf("private-debt-id","private-link","https://example.com/pay")){assertFalse(json.contains(value));assertFalse(text.contains(value))}
        assertEquals(1999,JSONObject(json).getJSONObject("debtSnapshot").getJSONArray("accounts").getJSONObject(0).getInt("aprBps"))
        assertEquals(2500L,JSONObject(json).getJSONArray("months").getJSONObject(0).getLong("plannedExpenseCents"))
    }
    @Test fun summaryPrivacyAndRecordedVsPlanned(){
        val first=LocalDate.parse("2027-01-01")
        val entry=Entry("private-fixture-id","Private fictional bill",first,10000,Direction.EXPENSE,Repeat.MONTHLY,false,"https://example.com/pay","com.example.billing")
        val partial=Adjustment(entry.id,first,first,10000,false,false,listOf(Payment("private-payment-id",first.minusDays(1),2500)))
        val plan=Plan(first.minusMonths(1),null,listOf(entry),listOf(partial))
        val snapshot=FinancialReport.build(plan,YearMonth.of(2026,12),YearMonth.of(2027,1),first,false)
        val json=ReportCodec.document(snapshot,ReportFormat.JSON).content
        val text=ReportCodec.document(snapshot,ReportFormat.TEXT).content
        for(value in listOf("Private fictional bill","private-fixture-id","private-payment-id","https://example.com/pay","com.example.billing")){
            assertFalse(json.contains(value));assertFalse(text.contains(value))
        }
        val root=JSONObject(json)
        assertEquals("eden-ledger-financial-report",root.getString("format"))
        assertFalse(root.has("billDetails"))
        val dec=root.getJSONArray("months").getJSONObject(0)
        assertEquals(2500L,dec.getLong("recordedExpenseCents"))
        assertEquals(0L,dec.getLong("plannedExpenseCents"))
        val jan=root.getJSONArray("months").getJSONObject(1)
        assertTrue(jan.isNull("recordedExpenseCents"));assertEquals(7500L,jan.getLong("plannedExpenseCents"))
        assertTrue(jan.isNull("projectedClosingCents"))
        assertTrue(text.contains("Recorded expenses: $25.00"));assertTrue(text.contains("Unsettled planned expenses: $75.00"))
        val details=FinancialReport.build(plan,YearMonth.of(2026,12),YearMonth.of(2027,1),first,true)
        val detailText=ReportCodec.document(details,ReportFormat.JSON).content
        assertTrue(detailText.contains("Private fictional bill"))
        for(value in listOf("private-fixture-id","private-payment-id","https://example.com/pay","com.example.billing"))assertFalse(detailText.contains(value))
        assertEquals(2,JSONObject(detailText).getJSONArray("billDetails").length())
    }
}

package com.edenpractical.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.edenpractical.ledger.core.Ledger.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class HistoryImportTest{
    private val day=LocalDate.parse("2027-01-01")
    private val entry=Entry("utility","Synthetic utility",day,10000L,Direction.EXPENSE,Repeat.MONTHLY,true)
    private val plan=Plan(day,100000L,listOf(entry))
    private fun doc(rows:String)="{\"format\":\"eden-ledger-history-import\",\"version\":1,\"currency\":\"USD\",\"payments\":["+rows+"]}"
    private fun row(id:String,entryId:String="utility",date:String="2026-12-10",amount:String="1000")="{\"id\":\"$id\",\"entryId\":\"$entryId\",\"date\":\"$date\",\"amountCents\":$amount}"
    @Test fun importsBeforeAnchorAndRejectsDuplicates(){
        val result=previewHistoryImport(doc(row("one")+","+row("two")+","+row("three",date="2027-01-01")+","+row("orphan",entryId="missing")+","+row("invalid",amount="-10")),plan)
        assertEquals(1,result.ready.size);assertEquals(5,result.rows.size)
        val next=Plan(day,100000L,listOf(entry),emptyList(),result.ready.mapNotNull{it.payment})
        assertEquals(0,previewHistoryImport(doc(row("one")),next).ready.size)
        assertEquals(0,previewHistoryImport(doc(row("again")),next).ready.size)
        assertEquals(0,previewHistoryImport(doc(row("duplicate")+","+row("duplicate",date="2026-12-11")),plan).ready.size)
    }
}

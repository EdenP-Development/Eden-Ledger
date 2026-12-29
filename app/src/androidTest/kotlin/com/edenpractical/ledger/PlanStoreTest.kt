package com.edenpractical.ledger
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.edenpractical.ledger.core.*
import com.edenpractical.ledger.core.Ledger.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PlanStoreTest {
    @Test fun adjustmentRoundTripAndLegacyRead(){
        val dir=File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,UUID.randomUUID().toString())
        assertTrue(dir.mkdirs())
        try{
            val day=LocalDate.parse("2027-01-31")
            val entry=Entry("utility","Sample bill",day,10000L,Direction.EXPENSE,Repeat.MONTHLY,true)
            val old=Plan(day,12345L,listOf(entry))
            val legacy=org.json.JSONObject(PlanCodec.encode(old)).apply{val legacyEntries=getJSONArray("entries");for(j in 0 until legacyEntries.length())legacyEntries.getJSONObject(j).remove("occurrenceLimit");remove("debts");remove("history");getJSONArray("entries").getJSONObject(0).remove("officialPaydayOffset");remove("adjustments");getJSONArray("entries").getJSONObject(0).apply{remove("paymentUrl");remove("paymentAppPackage")}}.toString()
            File(dir,"ledger.record").writeText("eden-local\n1\n"+legacy)
            assertEquals(ReadStatus.OK,planStore(dir).read().status)
            assertTrue(planStore(dir).read().value.adjustments.isEmpty())
            val updated=Plan(day,12345L,listOf(entry),listOf(Adjustment(entry.id,day,day.plusDays(1),11000L,false,true)))
            assertEquals(WriteStatus.OK,planStore(dir).write(updated))
            val result=planStore(dir).read()
            assertEquals(ReadStatus.OK,result.status)
            assertEquals(11000L,result.value.adjustments.single().cents)
            assertTrue(result.value.adjustments.single().settled)
            assertEquals(day.plusDays(1),result.value.adjustments.single().date)
            assertEquals(10000L,result.value.entries.single().cents)
        }finally{dir.deleteRecursively()}
    }
    @Test fun legacyPaidRecordMigratesOnWrite(){
        val dir=File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,UUID.randomUUID().toString())
        assertTrue(dir.mkdirs())
        try{
            val day=LocalDate.parse("2027-01-31")
            val entry=Entry("utility","Sample bill",day,10000L,Direction.EXPENSE,Repeat.MONTHLY,true)
            val old=Plan(day,12345L,listOf(entry),listOf(Adjustment(entry.id,day,day,11000L,false,true)))
            val legacy=org.json.JSONObject(PlanCodec.encode(old)).apply{val legacyEntries=getJSONArray("entries");for(j in 0 until legacyEntries.length())legacyEntries.getJSONObject(j).remove("occurrenceLimit");remove("debts");remove("history");getJSONArray("entries").getJSONObject(0).remove("officialPaydayOffset");getJSONArray("adjustments").getJSONObject(0).remove("payments");getJSONArray("entries").getJSONObject(0).apply{remove("paymentUrl");remove("paymentAppPackage")}}.toString()
            val file=File(dir,"ledger.record")
            file.writeText("eden-local\n1\n"+legacy)
            val read=planStore(dir).read()
            assertEquals(ReadStatus.OK,read.status)
            assertEquals(11000L,read.value.adjustments.single().paidCents)
            assertTrue(file.readText().startsWith("eden-local\n1\n"))
            val split=Adjustment(entry.id,day,day,11000L,false,false,listOf(Payment("part",day,2500L)))
            val updated=Plan(day,12345L,listOf(entry),listOf(split))
            assertEquals(WriteStatus.OK,planStore(dir).write(updated))
            assertTrue(file.readText().startsWith("eden-local\n7\n"))
            val next=planStore(dir).read().value.adjustments.single()
            assertEquals(2500L,next.paidCents)
            assertEquals(8500L,next.remainingCents)
            assertEquals("part",next.payments.single().id)
        }finally{dir.deleteRecursively()}
    }
    @Test fun versionTwoPartialPaymentAndLinkMigration(){
        val dir=File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,UUID.randomUUID().toString())
        assertTrue(dir.mkdirs())
        try{
            val day=LocalDate.parse("2027-01-31")
            val entry=Entry("utility","Sample bill",day,10000L,Direction.EXPENSE,Repeat.MONTHLY,true)
            val split=Adjustment(entry.id,day,day,10000L,false,false,listOf(Payment("part",day,2500L)))
            val plan=Plan(day,12345L,listOf(entry),listOf(split))
            val legacy=org.json.JSONObject(PlanCodec.encode(plan)).apply{val legacyEntries=getJSONArray("entries");for(j in 0 until legacyEntries.length())legacyEntries.getJSONObject(j).remove("occurrenceLimit");remove("debts");remove("history");getJSONArray("entries").getJSONObject(0).remove("officialPaydayOffset");getJSONArray("entries").getJSONObject(0).apply{remove("paymentUrl");remove("paymentAppPackage")}}.toString()
            val file=File(dir,"ledger.record")
            file.writeText("eden-local\n2\n"+legacy)
            val before=file.readBytes()
            val restored=planStore(dir).read()
            assertEquals(ReadStatus.OK,restored.status)
            assertNull(restored.value.entries.single().paymentUrl)
            assertEquals(2500L,restored.value.adjustments.single().paidCents)
            assertArrayEquals(before,file.readBytes())
            val linked=Entry(entry.id,entry.name,day,entry.cents,entry.direction,entry.repeat,entry.estimated,"https://payments.example.com/pay","com.example.billing")
            assertEquals(WriteStatus.OK,planStore(dir).write(Plan(day,12345L,listOf(linked),listOf(split))))
            assertTrue(file.readText().startsWith("eden-local\n7\n"))
            val migrated=planStore(dir).read()
            assertEquals(ReadStatus.OK,migrated.status)
            assertEquals(linked.paymentUrl,migrated.value.entries.single().paymentUrl)
            assertEquals(linked.paymentAppPackage,migrated.value.entries.single().paymentAppPackage)
            assertEquals(7500L,migrated.value.adjustments.single().remainingCents)
        }finally{dir.deleteRecursively()}
    }
    @Test fun versionThreeLegacyAndHistoricalRecord(){
        val dir=File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,UUID.randomUUID().toString())
        assertTrue(dir.mkdirs())
        try{
            val day=LocalDate.parse("2027-01-31")
            val entry=Entry("fixture","Synthetic bill",day,10000L,Direction.EXPENSE,Repeat.MONTHLY,true,"https://example.com/pay","com.example.billing")
            val plan=Plan(day,100000L,listOf(entry))
            val legacy=org.json.JSONObject(PlanCodec.encode(plan)).apply{val legacyEntries=getJSONArray("entries");for(j in 0 until legacyEntries.length())legacyEntries.getJSONObject(j).remove("occurrenceLimit");remove("debts");remove("history");getJSONArray("entries").getJSONObject(0).remove("officialPaydayOffset")}.toString()
            val file=File(dir,"ledger.record");file.writeText("eden-local\n3\n"+legacy)
            val before=file.readBytes()
            val result=planStore(dir).read()
            assertEquals(ReadStatus.OK,result.status);assertTrue(result.value.history.isEmpty())
            assertEquals(entry.paymentAppPackage,result.value.entries.single().paymentAppPackage)
            assertArrayEquals(before,file.readBytes())
            val updated=Plan(day,100000L,listOf(entry),emptyList(),listOf(HistoricalPayment("fixture-payment",entry.id,day.minusDays(2),2500L)))
            assertEquals(WriteStatus.OK,planStore(dir).write(updated))
            assertTrue(file.readText().startsWith("eden-local\n7\n"))
            assertEquals(2500L,planStore(dir).read().value.history.single().cents)
            assertEquals(entry.paymentAppPackage,planStore(dir).read().value.entries.single().paymentAppPackage)
        }finally{dir.deleteRecursively()}
    }
    @Test fun versionFourMigratesWithHistoryAndEarlyPayday(){
        val dir=File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,UUID.randomUUID().toString())
        assertTrue(dir.mkdirs())
        try{
            val day=LocalDate.parse("2027-01-07")
            val bill=Entry("bill","Synthetic bill",day,10000L,Direction.EXPENSE,Repeat.MONTHLY,true)
            val pay=Entry("pay","Synthetic pay",day,50000L,Direction.INCOME,Repeat.WEEKLY,true,null,null,1)
            val past=HistoricalPayment("past",bill.id,day.minusDays(1),2000L)
            val plan=Plan(day,10000L,listOf(bill,pay),emptyList(),listOf(past))
            val legacy=org.json.JSONObject(PlanCodec.encode(plan)).apply{val legacyEntries=getJSONArray("entries");for(j in 0 until legacyEntries.length())legacyEntries.getJSONObject(j).remove("occurrenceLimit");remove("debts");val a=getJSONArray("entries");for(i in 0 until a.length())a.getJSONObject(i).remove("officialPaydayOffset")}.toString()
            val file=File(dir,"ledger.record");file.writeText("eden-local\n4\n"+legacy)
            val before=file.readBytes()
            assertEquals(0,planStore(dir).read().value.entries[1].officialPaydayOffset)
            assertArrayEquals(before,file.readBytes())
            assertEquals(WriteStatus.OK,planStore(dir).write(plan))
            assertEquals(1,planStore(dir).read().value.entries[1].officialPaydayOffset)
            assertEquals(2000L,planStore(dir).read().value.history.single().cents)
            assertTrue(file.readText().startsWith("eden-local\n7\n"))
        }finally{dir.deleteRecursively()}
    }
    @Test fun versionFiveMigratesAndPreservesDebtLinks(){
        val dir=File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,UUID.randomUUID().toString())
        assertTrue(dir.mkdirs())
        try{
            val day=LocalDate.parse("2027-01-07")
            val bill=Entry("bill","Synthetic bill",day,15000L,Direction.EXPENSE,Repeat.MONTHLY,true)
            val owed=Debt("account","Synthetic card",DebtType.CREDIT_CARD,"Cards",500000L,day,15000L,2499,null,day,bill.id)
            val plan=Plan(day,100000L,listOf(bill),emptyList(),emptyList(),listOf(owed))
            val legacy=org.json.JSONObject(PlanCodec.encode(plan)).apply{val legacyEntries=getJSONArray("entries");for(j in 0 until legacyEntries.length())legacyEntries.getJSONObject(j).remove("occurrenceLimit");remove("debts")}.toString()
            val file=File(dir,"ledger.record");file.writeText("eden-local\n5\n"+legacy)
            val before=file.readBytes()
            assertEquals(ReadStatus.OK,planStore(dir).read().status)
            assertTrue(planStore(dir).read().value.debts.isEmpty());assertArrayEquals(before,file.readBytes())
            assertEquals(WriteStatus.OK,planStore(dir).write(plan))
            val saved=planStore(dir).read().value.debts.single()
            assertEquals(500000L,saved.balanceCents);assertEquals("Cards",saved.group);assertEquals(bill.id,saved.linkedEntryId)
            assertEquals(2499,saved.aprBps);assertTrue(file.readText().startsWith("eden-local\n7\n"))
        }finally{dir.deleteRecursively()}
    }
    @Test fun versionSixRetainsDebtAndAddsFiniteSchedule(){
        val dir=File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,UUID.randomUUID().toString())
        assertTrue(dir.mkdirs())
        try{
            val day=LocalDate.parse("2027-01-07")
            val bill=Entry("bill","Synthetic installment",day,15000L,Direction.EXPENSE,Repeat.MONTHLY,true,null,null,0,3)
            val debt=Debt("debt","Synthetic account",DebtType.BNPL,"Installments",45000L,day,15000L,0,3,day,bill.id)
            val plan=Plan(day,100000L,listOf(bill),emptyList(),emptyList(),listOf(debt))
            val legacy=org.json.JSONObject(PlanCodec.encode(plan)).apply{getJSONArray("entries").getJSONObject(0).remove("occurrenceLimit")}.toString()
            val file=File(dir,"ledger.record");file.writeText("eden-local\n6\n"+legacy)
            val old=planStore(dir).read()
            assertEquals(ReadStatus.OK,old.status);assertNull(old.value.entries.single().occurrenceLimit)
            assertEquals(45000L,old.value.debts.single().balanceCents)
            assertEquals(WriteStatus.OK,planStore(dir).write(plan))
            val updated=planStore(dir).read()
            assertEquals(3,updated.value.entries.single().occurrenceLimit)
            assertEquals(bill.id,updated.value.debts.single().linkedEntryId)
            assertTrue(file.readText().startsWith("eden-local\n7\n"))
        }finally{dir.deleteRecursively()}
    }
    @Test fun persistsAndBlocksInvalidRecord(){
        val dir=File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,UUID.randomUUID().toString())
        assertTrue(dir.mkdirs())
        try {
            val first=planStore(dir)
            assertEquals(ReadStatus.EMPTY,first.read().status)
            val day=LocalDate.parse("2027-01-01")
            val value=Plan(day,12345L,listOf(Entry("synthetic-1","Sample bill",day,999L,Direction.EXPENSE,Repeat.MONTHLY,true)))
            assertEquals(WriteStatus.OK,first.write(value))
            val second=planStore(dir).read()
            assertEquals(ReadStatus.OK,second.status)
            assertEquals(12345L,second.value.openingCents!!.toLong())
            assertEquals("Sample bill",second.value.entries.single().name)
            val file=File(dir,"ledger.record")
            file.writeText("invalid synthetic record")
            assertEquals(ReadStatus.INVALID,planStore(dir).read().status)
            assertEquals(WriteStatus.BLOCKED,planStore(dir).write(value))
            assertEquals("invalid synthetic record",file.readText())
        } finally {dir.deleteRecursively()}
    }
}

package com.edenpractical.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.edenpractical.ledger.core.*
import com.edenpractical.ledger.core.Ledger.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BackupTest {
    private val day=LocalDate.parse("2027-01-31")
    private val sample=Entry("sample","Synthetic utility",day,10000L,Direction.EXPENSE,Repeat.MONTHLY,true)
    private val initial=Plan(day,20000L,listOf(sample),listOf(Adjustment(sample.id,day,day.plusDays(1),12000L,false,true)))
    private val other=Plan(day,null,emptyList())
    private fun reject(action:()->Unit){
        try { action() } catch(_:Exception){return}
        fail("Expected invalid backup")
    }
    @Test fun roundTripAndRejectMalformed(){
        val text=BackupCodec.encode(initial)
        val decoded=BackupCodec.read(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
        assertEquals(PlanCodec.encode(initial),PlanCodec.encode(decoded))
        assertEquals(12000L,decoded.adjustments.single().cents)
        assertTrue(decoded.adjustments.single().settled)
        assertNull(BackupCodec.decode(BackupCodec.encode(other)).openingCents)
        reject{BackupCodec.decode(text.take(text.length/2))}
        reject{BackupCodec.decode(JSONObject(text).put("version",8).toString())}
        reject{BackupCodec.decode(JSONObject(text).put("format","eden-ledger-import").toString())}
        reject{BackupCodec.decode(JSONObject(text).apply{getJSONObject("plan").remove("adjustments")}.toString())}
        reject{BackupCodec.decode(JSONObject(text).apply{getJSONObject("plan").getJSONArray("adjustments").getJSONObject(0).put("entryId","orphan")}.toString())}
        reject{BackupCodec.read(ByteArrayInputStream(ByteArray(MAX_BACKUP_BYTES+1)))}
    }

    @Test fun partialPaymentsAndLegacyBackups(){
        val legacy=JSONObject(BackupCodec.encode(initial)).apply{
            put("version",1)
            getJSONObject("plan").getJSONArray("entries").getJSONObject(0).remove("occurrenceLimit")
            getJSONObject("plan").remove("debts");getJSONObject("plan").remove("history")
            val entries=getJSONObject("plan").getJSONArray("entries");for(i in 0 until entries.length())entries.getJSONObject(i).apply{remove("paymentUrl");remove("paymentAppPackage");remove("officialPaydayOffset")}
            getJSONObject("plan").getJSONArray("adjustments").getJSONObject(0).remove("payments")
        }
        val old=BackupCodec.decode(legacy.toString())
        assertTrue(old.adjustments.single().settled)
        assertEquals(12000L,old.adjustments.single().paidCents)
        val part=Adjustment(sample.id,day,day,10000L,false,false,listOf(
            Payment("first",day.minusDays(2),2500L),Payment("second",day.plusDays(1),1500L)
        ))
        val plan=Plan(day,20000L,listOf(sample),listOf(part))
        val text=BackupCodec.encode(plan)
        val round=BackupCodec.decode(text)
        assertEquals(PlanCodec.encode(plan),PlanCodec.encode(round))
        assertEquals(6000L,round.adjustments.single().remainingCents)
        reject{BackupCodec.decode(JSONObject(text).put("version",1).toString())}
        reject{BackupCodec.decode(JSONObject(text).apply{getJSONObject("plan").getJSONArray("adjustments").getJSONObject(0).remove("payments")}.toString())}
    }
    @Test fun linkedBillAndV2Backup(){
        val linked=Entry(sample.id,sample.name,day,10000L,Direction.EXPENSE,Repeat.MONTHLY,false,"https://payments.example.com/pay","com.example.billing")
        val plan=Plan(day,20000L,listOf(linked))
        val restored=BackupCodec.decode(BackupCodec.encode(plan))
        assertEquals(linked.paymentUrl,restored.entries.single().paymentUrl)
        assertEquals(linked.paymentAppPackage,restored.entries.single().paymentAppPackage)
        val v2=JSONObject(BackupCodec.encode(plan)).apply{
            put("version",2)
            getJSONObject("plan").getJSONArray("entries").getJSONObject(0).remove("occurrenceLimit")
            getJSONObject("plan").remove("debts");getJSONObject("plan").remove("history")
            getJSONObject("plan").getJSONArray("entries").getJSONObject(0).apply{remove("paymentUrl");remove("paymentAppPackage");remove("officialPaydayOffset")}
        }
        assertNull(BackupCodec.decode(v2.toString()).entries.single().paymentUrl)
        reject{BackupCodec.decode(JSONObject(BackupCodec.encode(plan)).apply{getJSONObject("plan").getJSONArray("entries").getJSONObject(0).apply{remove("paymentUrl");remove("paymentAppPackage");remove("officialPaydayOffset")}}.toString())}
        reject{BackupCodec.decode(JSONObject(BackupCodec.encode(plan)).apply{getJSONObject("plan").getJSONArray("entries").getJSONObject(0).put("paymentUrl","javascript:alert(1)")}.toString())}
        reject{BackupCodec.decode(JSONObject(BackupCodec.encode(plan)).apply{put("version",2)}.toString())}
    }
    @Test fun versionThreeBackupAndHistoryRoundTrip(){
        val past=HistoricalPayment("fixture-history",sample.id,day.minusDays(1),2500L)
        val plan=Plan(day,20000L,listOf(sample),emptyList(),listOf(past))
        val encoded=BackupCodec.encode(plan)
        assertEquals(2500L,BackupCodec.decode(encoded).history.single().cents)
        val legacy=JSONObject(BackupCodec.encode(initial)).apply{put("version",3);getJSONObject("plan").getJSONArray("entries").getJSONObject(0).remove("occurrenceLimit");getJSONObject("plan").remove("debts");getJSONObject("plan").remove("history");getJSONObject("plan").getJSONArray("entries").getJSONObject(0).remove("officialPaydayOffset")}
        assertTrue(BackupCodec.decode(legacy.toString()).history.isEmpty())
        reject{BackupCodec.decode(JSONObject(encoded).apply{getJSONObject("plan").remove("history")}.toString())}
        reject{BackupCodec.decode(JSONObject(encoded).apply{getJSONObject("plan").getJSONArray("history").getJSONObject(0).put("entryId","unknown")}.toString())}
    }
    @Test fun versionFourBackupAndEarlyDeposit(){
        val pay=Entry("pay","Synthetic payroll",day,80000L,Direction.INCOME,Repeat.WEEKLY,true,null,null,1)
        val plan=Plan(day,20000L,listOf(pay))
        val encoded=BackupCodec.encode(plan)
        assertEquals(1,BackupCodec.decode(encoded).entries.single().officialPaydayOffset)
        val older=JSONObject(encoded).apply{put("version",4);getJSONObject("plan").getJSONArray("entries").getJSONObject(0).remove("occurrenceLimit");getJSONObject("plan").remove("debts");getJSONObject("plan").getJSONArray("entries").getJSONObject(0).remove("officialPaydayOffset")}
        assertEquals(0,BackupCodec.decode(older.toString()).entries.single().officialPaydayOffset)
        reject{BackupCodec.decode(JSONObject(encoded).apply{getJSONObject("plan").getJSONArray("entries").getJSONObject(0).put("officialPaydayOffset",4)}.toString())}
    }
    @Test fun versionFiveBackupAndDebtRoundTrip(){
        val debt=Debt("account","Synthetic card",DebtType.CREDIT_CARD,"Cards",500000L,day,20000L,1999,null,day,sample.id)
        val plan=Plan(day,20000L,listOf(sample),emptyList(),emptyList(),listOf(debt))
        val encoded=BackupCodec.encode(plan)
        val round=BackupCodec.decode(encoded)
        assertEquals(PlanCodec.encode(plan),PlanCodec.encode(round))
        assertEquals(sample.id,round.debts.single().linkedEntryId)
        val old=JSONObject(encoded).apply{put("version",5);getJSONObject("plan").getJSONArray("entries").getJSONObject(0).remove("occurrenceLimit");getJSONObject("plan").remove("debts")}
        assertTrue(BackupCodec.decode(old.toString()).debts.isEmpty())
        reject{BackupCodec.decode(JSONObject(encoded).apply{getJSONObject("plan").remove("debts")}.toString())}
        reject{BackupCodec.decode(JSONObject(encoded).apply{getJSONObject("plan").getJSONArray("debts").getJSONObject(0).put("linkedEntryId","missing")}.toString())}
        reject{BackupCodec.decode(JSONObject(encoded).apply{getJSONObject("plan").getJSONArray("debts").getJSONObject(0).put("balanceCents",-1)}.toString())}
        val dir=File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,UUID.randomUUID().toString())
        assertTrue(dir.mkdirs())
        try{
            assertEquals(WriteStatus.OK,planStore(dir).write(plan))
            assertEquals(WriteStatus.OK,restorePlan(dir,other))
            assertEquals(500000L,previousPlan(dir).value.debts.single().balanceCents)
            assertEquals(WriteStatus.OK,restorePlan(dir,previousPlan(dir).value))
            assertEquals(PlanCodec.encode(plan),PlanCodec.encode(planStore(dir).read().value))
        }finally{dir.deleteRecursively()}
    }
    @Test fun finiteInstallmentBackupAndLegacy(){
        val bill=Entry("finite","Synthetic installment",day,12000L,Direction.EXPENSE,Repeat.MONTHLY,false,null,null,0,3)
        val plan=Plan(day,20000L,listOf(bill))
        val encoded=BackupCodec.encode(plan)
        assertEquals(3,BackupCodec.decode(encoded).entries.single().occurrenceLimit)
        val legacy=JSONObject(encoded).apply{put("version",6);getJSONObject("plan").getJSONArray("entries").getJSONObject(0).remove("occurrenceLimit")}
        assertNull(BackupCodec.decode(legacy.toString()).entries.single().occurrenceLimit)
        reject{BackupCodec.decode(JSONObject(encoded).apply{getJSONObject("plan").getJSONArray("entries").getJSONObject(0).put("occurrenceLimit",0)}.toString())}
    }
    @Test fun restoreAndUndoPreserveRecords(){
        val dir=File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,UUID.randomUUID().toString())
        assertTrue(dir.mkdirs())
        try{
            val original=planStore(dir)
            assertEquals(WriteStatus.OK,original.write(initial))
            assertEquals(WriteStatus.OK,restorePlan(dir,other))
            assertEquals(PlanCodec.encode(other),PlanCodec.encode(planStore(dir).read().value))
            val previous=previousPlan(dir)
            assertEquals(ReadStatus.OK,previous.status)
            assertEquals(PlanCodec.encode(initial),PlanCodec.encode(previous.value))
            assertEquals(WriteStatus.OK,restorePlan(dir,previous.value))
            assertEquals(PlanCodec.encode(initial),PlanCodec.encode(planStore(dir).read().value))
            assertEquals(PlanCodec.encode(other),PlanCodec.encode(previousPlan(dir).value))
            // A corrupt rollback record blocks replacement, leaving both bytes unchanged.
            val rollback=File(dir,"ledger.before-restore.record")
            rollback.writeText("invalid snapshot")
            val active=File(dir,"ledger.record")
            val before=active.readBytes()
            assertEquals(WriteStatus.BLOCKED,restorePlan(dir,other))
            assertArrayEquals(before,active.readBytes())
            assertEquals("invalid snapshot",rollback.readText())
            active.writeText("invalid active")
            assertEquals(WriteStatus.BLOCKED,restorePlan(dir,other))
            assertEquals("invalid active",active.readText())
        }finally{dir.deleteRecursively()}
    }
}

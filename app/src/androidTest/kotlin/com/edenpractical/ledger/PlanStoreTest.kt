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
            val legacy=org.json.JSONObject(PlanCodec.encode(old)).apply{remove("adjustments")}.toString()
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
            val legacy=org.json.JSONObject(PlanCodec.encode(old)).apply{getJSONArray("adjustments").getJSONObject(0).remove("payments")}.toString()
            val file=File(dir,"ledger.record")
            file.writeText("eden-local\n1\n"+legacy)
            val read=planStore(dir).read()
            assertEquals(ReadStatus.OK,read.status)
            assertEquals(11000L,read.value.adjustments.single().paidCents)
            assertTrue(file.readText().startsWith("eden-local\n1\n"))
            val split=Adjustment(entry.id,day,day,11000L,false,false,listOf(Payment("part",day,2500L)))
            val updated=Plan(day,12345L,listOf(entry),listOf(split))
            assertEquals(WriteStatus.OK,planStore(dir).write(updated))
            assertTrue(file.readText().startsWith("eden-local\n2\n"))
            val next=planStore(dir).read().value.adjustments.single()
            assertEquals(2500L,next.paidCents)
            assertEquals(8500L,next.remainingCents)
            assertEquals("part",next.payments.single().id)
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

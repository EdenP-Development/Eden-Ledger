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

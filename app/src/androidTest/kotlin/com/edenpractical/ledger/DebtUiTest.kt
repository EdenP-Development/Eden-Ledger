package com.edenpractical.ledger

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.edenpractical.ledger.core.*
import com.edenpractical.ledger.core.Ledger.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

@RunWith(AndroidJUnit4::class)
class DebtUiTest{
    @get:Rule val compose=createEmptyComposeRule()
    @Test fun groupedDebtAndAddAccountDoNotChangeForecast(){
        val test=InstrumentationRegistry.getInstrumentation()
        val context=test.targetContext
        assertTrue(context.packageName.endsWith(".debug"))
        val files=context.filesDir
        val record=File(files,"ledger.record")
        val store=planStore(files)
        assertFalse(record.exists());assertEquals(ReadStatus.EMPTY,store.read().status)
        val today=LocalDate.now()
        val bill=Entry("fixture-card-bill","Synthetic card payment",today,3500L,Direction.EXPENSE,Repeat.MONTHLY,true)
        val auto=Entry("fixture-car-bill","Synthetic auto payment",today,30000L,Direction.EXPENSE,Repeat.MONTHLY,false)
        val card=Debt("card","Synthetic card",DebtType.CREDIT_CARD,"Credit cards",125000L,today,3500L,2499,null,today,bill.id)
        val car=Debt("car","Synthetic auto",DebtType.VEHICLE,"Vehicle loans",1200000L,today,30000L,599,40,today,auto.id)
        val affirm=Debt("bnpl","Synthetic installment",DebtType.BNPL,"Installments",24000L,today,8000L,0,3,null,null)
        val initial=Plan(today,150000L,listOf(bill,auto),emptyList(),emptyList(),listOf(card,car,affirm))
        val before=Ledger.forecast(initial,YearMonth.from(today))
        try{
            assertEquals(WriteStatus.OK,store.write(initial))
            ActivityScenario.launch(MainActivity::class.java).use{
                compose.waitUntil(8000){try{compose.onNodeWithText("Debts").fetchSemanticsNode();true}catch(_:AssertionError){false}catch(_:IllegalStateException){false}}
                compose.onNodeWithText("Debts").performClick()
                compose.onNodeWithText("Total outstanding debt").assertIsDisplayed()
                capture("debt-overview.png")
                val unchanged=record.readBytes()
                compose.onNodeWithText("Compare consolidation loan").performScrollTo().performClick()
                compose.onNodeWithTag("consolidation-account:card").performClick()
                compose.onNodeWithText("Loan terms").performClick()
                compose.onNodeWithTag("consolidation-rate").performTextInput("12")
                compose.onNodeWithTag("consolidation-term").performScrollTo().performTextInput("12")
                compose.onNodeWithText("Compare loan").performClick()
                compose.onNodeWithText("Loan comparison").assertIsDisplayed()
                compose.onNodeWithText("Estimated regular monthly payment").assertIsDisplayed()
                capture("consolidation-preview.png")
                compose.onNodeWithText("Done").performClick()
                assertArrayEquals(unchanged,record.readBytes())
                compose.onNodeWithText("+ Debt").performClick()
                compose.onNodeWithText("Add debt").assertIsDisplayed()
                capture("add-debt.png")
                compose.onNodeWithTag("debt-name").performTextReplacement("Synthetic new account")
                compose.onNodeWithTag("debt-name").assertTextContains("Synthetic new account")
                compose.onNodeWithTag("debt-balance").performTextReplacement("500.00")
                compose.onNodeWithTag("debt-balance").assertTextContains("500.00")
                compose.onNodeWithTag("debt-group").performScrollTo().performTextReplacement("Consolidation candidates")
                compose.onNodeWithTag("debt-group").assertTextContains("Consolidation candidates")
                compose.onNodeWithText("Save debt").performClick()
                try{compose.waitUntil(8000){store.read().value.debts.size==4}}catch(e:Exception){runCatching{capture("debt-save-timeout.png")};throw e}
                val updated=store.read().value
                val added=updated.debts.single{it.name=="Synthetic new account"}
                assertEquals(50000L,added.balanceCents)
                assertEquals("Consolidation candidates",added.group)
                assertNull(added.minimumCents)
                assertEquals(2,updated.entries.size)
                assertEquals(bill.id,updated.debts.single{it.id==card.id}.linkedEntryId)
                val after=Ledger.forecast(updated,YearMonth.from(today))
                assertEquals(before.expenses,after.expenses)
                assertEquals(before.closing,after.closing)
                compose.waitUntil(8000){try{compose.onNodeWithText("Schedules").fetchSemanticsNode();true}catch(_:AssertionError){false}catch(_:IllegalStateException){false}}
                compose.onNodeWithText("Schedules").performClick()
                compose.onNodeWithText("Financial report").performScrollTo().performClick()
                compose.onNodeWithTag("report-debt-summary").performScrollTo().performClick()
                compose.onNodeWithTag("report-debt-details").performScrollTo().performClick()
                compose.onNodeWithText("Preview report").performClick()
                compose.waitUntil(8000){try{compose.onNodeWithText("Review financial report").fetchSemanticsNode();true}catch(_:AssertionError){false}catch(_:IllegalStateException){false}}
                compose.onNodeWithText("Review financial report").assertIsDisplayed()
                capture("debt-report-preview.png")
                compose.onNodeWithText("Close").performClick()
            }
        }finally{
            record.delete();File(files,"ledger.record.bak").delete();File(files,"ledger.record.new").delete()
        }
    }
    private fun capture(name:String){
        compose.waitForIdle()
        val test=InstrumentationRegistry.getInstrumentation()
        test.waitForIdleSync()
        val automation=test.uiAutomation
        automation.waitForIdle(350,5000)
        automation.takeScreenshot()?.recycle()
        Thread.sleep(250)
        val bitmap=checkNotNull(automation.takeScreenshot())
        try{QaCapture.write(bitmap,name)}finally{bitmap.recycle()}
    }
}

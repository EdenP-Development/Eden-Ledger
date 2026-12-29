package com.edenpractical.ledger

import android.graphics.Bitmap
import android.os.Build
import androidx.test.filters.SdkSuppress
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.edenpractical.ledger.core.*
import com.edenpractical.ledger.core.Ledger.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.YearMonth

/** Synthetic, disposable debug UI only; refuses to overwrite an existing record. */
@RunWith(AndroidJUnit4::class)
class VisualPreviewTest {
    @get:Rule val compose=createEmptyComposeRule()
    @SdkSuppress(minSdkVersion=29)
    @Test fun captureTimelineAndSchedules() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        assertTrue(context.packageName.endsWith(".debug"))
        val files=context.filesDir
        val record=File(files,"ledger.record")
        val store=planStore(files)
        assertEquals(ReadStatus.EMPTY,store.read().status)
        assertFalse(record.exists())
        assertEquals(ReadStatus.EMPTY,previousPlan(files).status)
        assertFalse(File(files,"ledger.before-restore.record").exists())
        val first=YearMonth.now().atDay(1)
        val entries=listOf(
            Entry("fixture-home","Home payment",first,120000,Direction.EXPENSE,Repeat.MONTHLY,false,"https://payments.example.com/pay","com.example.syntheticbilling"),
            Entry("fixture-pay","Weekly payday",first.plusDays(2),65000,Direction.INCOME,Repeat.WEEKLY,true),
            Entry("fixture-power","Electricity",first.minusMonths(3).plusDays(3),9800,Direction.EXPENSE,Repeat.MONTHLY,true),
            Entry("fixture-water","Water",first.plusDays(6),4200,Direction.EXPENSE,Repeat.MONTHLY,true),
            Entry("fixture-split","Split bill",first.plusDays(1),10000,Direction.EXPENSE,Repeat.MONTHLY,false)
        )
        val history=listOf(
            Adjustment("fixture-power",first.minusMonths(3).plusDays(3),first.minusMonths(3).plusDays(4),8400,false,true),
            Adjustment("fixture-power",first.minusMonths(2).plusDays(3),first.minusMonths(2).plusDays(4),11200,false,true),
            Adjustment("fixture-power",first.minusMonths(1).plusDays(3),first.minusMonths(1).plusDays(3),10200,true,false),
            Adjustment("fixture-split",first.plusDays(1),first.plusDays(1),10000,false,false,listOf(Payment("fixture-part",first.minusDays(1),2500)))
        )
        val imported=listOf(HistoricalPayment("fixture-history","fixture-power",first.minusMonths(4).plusDays(3),5000L))
        try {
            assertEquals(WriteStatus.OK,store.write(Plan(first,130000L,entries.take(1))))
            assertEquals(WriteStatus.OK,restorePlan(files,Plan(first,130000L,entries,history,imported)))
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.waitUntil(8000){try{compose.onNodeWithText("View: List").fetchSemanticsNode();true}catch(_:AssertionError){false}catch(_:IllegalStateException){false}}
                compose.onNodeWithText("View: List").assertIsDisplayed()
                compose.onNodeWithText("Home payment").assertIsDisplayed()
                capture("compact-list.png")
                compose.onNodeWithText("Home payment").performClick()
                compose.onNodeWithText("Save occurrence").assertIsDisplayed()
                capture("edit-occurrence.png")
                compose.onNodeWithText("Open payment app").assertIsDisplayed()
                compose.onNodeWithText("Open payment website").assertIsDisplayed()
                capture("payment-shortcuts.png")
                compose.onNodeWithText("Open payment app").performClick()
                compose.onNodeWithText("This app is unavailable. Use the payment website if saved.").assertExists()
                assertFalse(store.read().value.adjustments.any{it.entryId=="fixture-home"})
                compose.onNodeWithContentDescription("Mark paid").performScrollTo().performClick()
                compose.onNodeWithText("Save occurrence").performClick()
                compose.waitUntil(8000){try{compose.onNodeWithText("Paid").fetchSemanticsNode();true}catch(_:AssertionError){false}catch(_:IllegalStateException){false}}
                assertTrue(store.read().value.adjustments.single{it.entryId=="fixture-home"}.settled)
                compose.onNodeWithText("Home payment").performClick()
                compose.onNodeWithText("Reset this occurrence").performScrollTo().performClick()
                compose.waitUntil(8000){try{compose.onNodeWithText("Paid").assertDoesNotExist();true}catch(_:AssertionError){false}}
                assertEquals(history.size,store.read().value.adjustments.size)
                compose.onNodeWithText("Split bill").performClick()
                compose.onNodeWithText("Total bill ($)").assertIsDisplayed()
                compose.onNodeWithText("$75.00").assertIsDisplayed()
                capture("partial-payments.png")
                compose.onNodeWithText("Cancel").performClick()
                compose.waitForIdle()
                compose.onNodeWithText("View: List").performClick()
                compose.onNodeWithText("Calendar").performClick()
                compose.onNodeWithText("View: Calendar").assertIsDisplayed()
                capture("calendar.png")
                compose.onNodeWithText("View: Calendar").performClick()
                compose.onNodeWithText("Pay periods").performClick()
                compose.onNodeWithText("Funding windows").assertIsDisplayed()
                capture("pay-periods.png")
                compose.onNodeWithText("View: Pay periods").performClick()
                compose.onNodeWithText("Overview").performClick()
                compose.onNodeWithText("Projected month-end balance").assertIsDisplayed()
                capture("timeline.png")
                compose.onNodeWithText("Schedules").performClick()
                compose.onNodeWithText("Manage schedules").assertIsDisplayed()
                compose.onNodeWithText("Home payment").assertIsDisplayed()
                capture("schedules.png")
                compose.onNodeWithContentDescription("History for Electricity").performScrollTo().performClick()
                compose.onNodeWithText("Electricity history").assertIsDisplayed()
                compose.onNodeWithText("$246.00").assertIsDisplayed()
                capture("utility-history.png")
                compose.onNodeWithText("12 months").performClick()
                compose.onNodeWithText("6 months").performClick()
                compose.onNodeWithText("Manage imported payments").performScrollTo().performClick()
                compose.onNodeWithText("Imported payments").assertIsDisplayed()
                compose.onNodeWithTag("imported-amount:fixture-history").assertIsDisplayed()
                capture("imported-payment-history.png")
                compose.onNodeWithText("Remove").performClick()
                compose.onNodeWithText("Remove historical payment?").assertIsDisplayed()
                compose.onNodeWithText("Cancel").performClick()
                assertEquals(1,store.read().value.history.size)
                compose.onNodeWithText("Close imported payments").performClick()
                compose.onNodeWithText("Close").performClick()
                assertEquals(1,store.read().value.history.size)
                compose.onNodeWithText("Backups").performClick()
                compose.onNodeWithText("Export backup").assertIsDisplayed()
                capture("backups.png")
                compose.onNodeWithText("Restore previous plan").performClick()
                compose.waitUntil(8000){try{compose.onNodeWithText("Review restore").fetchSemanticsNode();true}catch(_:AssertionError){false}catch(_:IllegalStateException){false}}
                capture("restore-preview.png")
                compose.onNodeWithText("Cancel").performClick()
                assertEquals(5,store.read().value.entries.size)
                compose.onNodeWithText("Financial report").performScrollTo().performClick()
                compose.onNodeWithText("Preview report").assertIsDisplayed()
                capture("report-options.png")
                compose.onNodeWithText("Preview report").performClick()
                compose.waitUntil(8000){try{compose.onNodeWithText("Review financial report").fetchSemanticsNode();true}catch(_:AssertionError){false}catch(_:IllegalStateException){false}}
                compose.onNodeWithText("Export JSON").assertIsDisplayed()
                compose.onNodeWithText("Export text").assertIsDisplayed()
                capture("report-preview.png")
                compose.onNodeWithText("Close").performClick()
                assertEquals(5,store.read().value.entries.size)
                compose.onNodeWithText("+ Bill").performClick()
                compose.onNodeWithText("Add bill").assertIsDisplayed()
                capture("add-bill.png")
                compose.onNodeWithText("Choose payment app (optional)").performScrollTo().performClick()
                compose.onNodeWithText("Choose payment app").assertIsDisplayed()
                capture("payment-app-picker.png")
                compose.onNodeWithText("Close app picker").performClick()
                compose.onNodeWithText("Cancel").performClick()
                compose.onNodeWithContentDescription("History for Electricity").performScrollTo().performClick()
                compose.onNodeWithText("Manage imported payments").performScrollTo().performClick()
                compose.onNodeWithText("Remove").performClick()
                compose.onNodeWithText("Remove payment").performClick()
                compose.waitUntil(8000){store.read().value.history.isEmpty()}
                compose.waitUntil(8000){try{compose.onNodeWithText("No imported payments for this bill.").fetchSemanticsNode();true}catch(_:AssertionError){false}catch(_:IllegalStateException){false}}
                compose.onNodeWithText("No imported payments for this bill.").assertIsDisplayed()
                compose.onNodeWithText("Close imported payments").performClick()
                compose.onNodeWithText("$196.00").assertIsDisplayed()
                compose.onNodeWithText("Close").performClick()
                compose.onNodeWithText("+ Expense").performClick()
                compose.onNodeWithText("Record expense").assertIsDisplayed()
                capture("quick-expense.png")
                compose.onNodeWithText("Cancel").performClick()
                assertEquals(5,store.read().value.entries.size)
                compose.onNodeWithText("+ Expense").performClick()
                compose.onNodeWithTag("quick-expense-name").performTextReplacement("Synthetic purchase")
                compose.onNodeWithTag("quick-expense-name").assertTextContains("Synthetic purchase")
                compose.onNodeWithTag("quick-expense-amount").performTextReplacement("12.34")
                compose.onNodeWithTag("quick-expense-amount").assertTextContains("12.34")
                compose.onNodeWithText("Record paid expense").performClick()
                try{compose.waitUntil(8000){store.read().value.entries.size==6}}catch(e:Exception){runCatching{capture("expense-save-timeout.png")};throw e}
                val recorded=store.read().value
                val expense=recorded.entries.single{it.name=="Synthetic purchase"}
                assertEquals(1234L,expense.cents)
                assertEquals(Repeat.ONCE,expense.repeat)
                assertTrue(recorded.adjustments.single{it.entryId==expense.id}.settled)
                assertEquals(1234L,recorded.adjustments.single{it.entryId==expense.id}.cents)
                compose.waitUntil(8000){try{compose.onNodeWithText("+ Bill").assertIsEnabled();true}catch(_:AssertionError){false}catch(_:IllegalStateException){false}}
                compose.onNodeWithText("+ Bill").performClick()
                compose.onNodeWithText("Repeats: Once").performScrollTo().performClick()
                compose.onNodeWithText("Monthly").performClick()
                compose.onNodeWithTag("installment-limit").performScrollTo().assertIsDisplayed()
                capture("finite-installment.png")
                compose.onNodeWithTag("schedule-name").performScrollTo().performTextInput("Synthetic finite bill")
                compose.onNodeWithTag("schedule-amount").performScrollTo().performTextInput("25.00")
                compose.onNodeWithTag("installment-limit").performScrollTo().performTextInput("3")
                compose.onNodeWithText("Save").performClick()
                compose.waitUntil(8000){store.read().value.entries.size==7}
                val finite=store.read().value.entries.single{it.name=="Synthetic finite bill"}
                assertEquals(3,finite.occurrenceLimit)
                assertEquals(finite.date.plusMonths(2),finite.finalScheduledDate())
                assertTrue(Ledger.events(listOf(finite),finite.finalScheduledDate().plusDays(1),finite.finalScheduledDate().plusMonths(2)).isEmpty())
            }
        } finally {
            // Only the fixture created by this test, after first confirming no record existed.
            record.delete()
            File(files,"ledger.record.bak").delete()
            File(files,"ledger.record.new").delete()
            listOf("ledger.before-restore.record","ledger.before-restore.record.bak","ledger.before-restore.record.new").forEach{File(files,it).delete()}
        }
    }
    private fun capture(name:String){
        check(Build.VERSION.SDK_INT>=29)
        compose.waitForIdle()
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        val automation=instrumentation.uiAutomation
        automation.waitForIdle(350,5000)
        automation.takeScreenshot()?.recycle()
        Thread.sleep(250)
        val bitmap=automation.takeScreenshot() ?: error("No native screenshot")
        try{
            assertTrue(bitmap.width>=400 && bitmap.height>=600)
            QaCapture.write(bitmap,name)
        }finally{bitmap.recycle()}
    }
}

package com.edenpractical.ledger

import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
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
    @Test fun captureTimelineAndSchedules() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        assertTrue(context.packageName.endsWith(".debug"))
        val files=context.filesDir
        val record=File(files,"ledger.record")
        val store=planStore(files)
        assertEquals(ReadStatus.EMPTY,store.read().status)
        assertFalse(record.exists())
        val first=YearMonth.now().atDay(1)
        val entries=listOf(
            Entry("fixture-home","Home payment",first,120000,Direction.EXPENSE,Repeat.MONTHLY,false),
            Entry("fixture-pay","Weekly payday",first.plusDays(2),65000,Direction.INCOME,Repeat.WEEKLY,true),
            Entry("fixture-power","Electricity",first.plusDays(3),9800,Direction.EXPENSE,Repeat.MONTHLY,true),
            Entry("fixture-water","Water",first.plusDays(6),4200,Direction.EXPENSE,Repeat.MONTHLY,true)
        )
        val out=File(files,"visual-qa")
        assertTrue(out.mkdirs()||out.isDirectory)
        try {
            assertEquals(WriteStatus.OK,store.write(Plan(first,130000L,entries)))
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.waitUntil(8000){try{compose.onNodeWithText("Projected month-end balance").fetchSemanticsNode();true}catch(_:AssertionError){false}catch(_:IllegalStateException){false}}
                compose.onNodeWithText("Projected month-end balance").assertIsDisplayed()
                capture(out,"timeline.png")
                compose.onNodeWithText("Schedules").performClick()
                compose.onNodeWithText("Manage schedules").assertIsDisplayed()
                compose.onNodeWithText("Home payment").assertIsDisplayed()
                capture(out,"schedules.png")
                compose.onNodeWithText("+ Bill").performClick()
                compose.onNodeWithText("Add bill").assertIsDisplayed()
                capture(out,"add-bill.png")
                compose.onNodeWithText("Cancel").performClick()
            }
        } finally {
            // Only the fixture created by this test, after first confirming no record existed.
            record.delete()
            File(files,"ledger.record.bak").delete()
            File(files,"ledger.record.new").delete()
        }
    }
    private fun capture(directory:File,name:String){
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        Thread.sleep(250)
        val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            ?: error("No native screenshot")
        try {
            assertTrue(bitmap.width>=400 && bitmap.height>=600)
            File(directory,name).outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        } finally {bitmap.recycle()}
    }
}

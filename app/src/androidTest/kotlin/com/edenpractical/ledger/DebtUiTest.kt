package com.edenpractical.ledger

import android.content.ContentValues
import android.provider.MediaStore
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsDisplayed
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
                compose.onNodeWithText("+ Debt").performClick()
                compose.onNodeWithText("Add debt").assertIsDisplayed()
                capture("add-debt.png")
                compose.onNodeWithTag("debt-name").performTextInput("Synthetic new account")
                compose.onNodeWithTag("debt-balance").performTextInput("500.00")
                compose.onNodeWithTag("debt-group").performScrollTo().performTextReplacement("Consolidation candidates")
                compose.onNodeWithText("Save debt").performClick()
                compose.waitUntil(8000){store.read().value.debts.size==4}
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
        val resolver=test.targetContext.contentResolver
        val uri=checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply{
            put(MediaStore.Images.Media.DISPLAY_NAME,name);put(MediaStore.Images.Media.MIME_TYPE,"image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/EdenLedger-VisualQA");put(MediaStore.Images.Media.IS_PENDING,1)
        }))
        try{
            checkNotNull(resolver.openOutputStream(uri)).use{check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}
            check(resolver.update(uri,ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)},null,null)==1)
        }catch(error:Throwable){resolver.delete(uri,null,null);throw error}finally{bitmap.recycle()}
    }
}

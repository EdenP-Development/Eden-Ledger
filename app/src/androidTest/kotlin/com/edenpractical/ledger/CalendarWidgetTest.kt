package com.edenpractical.ledger

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.MediaStore
import android.view.View
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ActivityScenario
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import androidx.test.platform.app.InstrumentationRegistry
import com.edenpractical.ledger.core.Ledger
import com.edenpractical.ledger.core.Ledger.*
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalendarWidgetTest {
    @get:Rule val compose=createEmptyComposeRule()
    @Test fun widgetDateOpensCalendar(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val day=LocalDate.parse("2027-01-07")
        ActivityScenario.launch<MainActivity>(LedgerCalendarWidget.dayIntent(context,day)).use{
            compose.waitUntil(8000){try{compose.onNodeWithText("View: Calendar").fetchSemanticsNode();true}catch(_:AssertionError){false}catch(_:IllegalStateException){false}}
            compose.onNodeWithText("January 2027").assertIsDisplayed()
            compose.onNodeWithText("Thu, Jan 7").performScrollTo().assertIsDisplayed()
        }
    }
    @Test fun datesAndNativeRemoteViews(){
        val test=InstrumentationRegistry.getInstrumentation()
        val context=test.targetContext
        val day=LocalDate.parse("2027-01-07")
        val pay=Entry("p","Fictional paycheck",day,80000L,Direction.INCOME,Repeat.WEEKLY,true,null,null,1)
        val bill=Entry("b","Fictional bill",day,10000L,Direction.EXPENSE,Repeat.MONTHLY,false)
        val paid=Entry("b2","Fictional paid bill",day.plusDays(1),5000L,Direction.EXPENSE,Repeat.ONCE,false)
        val plan=Plan(day,20000L,listOf(pay,bill,paid),listOf(Adjustment(paid.id,paid.date,paid.date,paid.cents,false,true)))
        assertEquals(4L*80000L,Ledger.forecast(plan,YearMonth.from(day)).income)
        assertEquals(1,Ledger.officialPaydays(plan,YearMonth.from(day))[day.plusDays(1)])
        val cross=Entry("q","Fictional payroll",LocalDate.parse("2026-12-31"),10000L,Direction.INCOME,Repeat.WEEKLY,true,null,null,1)
        assertEquals(1,Ledger.officialPaydays(Plan(day,null,listOf(cross)),YearMonth.from(day))[LocalDate.parse("2027-01-01")])
        val moved=Plan(day,20000L,listOf(pay),listOf(Adjustment(pay.id,day,day.plusDays(1),pay.cents,false,true)))
        assertEquals(1,Ledger.events(moved,day,day.plusDays(1)).size)
        assertEquals(day.plusDays(1),Ledger.events(moved,day,day.plusDays(1)).single().date)
        assertEquals("edenledger://calendar/2027-01-07",LedgerCalendarWidget.dayIntent(context,day).data.toString())
        val views=LedgerCalendarWidget.calendarViews(context,plan,day)
        var rendered:Bitmap?=null
        test.runOnMainSync{
            val root=views.apply(context,null)
            assertEquals("7\nP B",root.findViewById<TextView>(R.id.calendar_day_11).text.toString())
            assertEquals("8\n✓ O",root.findViewById<TextView>(R.id.calendar_day_12).text.toString())
            assertTrue(root.findViewById<TextView>(R.id.calendar_day_11).contentDescription.contains("1 unpaid"))
            assertFalse(root.findViewById<TextView>(R.id.calendar_day_11).contentDescription.contains("Fictional"))
            val width=(320*context.resources.displayMetrics.density).toInt()
            val height=(320*context.resources.displayMetrics.density).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            root.layout(0,0,width,height)
            rendered=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888).also{root.draw(Canvas(it))}
        }
        val bitmap=checkNotNull(rendered)
        val resolver=context.contentResolver
        val uri=checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply{
            put(MediaStore.Images.Media.DISPLAY_NAME,"calendar-widget.png")
            put(MediaStore.Images.Media.MIME_TYPE,"image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/EdenLedger-VisualQA")
            put(MediaStore.Images.Media.IS_PENDING,1)
        }))
        try{
            checkNotNull(resolver.openOutputStream(uri)).use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
            check(resolver.update(uri,ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)},null,null)==1)
        }catch(error:Throwable){resolver.delete(uri,null,null);throw error}finally{bitmap.recycle()}
    }
}

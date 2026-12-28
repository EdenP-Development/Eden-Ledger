package com.edenpractical.ledger

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.provider.MediaStore
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.edenpractical.ledger.core.Ledger.*
import com.edenpractical.ledger.core.WidgetSummary
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class SummaryWidgetsTest {
    @Test fun privacyAndNativeWidgetRendering(){
        val test=InstrumentationRegistry.getInstrumentation()
        val context=test.targetContext
        val today=LocalDate.parse("2027-01-07")
        val pay=Entry("p","Synthetic income",today,80000L,Direction.INCOME,Repeat.WEEKLY,true,null,null,1)
        val bill=Entry("b","Synthetic electricity",today,10000L,Direction.EXPENSE,Repeat.ONCE,false)
        val home=Entry("h","Synthetic internet",today.plusDays(1),6500L,Direction.EXPENSE,Repeat.ONCE,false)
        val expense=Entry("c","Synthetic installment",today.plusDays(2),3800L,Direction.EXPENSE,Repeat.ONCE,false)
        val summary=WidgetSummary.build(Plan(today,15000L,listOf(pay,bill,home,expense)),today)
        var rendered:Bitmap?=null
        test.runOnMainSync{
            val privateBills=SummaryWidgets.billsViews(context,summary,today,WidgetPrivacy()).apply(context,null)
            assertEquals("Bill due",privateBills.findViewById<TextView>(R.id.upcoming_name_1).text.toString())
            val hidden=privateBills.findViewById<TextView>(R.id.upcoming_amount_1)
            assertEquals("",hidden.text.toString());assertEquals(View.GONE,hidden.visibility)
            val privatePay=SummaryWidgets.paydayViews(context,summary,today,WidgetPrivacy()).apply(context,null)
            assertEquals(View.GONE,privatePay.findViewById<TextView>(R.id.payday_amount).visibility)
            assertEquals("",privatePay.findViewById<TextView>(R.id.payday_amount).text.toString())
            val bills=SummaryWidgets.billsViews(context,summary,today,WidgetPrivacy(names=true,amounts=true)).apply(context,null)
            assertEquals("Synthetic electricity",bills.findViewById<TextView>(R.id.upcoming_name_1).text.toString())
            assertEquals("$100.00",bills.findViewById<TextView>(R.id.upcoming_amount_1).text.toString())
            val payday=SummaryWidgets.paydayViews(context,summary,today,WidgetPrivacy(names=false,amounts=true)).apply(context,null)
            assertEquals("Today",payday.findViewById<TextView>(R.id.payday_date).text.toString())
            assertEquals("Projected before pay: $50.00",payday.findViewById<TextView>(R.id.payday_amount).text.toString())
            val density=context.resources.displayMetrics.density
            val root=LinearLayout(context).apply{
                orientation=LinearLayout.VERTICAL
                setBackgroundColor(Color.TRANSPARENT)
                setPadding((8*density).toInt(),(8*density).toInt(),(8*density).toInt(),(8*density).toInt())
                val height=(148*density).toInt()
                addView(bills,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,height))
                addView(payday,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,height).apply{topMargin=(8*density).toInt()})
            }
            val width=(320*density).toInt()
            val height=(320*density).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            root.layout(0,0,width,height)
            rendered=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888).also{root.draw(Canvas(it))}
        }
        val bitmap=checkNotNull(rendered)
        val resolver=context.contentResolver
        val uri=checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply{
            put(MediaStore.Images.Media.DISPLAY_NAME,"summary-widgets.png")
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

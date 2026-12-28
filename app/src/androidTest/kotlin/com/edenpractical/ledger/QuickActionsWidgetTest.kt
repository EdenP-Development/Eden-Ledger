package com.edenpractical.ledger

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.MediaStore
import android.view.View
import android.widget.TextView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.edenpractical.ledger.core.ReadStatus
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuickActionsWidgetTest {
    @get:Rule val compose=createEmptyComposeRule()
    @Test fun openEachFormAndCancelWithoutWriting(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(ReadStatus.EMPTY,planStore(context.filesDir).read().status)
        for((action,title) in listOf(QuickAction.EXPENSE to "Record expense",QuickAction.BILL to "Add bill",QuickAction.INCOME to "Add income")){
            val intent=LedgerQuickActionsWidget.actionIntent(context,action)
            assertEquals("edenledger://quick/"+action.route,intent.data.toString())
            ActivityScenario.launch<MainActivity>(intent).use{
                compose.waitUntil(8000){try{compose.onNodeWithText(title).fetchSemanticsNode();true}catch(_:AssertionError){false}catch(_:IllegalStateException){false}}
                compose.onNodeWithText(title).assertIsDisplayed()
                compose.onNodeWithText("Cancel").performClick()
            }
            assertEquals(ReadStatus.EMPTY,planStore(context.filesDir).read().status)
        }
    }
    @Test fun renderNativeQuickActions(){
        val test=InstrumentationRegistry.getInstrumentation()
        val context=test.targetContext
        var rendered:Bitmap?=null
        test.runOnMainSync{
            val root=LedgerQuickActionsWidget.views(context).apply(context,null)
            assertEquals("+ Expense",root.findViewById<TextView>(R.id.quick_expense).text.toString())
            assertEquals("+ Bill",root.findViewById<TextView>(R.id.quick_bill).text.toString())
            assertEquals("+ Income",root.findViewById<TextView>(R.id.quick_income).text.toString())
            val density=context.resources.displayMetrics.density
            val width=(320*density).toInt()
            val height=(80*density).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            root.layout(0,0,width,height)
            rendered=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888).also{root.draw(Canvas(it))}
        }
        val bitmap=checkNotNull(rendered)
        val resolver=context.contentResolver
        val uri=checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply{
            put(MediaStore.Images.Media.DISPLAY_NAME,"quick-actions-widget.png")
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

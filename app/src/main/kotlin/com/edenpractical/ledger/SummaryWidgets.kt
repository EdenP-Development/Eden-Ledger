package com.edenpractical.ledger

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.widget.RemoteViews
import com.edenpractical.ledger.core.Ledger
import com.edenpractical.ledger.core.Ledger.Plan
import com.edenpractical.ledger.core.ReadStatus
import com.edenpractical.ledger.core.WidgetSummary
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.Executors

internal data class WidgetPrivacy(val names:Boolean=false,val amounts:Boolean=false){
    companion object{
        fun read(context:Context):WidgetPrivacy{
            val p=context.getSharedPreferences("widget_preferences",Context.MODE_PRIVATE)
            return WidgetPrivacy(p.getBoolean("names",false),p.getBoolean("amounts",false))
        }
        fun save(context:Context,value:WidgetPrivacy){
            context.getSharedPreferences("widget_preferences",Context.MODE_PRIVATE).edit()
                .putBoolean("names",value.names).putBoolean("amounts",value.amounts).apply()
        }
    }
}

abstract class LedgerSummaryWidgetProvider:AppWidgetProvider(){
    abstract val forPayday:Boolean
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray){
        val pending=goAsync()
        val app=context.applicationContext
        SummaryWidgets.worker.execute{
            try{
                val read=planStore(app.filesDir).read()
                val plan=if(read.status==ReadStatus.OK||read.status==ReadStatus.EMPTY)read.value else null
                SummaryWidgets.render(app,manager,ids,plan,forPayday)
            }catch(_:Exception){runCatching{SummaryWidgets.render(app,manager,ids,null,forPayday)}}
            finally{pending.finish()}
        }
    }
}
class UpcomingBillsWidget:LedgerSummaryWidgetProvider(){override val forPayday=false}
class PaydayWidget:LedgerSummaryWidgetProvider(){override val forPayday=true}

internal object SummaryWidgets{
    val worker=Executors.newSingleThreadExecutor()
    private val dueDate=DateTimeFormatter.ofPattern("EEE, MMM d",Locale.US)
    private val rows=intArrayOf(R.id.upcoming_row_1,R.id.upcoming_row_2,R.id.upcoming_row_3)
    private val dates=intArrayOf(R.id.upcoming_date_1,R.id.upcoming_date_2,R.id.upcoming_date_3)
    private val names=intArrayOf(R.id.upcoming_name_1,R.id.upcoming_name_2,R.id.upcoming_name_3)
    private val amounts=intArrayOf(R.id.upcoming_amount_1,R.id.upcoming_amount_2,R.id.upcoming_amount_3)
    private fun money(cents:Long)=NumberFormat.getCurrencyInstance(Locale.US).format(BigDecimal.valueOf(cents,2))
    private fun open(context:Context,date:LocalDate)=PendingIntent.getActivity(context,0,
        LedgerCalendarWidget.dayIntent(context,date),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun label(date:LocalDate,today:LocalDate)=if(date==today)"Today" else date.format(dueDate)
    fun refresh(context:Context,plan:Plan?){
        val app=context.applicationContext
        worker.execute{
            val manager=AppWidgetManager.getInstance(app)
            for(payday in listOf(false,true)){
                val provider=if(payday)PaydayWidget::class.java else UpcomingBillsWidget::class.java
                val ids=manager.getAppWidgetIds(ComponentName(app,provider))
                if(ids.isNotEmpty())runCatching{render(app,manager,ids,plan,payday)}
            }
        }
    }
    fun render(context:Context,manager:AppWidgetManager,ids:IntArray,plan:Plan?,payday:Boolean){
        // Read current preference immediately before publishing to avoid retaining an earlier opt-in on periodic refresh.
        val today=LocalDate.now().coerceIn(Ledger.MIN_DATE,Ledger.MAX_DATE)
        val summary=plan?.let{runCatching{WidgetSummary.build(it,today)}.getOrNull()}
        val privacy=WidgetPrivacy.read(context)
        manager.updateAppWidget(ids,if(payday)paydayViews(context,summary,today,privacy)else billsViews(context,summary,today,privacy))
    }
    fun billsViews(context:Context,summary:WidgetSummary?,today:LocalDate,privacy:WidgetPrivacy):RemoteViews{
        val v=RemoteViews(context.packageName,R.layout.ledger_upcoming_widget)
        v.setOnClickPendingIntent(R.id.upcoming_title,open(context,today))
        v.setTextViewText(R.id.upcoming_subtitle,when{
            summary==null->"Open Ledger to check your plan"
            summary.upcomingCount==0->"No unpaid bills in the next 14 days"
            else->"Next 14 days · ${summary.upcomingCount} unpaid"
        })
        for(i in rows.indices){
            val e=summary?.upcoming?.getOrNull(i)
            v.setViewVisibility(rows[i],if(e==null)android.view.View.GONE else android.view.View.VISIBLE)
            v.setTextViewText(dates[i],e?.let{label(it.date,today)}?:"")
            v.setTextViewText(names[i],if(e==null)"" else if(privacy.names)e.entry.name else "Bill due")
            v.setTextViewText(amounts[i],if(e!=null&&privacy.amounts)money(e.cents)+(if(e.estimated)" est." else "") else "")
            v.setViewVisibility(amounts[i],if(e!=null&&privacy.amounts)android.view.View.VISIBLE else android.view.View.GONE)
            v.setOnClickPendingIntent(rows[i],e?.let{open(context,it.date)})
        }
        return v
    }
    fun paydayViews(context:Context,summary:WidgetSummary?,today:LocalDate,privacy:WidgetPrivacy):RemoteViews{
        val v=RemoteViews(context.packageName,R.layout.ledger_payday_widget)
        val next=summary?.nextPayday
        v.setOnClickPendingIntent(R.id.payday_root,open(context,next?:today))
        v.setTextViewText(R.id.payday_date,when{
            summary==null->"Open Ledger"
            next==null->"No payday scheduled"
            else->label(next,today)
        })
        v.setTextViewText(R.id.payday_countdown,when{
            summary==null->"Plan unavailable"
            next==null->"Within the next 31 days"
            next==today->"Expected today · not confirmed"
            else->"${ChronoUnit.DAYS.between(today,next)} day(s) until expected income"
        })
        v.setTextViewText(R.id.payday_projection,when{
            next==null||summary==null->""
            else->"${summary.billsThroughPayday} unpaid bill(s) through payday"
        })
        val projection=summary?.projectedBeforePayday
        v.setTextViewText(R.id.payday_amount,when{
            next==null||!privacy.amounts->""
            projection==null->"Projection unavailable"
            else->"Projected before pay: "+money(projection)
        })
        v.setTextColor(R.id.payday_amount,if(projection!=null&&projection<0)0xffffcbab.toInt() else 0xffb7efc8.toInt())
        v.setViewVisibility(R.id.payday_amount,if(next!=null&&privacy.amounts)android.view.View.VISIBLE else android.view.View.GONE)
        return v
    }
}

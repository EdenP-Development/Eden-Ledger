package com.edenpractical.ledger

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.widget.RemoteViews
import com.edenpractical.ledger.core.Ledger
import com.edenpractical.ledger.core.Ledger.*
import com.edenpractical.ledger.core.ReadStatus
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

/** Read-only, dates/status only. No names, balances or amounts sent to the launcher. */
class LedgerCalendarWidget : AppWidgetProvider(){
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray){
        val pending=goAsync()
        val app=context.applicationContext
        worker.execute{
            try{
                val read=planStore(app.filesDir).read()
                render(app,manager,ids,if(read.status==ReadStatus.OK||read.status==ReadStatus.EMPTY)read.value else null)
            }catch(_:Exception){
                runCatching{render(app,manager,ids,null)}
            }finally{pending.finish()}
        }
    }
    companion object{
        private val worker=Executors.newSingleThreadExecutor()
        private val cells=intArrayOf(
        R.id.calendar_day_0,
        R.id.calendar_day_1,
        R.id.calendar_day_2,
        R.id.calendar_day_3,
        R.id.calendar_day_4,
        R.id.calendar_day_5,
        R.id.calendar_day_6,
        R.id.calendar_day_7,
        R.id.calendar_day_8,
        R.id.calendar_day_9,
        R.id.calendar_day_10,
        R.id.calendar_day_11,
        R.id.calendar_day_12,
        R.id.calendar_day_13,
        R.id.calendar_day_14,
        R.id.calendar_day_15,
        R.id.calendar_day_16,
        R.id.calendar_day_17,
        R.id.calendar_day_18,
        R.id.calendar_day_19,
        R.id.calendar_day_20,
        R.id.calendar_day_21,
        R.id.calendar_day_22,
        R.id.calendar_day_23,
        R.id.calendar_day_24,
        R.id.calendar_day_25,
        R.id.calendar_day_26,
        R.id.calendar_day_27,
        R.id.calendar_day_28,
        R.id.calendar_day_29,
        R.id.calendar_day_30,
        R.id.calendar_day_31,
        R.id.calendar_day_32,
        R.id.calendar_day_33,
        R.id.calendar_day_34,
        R.id.calendar_day_35,
        R.id.calendar_day_36,
        R.id.calendar_day_37,
        R.id.calendar_day_38,
        R.id.calendar_day_39,
        R.id.calendar_day_40,
        R.id.calendar_day_41)
        internal fun refresh(context:Context,plan:Plan?){
            val manager=AppWidgetManager.getInstance(context)
            val ids=manager.getAppWidgetIds(ComponentName(context,LedgerCalendarWidget::class.java))
            if(ids.isNotEmpty())render(context,manager,ids,plan)
        }
        private fun render(context:Context,manager:AppWidgetManager,ids:IntArray,plan:Plan?){
            val views=calendarViews(context,plan,LocalDate.now().coerceIn(Ledger.MIN_DATE,Ledger.MAX_DATE))
            manager.updateAppWidget(ids,views)
        }
        internal fun dayIntent(context:Context,date:LocalDate):Intent=
            Intent(context,MainActivity::class.java).apply{
                action=Intent.ACTION_VIEW
                data=Uri.parse("edenledger://calendar/"+date)
                flags=Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
        private fun openDay(context:Context,date:LocalDate)=PendingIntent.getActivity(
            context,0,dayIntent(context,date),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        internal fun calendarViews(context:Context,plan:Plan?,today:LocalDate):RemoteViews{
            val month=YearMonth.from(today)
            val view=RemoteViews(context.packageName,R.layout.ledger_calendar_widget)
            view.setTextViewText(R.id.calendar_title,month.format(DateTimeFormatter.ofPattern("MMMM yyyy",Locale.US)))
            view.setTextViewText(R.id.calendar_legend,if(plan==null)"Open Ledger to check your plan" else "P Pay · B Bill · ✓ Paid · O Official")
            view.setOnClickPendingIntent(R.id.calendar_title,openDay(context,today))
            val events=if(plan==null)emptyMap() else Ledger.events(plan,month.atDay(1),month.atEndOfMonth()).groupBy{it.date}
            val official=if(plan==null)emptyMap() else Ledger.officialPaydays(plan,month)
            val start=month.atDay(1).dayOfWeek.value%7
            for(i in cells.indices){
                val day=i-start+1
                val id=cells[i]
                if(day !in 1..month.lengthOfMonth()){
                    view.setTextViewText(id,"")
                    view.setContentDescription(id,"Outside month")
                    view.setInt(id,"setBackgroundColor",Color.TRANSPARENT)
                    view.setOnClickPendingIntent(id,null)
                    continue
                }
                val date=month.atDay(day)
                val lines=events[date].orEmpty()
                val income=lines.count{it.entry.direction==Direction.INCOME}
                val bills=lines.filter{it.entry.direction==Direction.EXPENSE}
                val unpaid=bills.count{!it.settled}
                val officialCount=official[date]?:0
                val mark=buildList{
                    if(income>0)add("P")
                    if(bills.isNotEmpty())add(if(unpaid==0)"✓" else "B")
                    if(officialCount>0)add("O")
                }.joinToString(" ")
                view.setTextViewText(id,day.toString()+(if(mark.isBlank())"" else "\n"+mark))
                view.setTextColor(id,when{
                    date==today->Color.WHITE
                    income>0->0xffb7efc8.toInt()
                    unpaid>0->0xffffcbab.toInt()
                    else->0xfff1f6f2.toInt()
                })
                view.setInt(id,"setBackgroundColor",when{
                    date==today->0xff3b6657.toInt()
                    income>0&&unpaid>0->0xff405345.toInt()
                    income>0->0xff234b38.toInt()
                    unpaid>0->0xff50372e.toInt()
                    else->Color.TRANSPARENT
                })
                view.setContentDescription(id,"$date, $income income events, $unpaid unpaid bill events, ${bills.size-unpaid} paid bill events, $officialCount official paydays")
                view.setOnClickPendingIntent(id,openDay(context,date))
            }
            return view
        }
    }
}

package com.edenpractical.ledger

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews

internal enum class QuickAction(val route:String){EXPENSE("expense"),BILL("bill"),INCOME("income")}

/** Launcher buttons open an explicit, editable form. No transaction is saved by the widget. */
class LedgerQuickActionsWidget:AppWidgetProvider(){
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray){
        manager.updateAppWidget(ids,views(context))
    }
    companion object{
        internal fun actionIntent(context:Context,action:QuickAction):Intent=
            Intent(context,MainActivity::class.java).apply{
                this.action=Intent.ACTION_VIEW
                data=Uri.parse("edenledger://quick/"+action.route)
                flags=Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
        internal fun views(context:Context):RemoteViews{
            val v=RemoteViews(context.packageName,R.layout.ledger_quick_actions_widget)
            for((id,action) in listOf(R.id.quick_expense to QuickAction.EXPENSE,R.id.quick_bill to QuickAction.BILL,R.id.quick_income to QuickAction.INCOME)){
                v.setOnClickPendingIntent(id,PendingIntent.getActivity(context,0,actionIntent(context,action),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            return v
        }
    }
}

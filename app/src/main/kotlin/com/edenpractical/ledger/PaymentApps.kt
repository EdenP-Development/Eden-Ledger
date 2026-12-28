package com.edenpractical.ledger

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.edenpractical.ledger.core.Ledger
import java.util.Locale

internal data class LaunchableApp(val packageName:String,val label:String)

/** Only visible launcher activities; no broad installed-app inventory permission, network or background scan. */
internal fun paymentApps(context:Context):List<LaunchableApp>{
    val pm=context.packageManager
    return try{
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
            .mapNotNull{activity->
                val pkg=activity.activityInfo.packageName
                if(pkg==context.packageName || runCatching{Ledger.paymentApp(pkg)}.getOrNull()==null)null
                else LaunchableApp(pkg,activity.loadLabel(pm).toString().ifBlank{pkg})
            }.distinctBy{it.packageName}.sortedWith(compareBy({it.label.lowercase(Locale.ROOT)},{it.packageName}))
    }catch(_:Exception){emptyList()}
}

internal fun paymentAppName(context:Context,pkg:String):String =
    try{val pm=context.packageManager;pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString().ifBlank{pkg}}
    catch(_:Exception){pkg}

internal fun paymentAppDescription(context:Context,pkg:String):String{
    val label=paymentAppName(context,pkg)
    return if(label==pkg)pkg else "$label · $pkg"
}

internal fun launchPaymentApp(context:Context,pkg:String):Boolean{
    return try{
        val safe=Ledger.paymentApp(pkg) ?: return false
        if(safe==context.packageName)return false
        val intent=context.packageManager.getLaunchIntentForPackage(safe) ?: return false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }catch(_:Exception){false}
}

@Composable internal fun PaymentAppPicker(close:()->Unit,select:(String)->Unit){
    val context=LocalContext.current
    val apps=remember(context){paymentApps(context)}
    var query by remember{mutableStateOf("")}
    val filtered=remember(apps,query){apps.filter{it.label.contains(query,true)||it.packageName.contains(query,true)}}
    AlertDialog(onDismissRequest=close,title={Text("Choose payment app")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(query,{query=it},label={Text("Find installed app")},singleLine=true,modifier=Modifier.fillMaxWidth())
            if(filtered.isEmpty())Text(if(apps.isEmpty())"No launchable apps available. You can save a website instead." else "No matching apps.")
            else LazyColumn(Modifier.heightIn(max=280.dp)){
                items(filtered,key={it.packageName}){app->
                    Column(Modifier.fillMaxWidth().clickable{select(app.packageName)}.padding(vertical=10.dp)){
                        Text(app.label,style=MaterialTheme.typography.bodyLarge)
                        Text(app.packageName,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider()
                }
            }
        }
    },confirmButton={TextButton(onClick=close){Text("Close app picker")}})
}

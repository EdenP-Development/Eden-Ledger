package com.edenpractical.ledger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.edenpractical.ledger.core.*
import com.edenpractical.ledger.core.Ledger.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

private object StorageQueue { val worker = Executors.newSingleThreadExecutor() }
private val dateFormat = DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
private fun money(cents: Long?): String = if(cents==null) "Not set" else
    java.text.NumberFormat.getCurrencyInstance(Locale.US).format(BigDecimal.valueOf(cents,2))
private fun parseCents(text: String, allowNegative: Boolean): Long {
    require(text.trim().matches(Regex(if(allowNegative) "-?\\d{1,8}(\\.\\d{1,2})?" else "\\d{1,8}(\\.\\d{1,2})?")))
    val n=BigDecimal(text.trim()).movePointRight(2).longValueExact()
    require(n in (if(allowNegative) -Ledger.MAX_CENTS else 1L)..Ledger.MAX_CENTS)
    return n
}
private fun amountText(cents: Long?) = cents?.let { BigDecimal.valueOf(it,2).toPlainString() } ?: ""
private fun Repeat.label() = name.lowercase().replaceFirstChar { it.uppercase() }

class MainActivity : ComponentActivity() {
    private var plan by mutableStateOf<Plan?>(null)
    private var busy by mutableStateOf(true)
    private var writable by mutableStateOf(false)
    private var status by mutableStateOf("Loading local plan…")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val directory = filesDir
        StorageQueue.worker.execute {
            val read = planStore(directory).read()
            runOnUiThread {
                if(!isDestroyed) {
                    writable = read.status == ReadStatus.OK || read.status == ReadStatus.EMPTY
                    plan = if(writable) read.value else null
                    busy = false
                    status = if(writable) "Stored on this device" else "Record could not be read. Existing data was not reset."
                }
            }
        }
        setContent {
            MaterialTheme(colorScheme=lightColorScheme(primary=Color(0xFF23684F),secondary=Color(0xFF48665C))) {
                Scaffold { padding ->
                    val data=plan
                    if(data==null) Column(Modifier.padding(padding).padding(20.dp)) { Text(status) }
                    else LedgerScreen(data, busy || !writable, status, Modifier.padding(padding), ::save)
                }
            }
        }
    }
    private fun save(next: Plan) {
        if(busy || !writable) return
        busy=true; status="Saving…"
        val directory=filesDir
        StorageQueue.worker.execute {
            val store=planStore(directory)
            val result=store.write(next)
            val read=store.read()
            runOnUiThread {
                if(!isDestroyed) {
                    busy=false
                    writable=read.status==ReadStatus.OK || read.status==ReadStatus.EMPTY
                    if(writable) plan=read.value
                    else plan=null
                    status=if(result==WriteStatus.OK && read.status==ReadStatus.OK) "Saved on this device"
                    else "Save not confirmed. Check your plan before trying again."
                }
            }
        }
    }
}

@Composable
private fun LedgerScreen(plan: Plan, busy: Boolean, status: String, modifier: Modifier, save: (Plan)->Unit) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    var add by remember { mutableStateOf<Direction?>(null) }
    var edit by remember { mutableStateOf<Entry?>(null) }
    var opening by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<Entry?>(null) }
    val forecast=remember(plan,month){ Ledger.forecast(plan,month) }
    val warningColor=MaterialTheme.colorScheme.error
    LazyColumn(modifier.fillMaxSize().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp),
        contentPadding=PaddingValues(vertical=16.dp)) {
        item {
            Text("Eden Ledger",style=MaterialTheme.typography.headlineMedium)
            Text("Disposable QA • synthetic data only",style=MaterialTheme.typography.labelMedium)
            Text(status,style=MaterialTheme.typography.bodySmall)
        }
        item {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                OutlinedButton(onClick={month=month.minusMonths(1)},enabled=month.year>2000||month.monthValue>1){Text("Previous")}
                Text(month.format(monthFormat),style=MaterialTheme.typography.titleMedium,modifier=Modifier.padding(top=12.dp))
                OutlinedButton(onClick={month=month.plusMonths(1)},enabled=month.year<2100||month.monthValue<12){Text("Next")}
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text("Monthly forecast",style=MaterialTheme.typography.titleMedium)
                    Summary("Expected income",money(forecast.income))
                    Summary("Planned expenses",money(forecast.expenses))
                    Summary("Monthly difference",money(forecast.income-forecast.expenses))
                    HorizontalDivider()
                    Summary("Opening balance",money(forecast.opening))
                    Summary("Projected closing",money(forecast.closing))
                    Summary("Lowest projected",money(forecast.lowest))
                    forecast.firstShortfall?.let { Text("Possible shortfall "+it.format(dateFormat),color=warningColor) }
                    if(plan.openingCents==null) Text("Set an opening balance to calculate available money.")
                    else if(month==YearMonth.from(plan.openingDate)&&plan.openingDate.dayOfMonth!=1)
                        Text("Balance forecast begins "+plan.openingDate.format(dateFormat)+"; earlier entries count in monthly totals only.")
                    Text("Bills are counted before income on the same day. Forecasts are not confirmed bank balances.",style=MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick={opening=true},enabled=!busy){Text("Set opening balance")}
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Button(onClick={add=Direction.INCOME},enabled=!busy,modifier=Modifier.weight(1f)){Text("+ Income")}
                Button(onClick={add=Direction.EXPENSE},enabled=!busy,modifier=Modifier.weight(1f)){Text("+ Bill")}
            }
        }
        item { Text("Timeline",style=MaterialTheme.typography.titleLarge) }
        if(forecast.lines.isEmpty()) item { Text("Nothing scheduled for this month.") }
        items(forecast.lines,key={it.event.entry.id+":"+it.event.date}) { line ->
            val e=line.event.entry
            val color=if(e.direction==Direction.INCOME) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            Card(Modifier.fillMaxWidth().clickable(enabled=!busy){edit=e}){
                Row(Modifier.padding(14.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Column(Modifier.weight(1f)){
                        Text(line.event.date.format(dateFormat),style=MaterialTheme.typography.labelMedium)
                        Text(e.name,style=MaterialTheme.typography.titleMedium)
                        Text(e.repeat.label()+(if(e.estimated)" · Estimated" else " · Planned"),style=MaterialTheme.typography.bodySmall)
                    }
                    Column {
                        Text((if(e.direction==Direction.INCOME) "+" else "−")+money(e.cents),color=color)
                        Text("After: "+money(line.balance),style=MaterialTheme.typography.bodySmall,
                            color=if((line.balance ?: 0L)<0) warningColor else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item { HorizontalDivider();Text("Manage scheduled entries",style=MaterialTheme.typography.titleMedium) }
        items(plan.entries,key={"template:"+it.id}){e->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                Column(Modifier.weight(1f).padding(vertical=8.dp)){
                    Text(e.name);Text(e.date.toString()+" · "+e.repeat.label(),style=MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick={edit=e},enabled=!busy){Text("Edit")}
                TextButton(onClick={delete=e},enabled=!busy){Text("Delete")}
            }
        }
    }
    val kind=add
    val old=edit
    if(kind!=null||old!=null) EntryDialog(old,kind ?: old!!.direction,month.atDay(1),{add=null;edit=null}){e->
        save(Plan(plan.openingDate,plan.openingCents,plan.entries.filterNot{it.id==e.id}+e))
        add=null;edit=null
    }
    if(opening) OpeningDialog(plan,{opening=false}){d,c->
        save(Plan(d,c,plan.entries));opening=false
    }
    delete?.let { target ->
        AlertDialog(onDismissRequest={delete=null},title={Text("Delete scheduled entry?")},
            text={Text("This removes the entire schedule and its projected occurrences. No payment history has been implemented yet.")},
            confirmButton={TextButton(onClick={save(Plan(plan.openingDate,plan.openingCents,plan.entries.filterNot{it.id==target.id}));delete=null}){Text("Delete")}},
            dismissButton={TextButton(onClick={delete=null}){Text("Cancel")}})
    }
}
@Composable private fun Summary(label:String,value:String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(label,Modifier.weight(1f));Text(value)}
}
@Composable private fun EntryDialog(old:Entry?,direction:Direction,defaultDate:LocalDate,close:()->Unit,submit:(Entry)->Unit){
    var name by remember{mutableStateOf(old?.name ?: "")}
    var amount by remember{mutableStateOf(amountText(old?.cents))}
    var date by remember{mutableStateOf((old?.date ?: defaultDate).toString())}
    var repeat by remember{mutableStateOf(old?.repeat ?: Repeat.ONCE)}
    var estimated by remember{mutableStateOf(old?.estimated ?: true)}
    var menu by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=close,title={Text(if(old!=null)"Edit schedule" else if(direction==Direction.INCOME)"Add income" else "Add bill")},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(old!=null && old.repeat!=Repeat.ONCE) Text("Editing changes the entire projected schedule.")
                OutlinedTextField(name,{name=it},label={Text("Name")},singleLine=true)
                OutlinedTextField(amount,{amount=it},label={Text("Amount ($)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                OutlinedTextField(date,{date=it},label={Text("Date (YYYY-MM-DD)")},singleLine=true)
                Box {
                    OutlinedButton(onClick={menu=true}){Text("Repeats: "+repeat.label())}
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                        Repeat.values().forEach { v->DropdownMenuItem(text={Text(v.label())},onClick={repeat=v;menu=false}) }
                    }
                }
                Row { Checkbox(checked=estimated,onCheckedChange={estimated=it});Text("Estimated amount",Modifier.padding(top=12.dp)) }
                if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
            }
        },
        confirmButton={TextButton(onClick={
            try{submit(Entry(old?.id ?: UUID.randomUUID().toString(),name,LocalDate.parse(date),parseCents(amount,false),direction,repeat,estimated))}
            catch(_:Exception){error="Enter a valid name, date and positive amount (max $10,000,000)."}
        }){Text("Save")}},
        dismissButton={TextButton(onClick=close){Text("Cancel")}})
}

@Composable private fun OpeningDialog(plan:Plan,close:()->Unit,submit:(LocalDate,Long?)->Unit){
    var amount by remember{mutableStateOf(amountText(plan.openingCents))}
    var date by remember{mutableStateOf(plan.openingDate.toString())}
    var error by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=close,title={Text("Opening balance")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Money available immediately before transactions on this date. Leave amount blank if unknown.")
            OutlinedTextField(date,{date=it},label={Text("Date (YYYY-MM-DD)")},singleLine=true)
            OutlinedTextField(amount,{amount=it},label={Text("Balance ($)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
            if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton(onClick={
        try{val d=LocalDate.parse(date);require(Ledger.validDate(d));submit(d,if(amount.isBlank())null else parseCents(amount,true))}
        catch(_:Exception){error="Enter a valid date and balance."}
    }){Text("Save")}},dismissButton={TextButton(onClick=close){Text("Cancel")}})
}

package com.edenpractical.ledger

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

private data class CalendarRequest(val date:LocalDate,val sequence:Int)
private data class QuickRequest(val action:QuickAction,val sequence:Int)
class MainActivity : ComponentActivity() {
    private var calendarRequest by mutableStateOf<CalendarRequest?>(null)
    private var calendarSequence=0
    private var quickRequest by mutableStateOf<QuickRequest?>(null)
    private var widgetSettings by mutableStateOf<WidgetPrivacy?>(null)
    private fun updateWidgetPrivacy(value:WidgetPrivacy){
        WidgetPrivacy.save(applicationContext,value)
        widgetSettings=null
        StorageQueue.worker.execute{
            val read=planStore(filesDir).read()
            SummaryWidgets.refresh(applicationContext,if(read.status==ReadStatus.OK||read.status==ReadStatus.EMPTY)read.value else null)
        }
    }
    private fun readWidgetIntent(intent:Intent?,warm:Boolean=false){
        val uri=intent?.data ?: return
        if(uri.scheme!="edenledger"||uri.pathSegments.size!=1)return
        if(uri.host=="quick"){
            val action=QuickAction.values().firstOrNull{it.route==uri.pathSegments.single()} ?: return
            if(warm&&(busy||!writable||widgetSettings!=null||notice!=null||backupMenu||restoreReview!=null||reportMonth!=null||reportPreview!=null||importReview!=null||importError||historyReview!=null)){
                android.widget.Toast.makeText(this,"Finish the current Ledger action, then tap the widget again.",android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            calendarRequest=null
            quickRequest=QuickRequest(action,++calendarSequence)
        }else if(uri.host=="calendar"){
            val date=runCatching{LocalDate.parse(uri.pathSegments.single())}.getOrNull() ?: return
            if(Ledger.validDate(date)){quickRequest=null;calendarRequest=CalendarRequest(date,++calendarSequence)}
        }
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent)
        setIntent(intent)
        readWidgetIntent(intent,true)
    }
    private var plan by mutableStateOf<Plan?>(null)
    private var busy by mutableStateOf(true)
    private var writable by mutableStateOf(false)
    private var status by mutableStateOf("Loading local plan…")
    private var importReview by mutableStateOf<ImportPreview?>(null)
    private var importError by mutableStateOf(false)
    private var historyReview by mutableStateOf<HistoryImportPreview?>(null)
    private val chooseHistoryImport=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val current=plan
        if(uri!=null&&current!=null&&writable&&!busy){
            busy=true;status="Reading payment history…"
            StorageQueue.worker.execute{
                val result=runCatching{checkNotNull(contentResolver.openInputStream(uri)).use{previewHistoryImport(readImportText(it),current)}}.getOrNull()
                runOnUiThread{if(!isDestroyed){busy=false;status="Stored on this device";historyReview=result;if(result==null)notice="Could not read historical payment import. Your plan was unchanged."}}
            }
        }
    }
    private var backupMenu by mutableStateOf(false)
    private var restoreReview by mutableStateOf<Plan?>(null)
    private var notice by mutableStateOf<String?>(null)
    private var reportMonth by mutableStateOf<YearMonth?>(null)
    private var reportPreview by mutableStateOf<FinancialReport.Snapshot?>(null)
    private var pendingReport:ReportDocument?=null
    private val createReportJson=registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->writeReport(uri,ReportFormat.JSON)}
    private val createReportText=registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")){uri->writeReport(uri,ReportFormat.TEXT)}
    private fun prepareReport(data:Plan,first:YearMonth,last:YearMonth,details:Boolean,debt:Boolean,debtDetails:Boolean){
        if(busy||!writable)return
        busy=true;status="Preparing report…"
        StorageQueue.worker.execute{
            val result=runCatching{FinancialReport.build(data,first,last,LocalDate.now(),details,debt,debtDetails)}.getOrNull()
            runOnUiThread{if(!isDestroyed){
                busy=false;status="Stored on this device"
                reportPreview=result
                if(result==null)notice="Could not prepare report. Try a shorter range."
            }}
        }
    }
    private fun exportReport(snapshot:FinancialReport.Snapshot,format:ReportFormat){
        if(busy||!writable)return
        busy=true;status="Preparing export…"
        StorageQueue.worker.execute{
            val document=runCatching{ReportCodec.document(snapshot,format)}.getOrNull()
            runOnUiThread{if(!isDestroyed){
                busy=false;status="Stored on this device"
                if(document==null)notice="Report could not be generated. Try fewer months or omit bill details."
                else{
                    pendingReport=document
                    try{if(format==ReportFormat.JSON)createReportJson.launch(document.filename)else createReportText.launch(document.filename)}
                    catch(_:Exception){pendingReport=null;notice="Could not open the file picker."}
                }
            }}
        }
    }
    private fun writeReport(uri:Uri?,format:ReportFormat){
        val document=pendingReport;pendingReport=null
        if(uri==null)return
        if(document==null||document.format!=format||busy){notice="Report export was not completed. Your plan was unchanged.";return}
        busy=true;status="Saving report…"
        StorageQueue.worker.execute{
            val ok=try{
                val bytes=document.content.toByteArray(Charsets.UTF_8)
                checkNotNull(contentResolver.openOutputStream(uri,"wt")).use{it.write(bytes)}
                val read=checkNotNull(contentResolver.openInputStream(uri)).use{readImportText(it,MAX_REPORT_BYTES)}
                read==document.content
            }catch(_:Exception){false}
            runOnUiThread{if(!isDestroyed){
                busy=false;status="Stored on this device"
                reportPreview=null
                notice=if(ok)"Report saved and verified. Review the file before sharing." else "Report could not be verified. The file may be incomplete. Your plan was unchanged."
            }}
        }
    }
    private val createBackup=registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")){ uri ->
        val current=plan
        if(uri!=null && current!=null && writable && !busy){
            busy=true;status="Exporting backup…"
            StorageQueue.worker.execute {
                val ok=try {
                    val text=BackupCodec.encode(current)
                    checkNotNull(contentResolver.openOutputStream(uri,"wt")).use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    }
                    val restored=checkNotNull(contentResolver.openInputStream(uri)).use{BackupCodec.read(it)}
                    PlanCodec.encode(restored)==PlanCodec.encode(current)
                }catch(_:Exception){false}
                runOnUiThread {
                    if(!isDestroyed){
                        busy=false;status="Stored on this device"
                        notice=if(ok)"Backup saved and read back successfully. Keep the file somewhere private."
                            else "Backup could not be verified. The file might be incomplete; retry with a new file. Your plan was unchanged."
                    }
                }
            }
        }
    }
    private val chooseRestore=registerForActivityResult(ActivityResultContracts.OpenDocument()){ uri ->
        if(uri!=null && plan!=null && writable && !busy){
            reviewBackup { checkNotNull(contentResolver.openInputStream(uri)).use{BackupCodec.read(it)} }
        }
    }
    private fun reviewBackup(read: ()->Plan?) {
        if(busy || !writable) return
        busy=true;status="Checking backup…"
        StorageQueue.worker.execute {
            val result=try{read()}catch(_:Exception){null}
            runOnUiThread {
                if(!isDestroyed){
                    busy=false;status="Stored on this device"
                    restoreReview=result
                    if(result==null)notice="No valid backup found. Your current plan was unchanged."
                }
            }
        }
    }
    private val chooseImport=registerForActivityResult(ActivityResultContracts.OpenDocument()){ uri ->
        val current=plan
        if(uri!=null && current!=null && writable && !busy){
            busy=true;status="Reading import…"
            StorageQueue.worker.execute {
                val result=try {
                    val text=checkNotNull(contentResolver.openInputStream(uri)).use { readImportText(it) }
                    previewImport(text,current)
                }catch(_:Exception){null}
                runOnUiThread {
                    if(!isDestroyed){
                        busy=false
                        status="Stored on this device"
                        importReview=result
                        importError=result==null
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if(savedInstanceState==null||intent?.data?.host=="calendar")readWidgetIntent(intent)
        val directory = filesDir
        StorageQueue.worker.execute {
            val read = planStore(directory).read()
            runCatching{LedgerCalendarWidget.refresh(applicationContext,if(read.status==ReadStatus.OK||read.status==ReadStatus.EMPTY)read.value else null)}
            runCatching{SummaryWidgets.refresh(applicationContext,if(read.status==ReadStatus.OK||read.status==ReadStatus.EMPTY)read.value else null)}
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
            val theme = if(isSystemInDarkTheme()) darkColorScheme(primary=Color(0xFF9BD5B9),secondary=Color(0xFFB4CCC1),tertiary=Color(0xFFE6BE87),primaryContainer=Color(0xFF174E3C),onPrimaryContainer=Color(0xFFD2F4E2)) else lightColorScheme(primary=Color(0xFF23684F),secondary=Color(0xFF48665C),tertiary=Color(0xFF9A611F),primaryContainer=Color(0xFFE0F2E8),onPrimaryContainer=Color(0xFF15392A),surface=Color(0xFFF9FBF8),background=Color(0xFFF9FBF8))
            MaterialTheme(colorScheme=theme) {
                Scaffold { padding ->
                    val data=plan
                    if(data==null) Column(Modifier.padding(padding).padding(20.dp)) { Text(status) }
                    else {
                        LedgerScreen(data, busy || !writable, status, Modifier.padding(padding), {save(it)},
                            {chooseImport.launch(arrayOf("application/json","text/plain","application/octet-stream"))},
                            {backupMenu=true}, {selectedMonth->reportMonth=selectedMonth}, {chooseHistoryImport.launch(arrayOf("application/json","text/plain","application/octet-stream"))},calendarRequest,quickRequest,{widgetSettings=WidgetPrivacy.read(applicationContext)})
                        widgetSettings?.let{value->WidgetOptionsDialog(value,{widgetSettings=null},{updateWidgetPrivacy(it)})}
                        reportMonth?.let{initial->ReportOptionsDialog(initial,{reportMonth=null}){first,last,details,debt,debtDetails->reportMonth=null;prepareReport(data,first,last,details,debt,debtDetails)}}
                        reportPreview?.let{snapshot->ReportPreviewDialog(snapshot,busy,{reportPreview=null}){format->exportReport(snapshot,format)}}
                        if(backupMenu) BackupMenu({backupMenu=false},
                            {backupMenu=false;createBackup.launch("Eden-Ledger-"+LocalDate.now()+".json")},
                            {backupMenu=false;chooseRestore.launch(arrayOf("application/json","text/plain","application/octet-stream"))},
                            {backupMenu=false;reviewBackup { previousPlan(filesDir).let { if(it.status==ReadStatus.OK)it.value else null } }})
                        restoreReview?.let { restored ->
                            RestoreDialog(data,restored,{restoreReview=null}){
                                restoreReview=null;save(restored,true)
                            }
                        }
                        notice?.let { message ->
                            AlertDialog(onDismissRequest={notice=null},title={Text("Eden Ledger")},
                                text={Text(message)},confirmButton={TextButton(onClick={notice=null}){Text("OK")}})
                        }
                        historyReview?.let{review->HistoryImportDialog(review,{historyReview=null}){payments->
                            historyReview=null
                            val next=runCatching{Plan(data.openingDate,data.openingCents,data.entries,data.adjustments,data.history+payments,data.debts)}.getOrNull()
                            if(next!=null)save(next)else notice="Historical payments conflict with the current plan. Nothing was changed."
                        }}
                        importReview?.let { review ->
                            ImportReviewDialog(review,{importReview=null}){ entries ->
                                importReview=null
                                save(Plan(data.openingDate,data.openingCents,data.entries+entries,data.adjustments,data.history,data.debts))
                            }
                        }
                        if(importError) AlertDialog(onDismissRequest={importError=false},
                            title={Text("Cannot read import")},
                            text={Text("Choose a valid Eden Ledger import JSON file, up to 512 KB. No entries were changed.")},
                            confirmButton={TextButton(onClick={importError=false}){Text("OK")}})
                    }
                }
            }
        }
    }
    private fun save(next: Plan, restoring:Boolean=false) {
        if(busy || !writable) return
        busy=true; status=if(restoring)"Restoring…" else "Saving…"
        val directory=filesDir
        StorageQueue.worker.execute {
            val store=planStore(directory)
            val result=if(restoring)restorePlan(directory,next) else store.write(next)
            val read=store.read()
            runCatching{LedgerCalendarWidget.refresh(applicationContext,if(read.status==ReadStatus.OK||read.status==ReadStatus.EMPTY)read.value else null)}
            runCatching{SummaryWidgets.refresh(applicationContext,if(read.status==ReadStatus.OK||read.status==ReadStatus.EMPTY)read.value else null)}
            runOnUiThread {
                if(!isDestroyed) {
                    busy=false
                    writable=read.status==ReadStatus.OK || read.status==ReadStatus.EMPTY
                    if(writable) plan=read.value
                    else plan=null
                    status=if(result==WriteStatus.OK && read.status==ReadStatus.OK) "Saved on this device"
                    else "Save not confirmed. Check your plan before trying again."
                    if(restoring) notice=if(result==WriteStatus.OK && read.status==ReadStatus.OK && PlanCodec.encode(read.value)==PlanCodec.encode(next))
                        "Plan restored. The previous plan is retained under Backups until your next restore."
                        else "Restore not confirmed. Check your current plan. No restore is allowed unless a readable previous plan was saved first."
                }
            }
        }
    }
}

@Composable
private fun LedgerScreen(plan: Plan, busy: Boolean, status: String, modifier: Modifier, save: (Plan)->Unit, openImport: ()->Unit, openBackups: ()->Unit, openReport: (YearMonth)->Unit, openHistoryImport:()->Unit,calendarRequest:CalendarRequest?,quickRequest:QuickRequest?,openWidgets:()->Unit) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    var add by remember { mutableStateOf<Direction?>(null) }
    var quickExpense by remember { mutableStateOf(false) }
    val context=LocalContext.current
    var edit by remember { mutableStateOf<Entry?>(null) }
    var occurrence by remember { mutableStateOf<Event?>(null) }
    var opening by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<Entry?>(null) }
    var history by remember { mutableStateOf<Entry?>(null) }
    var manageHistory by remember { mutableStateOf<Entry?>(null) }
    var schedules by remember { mutableStateOf(false) }
    var debtsScreen by remember { mutableStateOf(false) }
    var compareDebt by remember{mutableStateOf(false)}
    var addDebt by remember{mutableStateOf(false)}
    var editDebt by remember{mutableStateOf<Debt?>(null)}
    var deleteDebt by remember{mutableStateOf<Debt?>(null)}
    var details by remember { mutableStateOf(false) }
    var viewMode by remember { mutableStateOf("List") }
    var viewMenu by remember { mutableStateOf(false) }
    var selectedDay by remember { mutableStateOf(LocalDate.now()) }
    fun switchMonth(target:YearMonth){month=target;selectedDay=if(target==YearMonth.now())LocalDate.now() else target.atDay(1)}
    LaunchedEffect(calendarRequest){
        calendarRequest?.let{request->month=YearMonth.from(request.date);selectedDay=request.date;viewMode="Calendar";schedules=false;debtsScreen=false}
    }
    LaunchedEffect(quickRequest){
        quickRequest?.let{request->
            if(add!=null||edit!=null||occurrence!=null||opening||delete!=null||history!=null||manageHistory!=null||quickExpense||compareDebt||addDebt||editDebt!=null||deleteDebt!=null){
                android.widget.Toast.makeText(context,"Finish the current edit, then tap the widget again.",android.widget.Toast.LENGTH_SHORT).show()
            }else if(!busy){
                switchMonth(YearMonth.now());schedules=false;debtsScreen=false;viewMenu=false
                when(request.action){
                    QuickAction.EXPENSE->quickExpense=true
                    QuickAction.BILL->add=Direction.EXPENSE
                    QuickAction.INCOME->add=Direction.INCOME
                }
            }
        }
    }
    val officialPaydays=remember(plan,month){Ledger.officialPaydays(plan,month)}
    val forecast=remember(plan,month){ Ledger.forecast(plan,month) }
    val colors=MaterialTheme.colorScheme
    val groups=remember(forecast){forecast.lines.groupBy{it.event.date}}
    val dayFormat=remember{DateTimeFormatter.ofPattern("EEE, MMM d",Locale.US)}
    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp).padding(top=10.dp,bottom=4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Eden Ledger",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                Text("QA preview",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
            }
            Text(if(busy || status.contains("not confirmed")) status else "Local plan · Synthetic data only",
                style=MaterialTheme.typography.bodySmall,color=if(status.contains("not confirmed")) colors.error else colors.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                FilterChip(selected=!schedules&&!debtsScreen,onClick={schedules=false;debtsScreen=false},label={Text("Timeline")},modifier=Modifier.weight(1f))
                FilterChip(selected=schedules&&!debtsScreen,onClick={schedules=true;debtsScreen=false},label={Text("Schedules")},modifier=Modifier.weight(1f))
                FilterChip(selected=debtsScreen,onClick={debtsScreen=true;schedules=false},label={Text("Debts")},modifier=Modifier.weight(1f))
            }
        }
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp),
            contentPadding=PaddingValues(top=12.dp,bottom=16.dp)) {
            if(debtsScreen){
                debtItems(plan,busy,{editDebt=it},{deleteDebt=it},{compareDebt=true})
            }else if(!schedules) {
                item {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        TextButton(onClick={switchMonth(month.minusMonths(1))},enabled=month.year>2000||month.monthValue>1,
                            modifier=Modifier.sizeIn(minWidth=48.dp,minHeight=48.dp).semantics{contentDescription="Previous month"}) {
                            Text("‹",style=MaterialTheme.typography.headlineSmall)
                        }
                        Text(month.format(monthFormat),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold,
                            modifier=Modifier.weight(1f),textAlign=TextAlign.Center)
                        TextButton(onClick={switchMonth(month.plusMonths(1))},enabled=month.year<2100||month.monthValue<12,
                            modifier=Modifier.sizeIn(minWidth=48.dp,minHeight=48.dp).semantics{contentDescription="Next month"}) {
                            Text("›",style=MaterialTheme.typography.headlineSmall)
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Box {
                            OutlinedButton(onClick={viewMenu=true}){Text("View: "+viewMode)}
                            DropdownMenu(expanded=viewMenu,onDismissRequest={viewMenu=false}){
                                listOf("List","Calendar","Pay periods","Overview").forEach { mode ->
                                    DropdownMenuItem(text={Text(mode)},onClick={viewMode=mode;viewMenu=false})
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if(viewMode!="Overview")TextButton(onClick={opening=true},enabled=!busy){Text(if(plan.openingCents==null)"Set balance" else "Edit balance")}
                    }
                }
                if(viewMode=="Overview"){
                item {
                    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=colors.primaryContainer,contentColor=colors.onPrimaryContainer),
                        shape=RoundedCornerShape(20.dp)){
                        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            Text("Projected month-end balance",style=MaterialTheme.typography.labelLarge)
                            Text(money(forecast.closing),style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.SemiBold)
                            if(forecast.closing==null) Text("Set an opening balance to start forecasting.",style=MaterialTheme.typography.bodySmall)
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                Column(Modifier.weight(1f)){
                                    Text("Income total",style=MaterialTheme.typography.labelMedium)
                                    Text(money(forecast.income),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                                }
                                Column(Modifier.weight(1f)){
                                    Text("Expense total",style=MaterialTheme.typography.labelMedium)
                                    Text(money(forecast.expenses),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                                }
                            }
                            if(forecast.income>0 || forecast.expenses>0){
                                val total=(forecast.income+forecast.expenses).toDouble()
                                val share=(forecast.income/total).toFloat()
                                Row(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(8.dp)).semantics{
                                    contentDescription="Relative income and expense totals"
                                }){
                                    if(share>0f)Box(Modifier.weight(share).fillMaxHeight().background(colors.primary))
                                    if(share<1f)Box(Modifier.weight(1f-share).fillMaxHeight().background(colors.tertiary))
                                }
                            }
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                Text("Opening: "+money(forecast.opening),style=MaterialTheme.typography.bodySmall,modifier=Modifier.weight(1f))
                                TextButton(onClick={opening=true},enabled=!busy){Text(if(plan.openingCents==null)"Set balance" else "Edit balance")}
                            }
                        }
                    }
                }
                forecast.firstShortfall?.let { date ->
                    item {
                        Card(colors=CardDefaults.cardColors(containerColor=colors.errorContainer,contentColor=colors.onErrorContainer),
                            modifier=Modifier.fillMaxWidth()){
                            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                                Text("Possible shortfall · "+date.format(dateFormat),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold)
                                Text("Lowest projected balance: "+money(forecast.lowest),style=MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Text("Monthly timeline",style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
                        TextButton(onClick={details=!details}){Text(if(details)"Less" else "Details")}
                    }
                    if(details){
                        Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Summary("Monthly difference",money(forecast.income-forecast.expenses))
                            Summary("Lowest projected",money(forecast.lowest))
                            if(month==YearMonth.from(plan.openingDate)&&plan.openingDate.dayOfMonth!=1)
                                Text("Balance forecast begins "+plan.openingDate.format(dateFormat)+". Earlier entries count in monthly totals only.",style=MaterialTheme.typography.bodySmall)
                            Text("Totals combine planned and actual occurrences once. Bills count before income on the same day. Forecasts are not confirmed bank balances.",style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if(groups.isEmpty()) item {
                    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=colors.surfaceVariant)){
                        Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Text("Nothing scheduled yet",style=MaterialTheme.typography.titleMedium)
                            Text("Add a payday or bill below. Recurring schedules will appear automatically.",style=MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                groups.forEach { (day,lines) ->
                    item(key="day:"+day){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Text(day.format(dayFormat),style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                            Text("After day: "+money(lines.last().balance),style=MaterialTheme.typography.labelMedium,
                                color=if((lines.last().balance?:0L)<0)colors.error else colors.onSurfaceVariant)
                        }
                    }
                    items(lines,key={it.event.key()}) { line ->
                        val e=line.event.entry
                        val income=e.direction==Direction.INCOME
                        val color=if(income) colors.primary else colors.onSurface
                        Surface(modifier=Modifier.fillMaxWidth().clickable(enabled=!busy){occurrence=line.event},shape=RoundedCornerShape(14.dp),
                            color=colors.surfaceVariant.copy(alpha=0.55f)){
                            Row(Modifier.padding(12.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
                                Surface(shape=RoundedCornerShape(10.dp),color=if(income)colors.primaryContainer else colors.secondaryContainer){
                                    Box(Modifier.size(38.dp),contentAlignment=Alignment.Center){
                                        Text(if(income)"+" else "−",style=MaterialTheme.typography.titleLarge,color=if(income)colors.onPrimaryContainer else colors.onSecondaryContainer)
                                    }
                                }
                                Column(Modifier.weight(1f)){
                                    Text(e.name,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Medium)
                                    Text(e.repeat.label()+" · "+occurrenceStatus(line.event),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                                }
                                Column(horizontalAlignment=Alignment.End){
                                    Text((if(income)"+" else "−")+money(line.event.cents),style=MaterialTheme.typography.titleMedium,color=color,fontWeight=FontWeight.SemiBold)
                                    if(line.balance!=null)Text("After "+money(line.balance),style=MaterialTheme.typography.labelSmall,
                                        color=if((line.balance?:0L)<0)colors.error else colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                } else if(viewMode=="Pay periods"){
                    item {
                        Text("Funding windows",style=MaterialTheme.typography.titleLarge)
                        Text("Bills on payday count before income. Last window ends at month-end.",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                    }
                    items(Ledger.payPeriods(forecast,month),key={it.start.toString()+":"+it.startsWithPayday}){period->
                        OutlinedCard(Modifier.fillMaxWidth()){
                            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                Text(if(period.startsWithPayday) "Payday · "+period.start.format(dateFormat) else if(period.nextPayday!=null)"Before payday" else "No payday scheduled",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                                Text(period.start.format(dateFormat)+" – "+period.end.format(dateFormat)+(if(period.nextPayday!=null)" · before next income" else " · month-end"),style=MaterialTheme.typography.bodySmall)
                                Summary("Income",money(period.income))
                                Summary("Bills",money(period.expenses))
                                Summary("Window difference",money(period.income-period.expenses))
                                HorizontalDivider()
                                Summary("Opening funds",money(period.opening))
                                Summary("Projected rollover",money(period.closing))
                            }
                        }
                    }
                } else {
                    item {
                        val endBalance=forecast.closing
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Text("Projected month-end",style=MaterialTheme.typography.bodyMedium,modifier=Modifier.weight(1f))
                            Text(money(endBalance),style=MaterialTheme.typography.titleMedium,color=if((endBalance?:0L)<0)colors.error else colors.primary,fontWeight=FontWeight.SemiBold)
                        }
                        forecast.firstShortfall?.let{Text("Possible shortfall "+it.format(dateFormat),color=colors.error,style=MaterialTheme.typography.bodySmall)}
                    }
                    if(viewMode=="Calendar") item {
                        LedgerCalendar(month,selectedDay,groups,officialPaydays){selectedDay=it}
                        Text(selectedDay.format(dayFormat),style=MaterialTheme.typography.titleMedium,modifier=Modifier.padding(top=12.dp))
                        if((officialPaydays[selectedDay]?:0)>0)Text("Official payday · expected deposit may have been earlier",style=MaterialTheme.typography.bodySmall)
                    }
                    val visibleGroups=if(viewMode=="Calendar")groups.filterKeys{it==selectedDay} else groups
                    if(visibleGroups.isEmpty())item{Text(if(viewMode=="Calendar")"Nothing scheduled on this date." else "Nothing scheduled this month.",style=MaterialTheme.typography.bodyMedium)}
                    visibleGroups.forEach{(day,lines)->
                        if(viewMode!="Calendar")item(key="compact-day:"+day){
                            Text(day.format(dayFormat),style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.SemiBold)
                        }
                        items(lines,key={"compact:"+it.event.key()}){line ->
                            val e=line.event.entry
                            val income=e.direction==Direction.INCOME
                            Row(Modifier.fillMaxWidth().clickable(enabled=!busy){occurrence=line.event}.heightIn(min=48.dp).padding(horizontal=4.dp,vertical=8.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                Text(e.name,style=MaterialTheme.typography.bodyLarge,modifier=Modifier.weight(1f))
                                if(line.event.splitRemainder)Text("Remaining",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                                else if(line.event.settled)Text(if(line.event.paymentId!=null)"Payment" else if(income)"Received" else "Paid",style=MaterialTheme.typography.labelSmall,color=colors.primary)
                                else if(line.event.estimated)Text("~",style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
                                Text((if(income)"+" else "−")+money(line.event.cents),style=MaterialTheme.typography.bodyLarge,
                                    fontWeight=FontWeight.SemiBold,color=if(income)colors.primary else colors.onSurface)
                            }
                            HorizontalDivider(color=colors.outlineVariant)
                        }
                    }
                }
            } else {
                item {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Text("Manage schedules",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                        TextButton(onClick=openWidgets){Text("Widgets")}
                    }
                    Text("Edit recurring bills or income in one place. Tap a timeline item to edit just that occurrence.",style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick=openImport,enabled=!busy){Text("Import plan")}
                        OutlinedButton(onClick=openBackups,enabled=!busy){Text("Backups")}
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        OutlinedButton(onClick={openReport(month)},enabled=!busy,modifier=Modifier.weight(1f)){Text("Financial report")}
                        OutlinedButton(onClick=openHistoryImport,enabled=!busy,modifier=Modifier.weight(1f)){Text("Import history")}
                    }
                }
                if(plan.entries.isEmpty()) item {Text("No schedules yet. Add one below.")}
                items(plan.entries.sortedWith(compareBy({it.date},{it.name})),key={"template:"+it.id}){e->
                    OutlinedCard(Modifier.fillMaxWidth()){
                        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                Text(e.name,style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
                                Text((if(e.direction==Direction.INCOME)"+" else "−")+money(e.cents),style=MaterialTheme.typography.titleMedium)
                            }
                            Text(e.date.toString()+" · "+e.repeat.label()+(if(e.estimated)" · Estimate" else ""),style=MaterialTheme.typography.bodySmall)
                            if(e.occurrenceLimit!=null)Text("${e.occurrenceLimit} scheduled payments · Last "+e.finalScheduledDate().format(dateFormat),style=MaterialTheme.typography.bodySmall)
                            if(e.officialPaydayOffset>0)Text("Expected "+e.date.dayOfWeek.name.lowercase()+" · Official "+e.date.plusDays(e.officialPaydayOffset.toLong()).dayOfWeek.name.lowercase(),style=MaterialTheme.typography.bodySmall)
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                                if(e.direction==Direction.EXPENSE)TextButton(onClick={history=e},enabled=!busy,
                                    modifier=Modifier.semantics{contentDescription="History for "+e.name}){Text("History")}
                                TextButton(onClick={edit=e},enabled=!busy){Text("Edit")}
                                TextButton(onClick={delete=e},enabled=!busy){Text("Delete",color=colors.error)}
                            }
                        }
                    }
                }
            }
        }
        Surface(tonalElevation=3.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=10.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                if(debtsScreen){
                    Button(onClick={addDebt=true},enabled=!busy,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("+ Debt")}
                }else{
                OutlinedButton(onClick={add=Direction.INCOME},enabled=!busy,modifier=Modifier.weight(1f).heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=6.dp,vertical=8.dp)){Text("+ Income")}
                Button(onClick={add=Direction.EXPENSE},enabled=!busy,modifier=Modifier.weight(1f).heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=6.dp,vertical=8.dp)){Text("+ Bill")}
                OutlinedButton(onClick={quickExpense=true},enabled=!busy,modifier=Modifier.weight(1f).heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=6.dp,vertical=8.dp)){Text("+ Expense")}
                }
            }
        }
    }
    if(compareDebt)ConsolidationDialog(plan){compareDebt=false}
    if(addDebt||editDebt!=null)DebtDialog(plan,editDebt,busy,{addDebt=false;editDebt=null}){d->
        save(Plan(plan.openingDate,plan.openingCents,plan.entries,plan.adjustments,plan.history,plan.debts.filterNot{it.id==d.id}+d))
        addDebt=false;editDebt=null
    }
    deleteDebt?.let{d->AlertDialog(onDismissRequest={deleteDebt=null},title={Text("Delete debt account?")},text={Text("Removes this balance snapshot. Any linked bill schedule and recorded payments stay unchanged.")},confirmButton={TextButton(enabled=!busy,onClick={
        save(Plan(plan.openingDate,plan.openingCents,plan.entries,plan.adjustments,plan.history,plan.debts.filterNot{it.id==d.id}));deleteDebt=null
    }){Text("Delete debt")}},dismissButton={TextButton(onClick={deleteDebt=null}){Text("Cancel")}})}
    if(quickExpense)QuickExpenseDialog(plan,busy,{quickExpense=false}){updated->save(updated);quickExpense=false}
    val kind=add
    val old=edit
    if(kind!=null||old!=null) EntryDialog(old,kind ?: old!!.direction,if(month==YearMonth.now())LocalDate.now() else month.atDay(1),{add=null;edit=null}){e->
        require(old==null || plan.adjustments.none{it.entryId==old.id} || (old.date==e.date && old.repeat==e.repeat)) { "Reset individual adjustments before changing the schedule date or recurrence." }
        require(plan.adjustments.filter{it.entryId==e.id}.all{Ledger.events(listOf(e),it.originalDate,it.originalDate).isNotEmpty()}){"Reset individual adjustments before removing their scheduled dates."}
        save(Plan(plan.openingDate,plan.openingCents,plan.entries.filterNot{it.id==e.id}+e,plan.adjustments,plan.history,plan.debts))
        add=null;edit=null
    }
    occurrence?.let { event ->
        OccurrenceDialog(event,plan.adjustments.firstOrNull{it.key()==event.occurrenceKey()},{occurrence=null}){ adjustment ->
            val updated=plan.adjustments.filterNot{it.key()==event.occurrenceKey()}+listOfNotNull(adjustment)
            save(Plan(plan.openingDate,plan.openingCents,plan.entries,updated,plan.history,plan.debts))
            occurrence=null
        }
    }
    history?.let { bill -> BillHistoryDialog(plan,bill,minOf(month,YearMonth.now()),{history=null},{manageHistory=bill}) }
    manageHistory?.let{bill->ManageHistoryDialog(plan.history.filter{it.entryId==bill.id},busy,{manageHistory=null}){record->save(Plan(plan.openingDate,plan.openingCents,plan.entries,plan.adjustments,plan.history.filterNot{it.id==record.id},plan.debts))}}
    if(opening) OpeningDialog(plan,{opening=false}){d,c->
        save(Plan(d,c,plan.entries,plan.adjustments,plan.history,plan.debts));opening=false
    }
    delete?.let { target ->
        AlertDialog(onDismissRequest={delete=null},title={Text("Delete scheduled entry?")},
            text={Text("This removes the entire schedule, including adjustments, imported history and paid/received records. Any linked debt account is retained and unlinked.")},
            confirmButton={TextButton(onClick={save(Plan(plan.openingDate,plan.openingCents,plan.entries.filterNot{it.id==target.id},plan.adjustments.filterNot{it.entryId==target.id},plan.history.filterNot{it.entryId==target.id},plan.debts.map{if(it.linkedEntryId==target.id)it.withoutLink() else it}));delete=null}){Text("Delete")}},
            dismissButton={TextButton(onClick={delete=null}){Text("Cancel")}})
    }
}
private fun occurrenceStatus(event:Event)=when {
    event.splitRemainder -> "Remaining"
    event.paymentId!=null -> "Payment recorded"
    event.settled -> if(event.entry.direction==Direction.INCOME)"Received" else "Paid"
    event.estimated -> "Estimate"
    else -> "Confirmed amount"
}

@Composable private fun OccurrenceDialog(event:Event,existing:Adjustment?,close:()->Unit,submit:(Adjustment?)->Unit){
    val income=event.entry.direction==Direction.INCOME
    val context=LocalContext.current
    var amount by remember(event){mutableStateOf(amountText(existing?.cents ?: event.cents))}
    var date by remember(event){mutableStateOf((existing?.date ?: event.date).toString())}
    var estimated by remember(event){mutableStateOf(existing?.estimated ?: event.estimated)}
    var settled by remember(event){mutableStateOf(existing?.settled ?: event.settled)}
    var split by remember(event){mutableStateOf(existing?.payments?.isNotEmpty()==true)}
    var payments by remember(event){mutableStateOf(existing?.payments?.toList() ?: emptyList<Payment>())}
    var paymentAmount by remember(event){mutableStateOf("")}
    var paymentDate by remember(event){mutableStateOf(LocalDate.now().toString())}
    var resetConfirm by remember(event){mutableStateOf(false)}
    var error by remember(event){mutableStateOf("")}
    val paid=payments.sumOf{it.cents}
    val total=runCatching{parseCents(amount,false)}.getOrNull()
    AlertDialog(onDismissRequest=close,title={Text(event.entry.name)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("This occurrence only · Originally "+event.originalDate.format(dateFormat),style=MaterialTheme.typography.bodySmall)
            if(event.entry.officialPaydayOffset>0)Text("Official payday: "+event.originalDate.plusDays(event.entry.officialPaydayOffset.toLong()).format(dateFormat)+" · adjust deposit date if needed",style=MaterialTheme.typography.bodySmall)
            if(event.entry.repeat!=Repeat.ONCE)Text("Other recurring dates and amounts stay unchanged.",style=MaterialTheme.typography.bodySmall)
            event.entry.paymentAppPackage?.let { pkg ->
                OutlinedButton(onClick={
                    if(!launchPaymentApp(context,pkg))error="This app is unavailable. Use the payment website if saved."
                },modifier=Modifier.fillMaxWidth()){Text("Open payment app")}
                Text(paymentAppDescription(context,pkg),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            event.entry.paymentUrl?.let { link ->
                OutlinedButton(onClick={
                    try {
                        val intent=Intent(Intent.ACTION_VIEW,Uri.parse(checkNotNull(Ledger.paymentLink(link)))).addCategory(Intent.CATEGORY_BROWSABLE)
                        context.startActivity(intent)
                    }catch(_:Exception){error="No browser could open this payment website."}
                },modifier=Modifier.fillMaxWidth()){Text("Open payment website")}
                Text(link,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if(event.entry.paymentUrl!=null || event.entry.paymentAppPackage!=null) Text("Opens outside Eden Ledger. Record payments here afterwards.",style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(amount,{amount=it},label={Text(if(split)"Total bill ($)" else "Amount ($)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
            OutlinedTextField(date,{date=it},label={Text(if(split)"Due date (YYYY-MM-DD)" else "Date (YYYY-MM-DD)")},singleLine=true)
            if(!split){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(checked=estimated,onCheckedChange={estimated=it;if(it)settled=false},enabled=!settled)
                    Text("Estimated amount")
                }
                Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(checked=settled,onCheckedChange={settled=it;if(it)estimated=false},modifier=Modifier.semantics{contentDescription=if(income)"Mark received" else "Mark paid"})
                    Text(if(income)"Received" else "Paid")
                }
                if(settled)Text("Enter the actual amount and date. It is counted once in your plan.",style=MaterialTheme.typography.bodySmall)
                if(!income && !settled)OutlinedButton(onClick={split=true;estimated=false}){Text("Record partial payments")}
            }else{
                HorizontalDivider()
                Summary("Paid",money(paid))
                Summary("Remaining",if(total==null || total<paid)"Check total" else money(total-paid))
                if(total!=null && total>=paid)LinearProgressIndicator(progress={ (paid.toDouble()/total.toDouble()).toFloat().coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth())
                payments.forEach { payment ->
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text(payment.date.format(dateFormat)+" · "+money(payment.cents),modifier=Modifier.weight(1f))
                        TextButton(onClick={payments=payments.filterNot{it.id==payment.id}},modifier=Modifier.semantics{contentDescription="Remove payment "+payment.date+" "+money(payment.cents)}){Text("Remove")}
                    }
                }
                if(payments.size<50){
                    OutlinedTextField(paymentAmount,{paymentAmount=it},label={Text("Payment amount ($)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                    OutlinedTextField(paymentDate,{paymentDate=it},label={Text("Payment date (YYYY-MM-DD)")},singleLine=true)
                    OutlinedButton(onClick={
                        try{
                            val value=parseCents(paymentAmount,false)
                            val due=parseCents(amount,false)
                            require(paid+value<=due)
                            payments=payments+Payment(UUID.randomUUID().toString(),LocalDate.parse(paymentDate),value)
                            paymentAmount="";error=""
                        }catch(_:Exception){error="Enter a valid payment date and amount no greater than the remaining bill."}
                    }){Text("Add payment")}
                }
                Text("Added payments are saved when you tap Save occurrence. Only the remaining amount is projected on the due date.",style=MaterialTheme.typography.bodySmall)
                if(payments.isEmpty())TextButton(onClick={split=false;settled=false}){Text("Use single payment instead")}
            }
            if(existing!=null)TextButton(onClick={if(existing.payments.isEmpty())submit(null) else resetConfirm=true}){Text("Reset this occurrence")}
            if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton(onClick={
        try{
            val value=parseCents(amount,false)
            if(split && paymentAmount.isNotBlank())throw IllegalArgumentException("Unadded payment")
            submit(Adjustment(event.entry.id,event.originalDate,LocalDate.parse(date),value,if(split)false else estimated,if(split)paid==value else settled,if(split)payments else emptyList()))
        }catch(_:Exception){error="Check the total, dates and payments. Add or clear any unfinished payment before saving."}
    }){Text("Save occurrence")}},dismissButton={TextButton(onClick=close){Text("Cancel")}})
    if(resetConfirm)AlertDialog(onDismissRequest={resetConfirm=false},title={Text("Remove recorded payments?")},
        text={Text("Resetting this occurrence removes its recorded payments and returns it to the recurring schedule.")},
        confirmButton={TextButton(onClick={resetConfirm=false;submit(null)}){Text("Reset and remove payments")}},
        dismissButton={TextButton(onClick={resetConfirm=false}){Text("Cancel")}})
}

@Composable private fun Summary(label:String,value:String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(label,Modifier.weight(1f));Text(value)}
}
@Composable private fun QuickExpenseDialog(plan:Plan,busy:Boolean,close:()->Unit,submit:(Plan)->Unit){
    var name by remember{mutableStateOf("")}
    var amount by remember{mutableStateOf("")}
    var date by remember{mutableStateOf(LocalDate.now().toString())}
    var error by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=close,title={Text("Record expense")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("A standalone expense already paid. For an existing bill, mark that bill paid instead.",style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(name,{name=it},modifier=Modifier.testTag("quick-expense-name"),label={Text("Expense name")},singleLine=true)
            OutlinedTextField(amount,{amount=it},modifier=Modifier.testTag("quick-expense-amount"),label={Text("Amount ($)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
            OutlinedTextField(date,{date=it},label={Text("Paid date (YYYY-MM-DD)")},singleLine=true)
            val d=runCatching{LocalDate.parse(date)}.getOrNull()
            if(d!=null&&d.isBefore(plan.openingDate))Text("Before your opening balance: records history but does not change the current forecast.",style=MaterialTheme.typography.bodySmall)
            if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton(enabled=!busy,onClick={
        try{submit(Ledger.recordExpense(plan,UUID.randomUUID().toString(),name,LocalDate.parse(date),parseCents(amount,false),LocalDate.now()))}
        catch(_:Exception){error="Enter a name, positive amount and valid paid date no later than today. Check the plan limit if saving still fails."}
    }){Text("Record paid expense")}},dismissButton={TextButton(onClick=close){Text("Cancel")}})
}

@Composable private fun EntryDialog(old:Entry?,direction:Direction,defaultDate:LocalDate,close:()->Unit,submit:(Entry)->Unit){
    var name by remember{mutableStateOf(old?.name ?: "")}
    val context=LocalContext.current
    var paymentUrl by remember{mutableStateOf(old?.paymentUrl ?: "")}
    var paymentApp by remember{mutableStateOf(old?.paymentAppPackage)}
    var chooseApp by remember{mutableStateOf(false)}
    var amount by remember{mutableStateOf(amountText(old?.cents))}
    var date by remember{mutableStateOf((old?.date ?: defaultDate).toString())}
    var repeat by remember{mutableStateOf(old?.repeat ?: Repeat.ONCE)}
    var installmentLimit by remember{mutableStateOf(old?.occurrenceLimit?.toString()?:"")}
    var paydayOffset by remember{mutableStateOf(old?.officialPaydayOffset ?: 0)}
    var paydayMenu by remember{mutableStateOf(false)}
    var estimated by remember{mutableStateOf(old?.estimated ?: true)}
    var menu by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=close,title={Text(if(old!=null)"Edit schedule" else if(direction==Direction.INCOME)"Add income" else "Add bill")},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(old!=null && old.repeat!=Repeat.ONCE) Text("Editing changes the entire projected schedule.")
                OutlinedTextField(name,{name=it},modifier=Modifier.testTag("schedule-name"),label={Text("Name")},singleLine=true)
                OutlinedTextField(amount,{amount=it},modifier=Modifier.testTag("schedule-amount"),label={Text("Amount ($)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                OutlinedTextField(date,{date=it},label={Text(if(direction==Direction.INCOME)"Expected deposit (YYYY-MM-DD)" else "Date (YYYY-MM-DD)")},singleLine=true)
                Box {
                    OutlinedButton(onClick={menu=true}){Text("Repeats: "+repeat.label())}
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                        Repeat.values().forEach { v->DropdownMenuItem(text={Text(v.label())},onClick={repeat=v;if(v==Repeat.ONCE)installmentLimit="";if(v!=Repeat.WEEKLY&&v!=Repeat.BIWEEKLY)paydayOffset=0;menu=false}) }
                    }
                }
                if(direction==Direction.EXPENSE&&repeat!=Repeat.ONCE){
                    OutlinedTextField(installmentLimit,{installmentLimit=it},modifier=Modifier.testTag("installment-limit"),label={Text("Number of payments (optional)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
                    Text("Count from the first scheduled date. Leave blank to repeat indefinitely.",style=MaterialTheme.typography.bodySmall)
                }
                if(direction==Direction.INCOME&&(repeat==Repeat.WEEKLY||repeat==Repeat.BIWEEKLY)){
                    Box{
                        OutlinedButton(onClick={paydayMenu=true}){Text(if(paydayOffset==0)"No early deposit" else "Deposit $paydayOffset day(s) early")}
                        DropdownMenu(expanded=paydayMenu,onDismissRequest={paydayMenu=false}){
                            (0..3).forEach{n->DropdownMenuItem(text={Text(if(n==0)"Same as official payday" else "$n day(s) before official payday")},onClick={paydayOffset=n;paydayMenu=false})}
                        }
                    }
                    if(paydayOffset>0){
                        val official=runCatching{LocalDate.parse(date).plusDays(paydayOffset.toLong())}.getOrNull()
                        Text("Official payday: "+(official?.format(dateFormat)?:"enter expected deposit date")+". Forecast uses expected deposit; update the occurrence if it arrives late.",style=MaterialTheme.typography.bodySmall)
                    }
                }
                Row { Checkbox(checked=estimated,onCheckedChange={estimated=it});Text("Estimated amount",Modifier.padding(top=12.dp)) }
                if(direction==Direction.EXPENSE){
                    OutlinedButton(onClick={chooseApp=true},modifier=Modifier.fillMaxWidth()){Text(if(paymentApp==null)"Choose payment app (optional)" else "Change payment app")}
                    paymentApp?.let { pkg ->
                        Text(paymentAppDescription(context,pkg),style=MaterialTheme.typography.bodySmall)
                        TextButton(onClick={paymentApp=null}){Text("Remove payment app")}
                    }
                    OutlinedTextField(paymentUrl,{paymentUrl=it},label={Text("Payment website (optional)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri))
                    Text("Use the public HTTPS sign-in address, not a personal or session link.",style=MaterialTheme.typography.bodySmall)
                }
                if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
            }
        },
        confirmButton={TextButton(onClick={
            try{submit(Entry(old?.id ?: UUID.randomUUID().toString(),name,LocalDate.parse(date),parseCents(amount,false),direction,repeat,estimated,paymentUrl,paymentApp,paydayOffset,installmentLimit.trim().takeIf{it.isNotEmpty()}?.toInt()))}
            catch(ex:Exception){error=if((ex.message?.startsWith("Reset individual")==true||ex.message?.startsWith("Historical payment")==true)) ex.message.orEmpty() else "Enter a valid name, date, amount, payment count (1–600) and optional shortcuts."}
        }){Text("Save")}},
        dismissButton={TextButton(onClick=close){Text("Cancel")}})
    if(chooseApp)PaymentAppPicker({chooseApp=false}){pkg->paymentApp=pkg;chooseApp=false}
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
        catch(ex:Exception){error=if(ex.message?.startsWith("Historical payment")==true)"Opening date must be after imported historical payments." else "Enter a valid date and balance."}
    }){Text("Save")}},dismissButton={TextButton(onClick=close){Text("Cancel")}})
}

@Composable
private fun ImportReviewDialog(preview:ImportPreview,close:()->Unit,submit:(List<Entry>)->Unit){
    var chosen by remember(preview){mutableStateOf(preview.ready.mapNotNull{it.entry?.id}.toSet())}
    AlertDialog(onDismissRequest=close,title={Text("Review import")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("${chosen.size} selected · ${preview.rows.size-preview.ready.size} need review or skipped")
            Text("Existing schedules are never overwritten. Skipped entries remain in your original file.",style=MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.heightIn(max=300.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                items(preview.rows){row->
                    val entry=row.entry
                    Row(verticalAlignment=Alignment.CenterVertically){
                        if(entry!=null)Checkbox(checked=entry.id in chosen,onCheckedChange={checked->
                            chosen=if(checked)chosen+entry.id else chosen-entry.id
                        })
                        Column(Modifier.weight(1f)){
                            Text(row.label,style=MaterialTheme.typography.titleSmall)
                            Text(if(entry!=null) "${entry.direction.name.lowercase()} · ${money(entry.cents)} · ${entry.date} · ${entry.repeat.label()}"+(if(entry.estimated)" · Estimate" else "") else row.reason.orEmpty(),
                                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            if(entry!=null&&entry.occurrenceLimit!=null)Text("${entry.occurrenceLimit} scheduled payments · Last "+entry.finalScheduledDate(),style=MaterialTheme.typography.bodySmall)
                            if(entry!=null&&entry.officialPaydayOffset>0)Text("Official payday "+entry.officialPaydayOffset+" day(s) after expected deposit",style=MaterialTheme.typography.bodySmall)
                            entry?.paymentUrl?.let{ Text("Payment website: "+it,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant) }
                            entry?.paymentAppPackage?.let{ Text("Payment app: "+it,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    },confirmButton={TextButton(enabled=chosen.isNotEmpty(),onClick={
        submit(preview.ready.mapNotNull{it.entry}.filter{it.id in chosen})
    }){Text("Import ${chosen.size}")}},dismissButton={TextButton(onClick=close){Text("Cancel")}})
}

@Composable
private fun LedgerCalendar(month:YearMonth,selected:LocalDate,groups:Map<LocalDate,List<Line>>,officialPaydays:Map<LocalDate,Int>,onSelect:(LocalDate)->Unit){
    val colors=MaterialTheme.colorScheme
    val offset=month.atDay(1).dayOfWeek.value%7
    val rows=(offset+month.lengthOfMonth()+6)/7
    Column(verticalArrangement=Arrangement.spacedBy(3.dp)){
        Row(Modifier.fillMaxWidth()){
            listOf("S","M","T","W","T","F","S").forEach{Text(it,Modifier.weight(1f),textAlign=TextAlign.Center,style=MaterialTheme.typography.labelSmall)}
        }
        for(week in 0 until rows){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(2.dp)){
                for(col in 0..6){
                    val day=week*7+col-offset+1
                    if(day !in 1..month.lengthOfMonth())Spacer(Modifier.weight(1f))
                    else {
                        val date=month.atDay(day)
                        val lines=groups[date].orEmpty()
                        val inc=lines.count{it.event.entry.direction==Direction.INCOME}
                        val exp=lines.size-inc
                        val active=date==selected
                        val official=officialPaydays[date]?:0
                        Surface(Modifier.weight(1f).heightIn(min=54.dp).clickable{onSelect(date)}.semantics{
                            contentDescription="${date}, ${inc} income, ${exp} bills"+(if(official>0)", official payday" else "")+(if(active)", selected" else "")
                        },shape=RoundedCornerShape(8.dp),color=if(active)colors.primaryContainer else colors.surfaceVariant.copy(alpha=.5f)){
                            Column(Modifier.padding(vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                                Text(day.toString(),style=MaterialTheme.typography.bodyMedium,fontWeight=if(active)FontWeight.Bold else FontWeight.Normal)
                                if(inc>0)Text("+$inc",style=MaterialTheme.typography.labelSmall,color=colors.primary)
                                if(exp>0)Text("−$exp",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                                if(official>0)Text("O",style=MaterialTheme.typography.labelSmall,color=colors.primary)
                            }
                        }
                    }
                }
            }
        }
        Text(if(officialPaydays.isEmpty())"+ Income events · − Bill events" else "+ Expected/actual income · − Bills · O Official payday",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
    }
}

@Composable private fun BackupMenu(close:()->Unit,export:()->Unit,restore:()->Unit,previous:()->Unit){
    AlertDialog(onDismissRequest=close,title={Text("Backups")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Save or restore your full ledger, including schedules, amounts, opening balance, recorded history and debt accounts.")
            Text("Backup files are not encrypted. Choose a private local folder. Files may be synced by your chosen storage provider.",style=MaterialTheme.typography.bodySmall)
            Button(onClick=export,modifier=Modifier.fillMaxWidth()){Text("Export backup")}
            OutlinedButton(onClick=restore,modifier=Modifier.fillMaxWidth()){Text("Restore from file")}
            OutlinedButton(onClick=previous,modifier=Modifier.fillMaxWidth()){Text("Restore previous plan")}
            Text("A restore replaces your current plan after review. One previous plan is kept on this device.",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={TextButton(onClick=close){Text("Close")}})
}

@Composable private fun RestoreDialog(current:Plan,next:Plan,close:()->Unit,confirm:()->Unit){
    AlertDialog(onDismissRequest=close,title={Text("Review restore")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text("Current plan",fontWeight=FontWeight.SemiBold)
            Summary("Schedules",current.entries.size.toString())
            Summary("Adjustments",current.adjustments.size.toString())
            Summary("Debt accounts",current.debts.size.toString())
            Summary("Opening balance",money(current.openingCents))
            Summary("Opening date",current.openingDate.toString())
            HorizontalDivider()
            Text("Backup plan",fontWeight=FontWeight.SemiBold)
            Summary("Schedules",next.entries.size.toString())
            Summary("Adjustments",next.adjustments.size.toString())
            Summary("Debt accounts",next.debts.size.toString())
            Summary("Opening balance",money(next.openingCents))
            Summary("Opening date",next.openingDate.toString())
            Text("This replaces the full current plan, not just new bills. The app saves the current plan before replacing it. Export separately to keep more than one backup.",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={TextButton(onClick=confirm){Text("Replace current plan")}},
        dismissButton={TextButton(onClick=close){Text("Cancel")}})
}

@Composable private fun BillHistoryDialog(plan:Plan,bill:Entry,end:YearMonth,close:()->Unit,manage:()->Unit){
    var months by remember(bill.id){mutableIntStateOf(6)}
    val data=remember(plan,bill.id,end,months){Ledger.paymentHistory(plan,bill.id,end,months)}
    val recorded=data.mapNotNull{it.cents}
    val total=recorded.sum()
    val max=recorded.maxOrNull() ?: 0L
    val colors=MaterialTheme.colorScheme
    val shortMonth=remember{DateTimeFormatter.ofPattern("MMM yyyy",Locale.US)}
    AlertDialog(onDismissRequest=close,title={Text(bill.name+" history")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("Recorded payments only · through "+end.format(monthFormat),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                FilterChip(selected=months==6,onClick={months=6},label={Text("6 months")})
                FilterChip(selected=months==12,onClick={months=12},label={Text("12 months")})
            }
            if(recorded.isNotEmpty()){
                Text("Recorded total",style=MaterialTheme.typography.labelMedium)
                Text(money(total),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.SemiBold,color=colors.primary)
                Summary("Average recorded month",money((total+recorded.size/2)/recorded.size))
                Summary("Highest recorded month",money(max))
                HorizontalDivider()
            }else{
                Text("No recorded payments in this period. Mark a bill paid and enter its actual amount and date to build its history.",style=MaterialTheme.typography.bodyMedium)
            }
            data.forEach { point ->
                val cents=point.cents
                Column(verticalArrangement=Arrangement.spacedBy(3.dp),
                    modifier=Modifier.fillMaxWidth().semantics(mergeDescendants=true){
                        contentDescription=point.month.format(shortMonth)+": "+(if(cents==null)"No recorded payment" else money(cents))
                    }){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        Text(point.month.format(shortMonth),style=MaterialTheme.typography.bodySmall,fontWeight=FontWeight.Medium)
                        Text(if(cents==null)"No record" else money(cents),style=MaterialTheme.typography.bodySmall,
                            color=if(cents==null)colors.onSurfaceVariant else colors.onSurface)
                    }
                    if(cents!=null && max>0){
                        Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(6.dp)).background(colors.surfaceVariant)){
                            Box(Modifier.fillMaxWidth((cents.toDouble()/max.toDouble()).toFloat().coerceIn(0f,1f)).fillMaxHeight().background(colors.primary))
                        }
                    }
                }
            }
            Text("Missing months are not counted as zero. Estimates and unpaid bills are excluded.",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            if(plan.history.any{it.entryId==bill.id}) TextButton(onClick=manage){Text("Manage imported payments")}
        }
    },confirmButton={TextButton(onClick=close){Text("Close")}})
}

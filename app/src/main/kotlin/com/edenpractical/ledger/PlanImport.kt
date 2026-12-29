package com.edenpractical.ledger

import com.edenpractical.ledger.core.Ledger.*
import org.json.JSONObject
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.time.LocalDate

internal const val MAX_IMPORT_BYTES = 524288
internal data class ImportRow(val label:String,val entry:Entry?,val reason:String?)
internal data class ImportPreview(val rows:List<ImportRow>) {
    val ready get()=rows.filter { it.entry!=null }
}

internal fun readImportText(input:InputStream,maxBytes:Int=MAX_IMPORT_BYTES):String {
    val bytes=ByteArrayOutputStream()
    val buffer=ByteArray(8192)
    while(true){
        val count=input.read(buffer)
        if(count<0)break
        require(count>0 && bytes.size()+count<=maxBytes)
        bytes.write(buffer,0,count)
    }
    return Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
}

/** Additive only. Unknown dates/amounts stay in the source document for review. */
internal fun previewImport(text:String,plan:Plan):ImportPreview {
    require(text.toByteArray(Charsets.UTF_8).size<=MAX_IMPORT_BYTES)
    val root=JSONObject(text)
    require(root.opt("format")=="eden-ledger-import" && root.opt("version")==1 && root.opt("currency")=="USD")
    val entries=root.getJSONArray("entries")
    require(entries.length() in 1..500)
    fun valAt(o:JSONObject,k:String)=if(o.isNull(k))null else o.get(k)
    fun key(e:Entry)=listOf(e.name.trim().lowercase(java.util.Locale.ROOT),e.direction.name,e.date.toString(),e.repeat.name)
    val seenIds=plan.entries.map{it.id}.toMutableSet()
    val seenKeys=plan.entries.map{key(it)}.toMutableSet()
    val duplicates=(0 until entries.length()).mapNotNull { (entries.opt(it) as? JSONObject)?.opt("id") as? String }
        .groupingBy{it}.eachCount()
    var remaining=500-plan.entries.size
    return ImportPreview((0 until entries.length()).map { index ->
        val o=entries.opt(index) as? JSONObject
        val label=(o?.opt("name") as? String)?.take(100)?.ifBlank{"Entry ${index+1}"}?:"Entry ${index+1}"
        if(o==null) ImportRow(label,null,"Invalid row")
        else try {
            val id=valAt(o,"id") as? String ?: error("Missing stable ID")
            require(id.isNotBlank()&&id.length<=80)
            val name=valAt(o,"name") as? String ?: error("Missing name")
            val amount=valAt(o,"amountCents")
            val date=valAt(o,"date")
            if(amount==null || date==null) ImportRow(label,null,"Amount or date needs review in source file")
            else if(duplicates[id]!=1) ImportRow(label,null,"Duplicate ID in import file")
            else if(id in seenIds) ImportRow(label,null,"Already imported; existing entry unchanged")
            else {
                require(amount is Int || amount is Long)
                require(date is String)
                val direction=Direction.valueOf(valAt(o,"direction") as? String ?: error("Invalid direction"))
                val repeat=Repeat.valueOf(valAt(o,"repeat") as? String ?: error("Invalid repeat"))
                val estimated=valAt(o,"estimated") as? Boolean ?: error("Missing estimate flag")
                val rawLink=valAt(o,"paymentUrl")
                require(rawLink==null || rawLink is String)
                val rawApp=valAt(o,"paymentAppPackage")
                require(rawApp==null || rawApp is String)
                val rawOffset=valAt(o,"officialPaydayOffset")
                require(rawOffset==null||((rawOffset is Int||rawOffset is Long)&&(rawOffset as Number).toLong() in 0L..3L))
                val offset=(rawOffset as? Number)?.toInt() ?: 0
                val rawLimit=valAt(o,"occurrenceLimit")
                require(rawLimit==null||((rawLimit is Int||rawLimit is Long)&&(rawLimit as Number).toLong() in 1L..600L))
                val limit=(rawLimit as? Number)?.toInt()
                val e=Entry(id,name,LocalDate.parse(date),(amount as Number).toLong(),direction,repeat,estimated,rawLink as String?,rawApp as String?,offset,limit)
                if(key(e) in seenKeys) ImportRow(label,null,"Possible duplicate schedule; existing entry unchanged")
                else if(remaining<=0) ImportRow(label,null,"Plan entry limit reached")
                else {
                    seenIds.add(id);seenKeys.add(key(e));remaining--
                    ImportRow(label,e,null)
                }
            }
        } catch(_:Exception){ImportRow(label,null,"Invalid or unsupported entry; review source file")}
    })
}

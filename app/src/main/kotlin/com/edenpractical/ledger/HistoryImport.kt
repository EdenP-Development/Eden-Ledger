package com.edenpractical.ledger

import com.edenpractical.ledger.core.Ledger
import com.edenpractical.ledger.core.Ledger.*
import org.json.JSONObject
import java.time.LocalDate

internal data class HistoryImportRow(val label:String,val payment:HistoricalPayment?,val reason:String?,val sourceLabel:String?=null,val reviewNote:String?=null)
internal data class HistoryImportPreview(val rows:List<HistoryImportRow>){
    val ready get()=rows.filter{it.payment!=null}
}

/** Separate from plan imports and restores. Stable entry IDs only; no fuzzy matching or forecast mutation. */
internal fun previewHistoryImport(text:String,plan:Plan):HistoryImportPreview{
    require(text.toByteArray(Charsets.UTF_8).size<=MAX_IMPORT_BYTES)
    val root=JSONObject(text)
    require(root.opt("format")=="eden-ledger-history-import"&&root.opt("version")==1&&root.opt("currency")=="USD")
    val array=root.getJSONArray("payments")
    require(array.length() in 1..1000)
    val byId=plan.entries.associateBy{it.id}
    val seenIds=plan.history.map{it.id}.toMutableSet()
    fun key(entryId:String,date:LocalDate,cents:Long)=Triple(entryId,date,cents)
    val seen=plan.history.map{key(it.entryId,it.date,it.cents)}.toMutableSet()
    plan.adjustments.forEach{a->
        if(a.payments.isEmpty()&&a.settled)seen.add(key(a.entryId,a.date,a.cents))
        else a.payments.forEach{p->seen.add(key(a.entryId,p.date,p.cents))}
    }
    val counts=(0 until array.length()).mapNotNull{(array.opt(it) as? JSONObject)?.opt("id") as? String}.groupingBy{it}.eachCount()
    var remaining=2000-plan.history.size
    return HistoryImportPreview((0 until array.length()).map{index->
        val row=array.opt(index) as? JSONObject
        val entryId=row?.opt("entryId") as? String
        val entry=entryId?.let{byId[it]}
        val label=entry?.name ?: "Payment "+(index+1)
        val result=try{
            require(row!=null)
            val id=row.opt("id") as? String ?: error("Missing stable ID")
            val date=LocalDate.parse(row.opt("date") as? String ?: error("Missing date"))
            val amount=row.opt("amountCents")
            require(amount is Int || amount is Long)
            require(entryId!=null)
            val p=HistoricalPayment(id,entryId,date,(amount as Number).toLong())
            val fingerprint=key(entryId,date,p.cents)
            when{
                counts[id]!=1->HistoryImportRow(label,null,"Duplicate ID in import file")
                entry==null||entry.direction!=Direction.EXPENSE->HistoryImportRow(label,null,"Matching bill schedule not found")
                !date.isBefore(plan.openingDate)||!date.isBefore(entry.date)->HistoryImportRow(label,null,"Must be before opening balance and first scheduled bill; review overlapping dates manually")
                id in seenIds||fingerprint in seen->HistoryImportRow(label,null,"Already recorded or possible duplicate")
                remaining<=0->HistoryImportRow(label,null,"Historical payment limit reached")
                else->{seenIds.add(id);seen.add(fingerprint);remaining--;HistoryImportRow(label,p,null)}
            }
        }catch(_:Exception){HistoryImportRow(label,null,"Invalid or incomplete historical payment")}
        result.copy(sourceLabel=(row?.opt("sourceLabel") as? String)?.take(100),reviewNote=(row?.opt("reviewNote") as? String)?.take(240))
    })
}

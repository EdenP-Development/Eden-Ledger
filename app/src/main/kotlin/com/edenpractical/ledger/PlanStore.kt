package com.edenpractical.ledger

import com.edenpractical.ledger.core.*
import com.edenpractical.ledger.core.Ledger.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

internal object PlanCodec : ValueCodec<Plan> {
    override fun encode(value: Plan): String = JSONObject().apply {
        put("openingDate", value.openingDate.toString())
        put("openingCents", value.openingCents ?: JSONObject.NULL)
        put("entries", JSONArray().apply {
            value.entries.forEach { e -> put(JSONObject().apply {
                put("id", e.id); put("name", e.name); put("date", e.date.toString())
                put("cents", e.cents); put("direction", e.direction.name); put("repeat", e.repeat.name)
                put("occurrenceLimit",e.occurrenceLimit ?: JSONObject.NULL); put("officialPaydayOffset",e.officialPaydayOffset); put("estimated", e.estimated); put("paymentUrl",e.paymentUrl ?: JSONObject.NULL); put("paymentAppPackage",e.paymentAppPackage ?: JSONObject.NULL)
            }) }
        })
        put("debts",JSONArray().apply{value.debts.forEach{d->put(JSONObject().apply{
            put("id",d.id);put("name",d.name);put("type",d.type.name);put("group",d.group)
            put("balanceCents",d.balanceCents);put("balanceDate",d.balanceDate.toString())
            put("minimumCents",d.minimumCents ?: JSONObject.NULL);put("aprBps",d.aprBps ?: JSONObject.NULL)
            put("remainingInstallments",d.remainingInstallments ?: JSONObject.NULL);put("nextDue",d.nextDue?.toString() ?: JSONObject.NULL)
            put("linkedEntryId",d.linkedEntryId ?: JSONObject.NULL)
        })}})
        put("history",JSONArray().apply{value.history.forEach{p->put(JSONObject().apply{
            put("id",p.id);put("entryId",p.entryId);put("date",p.date.toString());put("cents",p.cents)
        })}})
        put("adjustments", JSONArray().apply {
            value.adjustments.forEach { a -> put(JSONObject().apply {
                put("entryId", a.entryId); put("originalDate", a.originalDate.toString())
                put("date", a.date.toString()); put("cents", a.cents)
                put("estimated", a.estimated); put("settled", a.settled)
                put("payments", JSONArray().apply { a.payments.forEach { payment -> put(JSONObject().apply {
                    put("id",payment.id);put("date",payment.date.toString());put("cents",payment.cents)
                }) } })
            }) }
        })
    }.toString()
    private fun whole(o: JSONObject, key: String): Long {
        val v = o.get(key)
        require(v is Int || v is Long)
        return (v as Number).toLong()
    }
    override fun decode(text: String): Plan = decodeVersion(text,7)
    fun decodeLegacy(text: String): Plan = decodeVersion(text,1)
    fun decodeV2(text: String): Plan = decodeVersion(text,2)
    fun decodeV3(text: String): Plan = decodeVersion(text,3)
    fun decodeV4(text:String):Plan = decodeVersion(text,4)
    fun decodeV5(text:String):Plan = decodeVersion(text,5)
    fun decodeV6(text:String):Plan = decodeVersion(text,6)
    private fun decodeVersion(text:String,version:Int):Plan {
        val o = JSONObject(text)
        require(o.has("openingCents"))
        val opening = if (o.isNull("openingCents")) null else whole(o, "openingCents")
        val a = o.getJSONArray("entries")
        require(a.length() <= 500)
        val entries = (0 until a.length()).map { i ->
            val e = a.getJSONObject(i)
            val url=if(version<3){require(!e.has("paymentUrl"));null}else{
                require(e.has("paymentUrl"));if(e.isNull("paymentUrl"))null else e.get("paymentUrl") as? String ?: error("Invalid payment URL")
            }
            val app=if(version<3){require(!e.has("paymentAppPackage"));null}else{
                require(e.has("paymentAppPackage"));if(e.isNull("paymentAppPackage"))null else e.get("paymentAppPackage") as? String ?: error("Invalid payment app")
            }
            val offset=if(version<5){require(!e.has("officialPaydayOffset"));0}else{val n=whole(e,"officialPaydayOffset");require(n in 0L..3L);n.toInt()}
            val limit=if(version<7){require(!e.has("occurrenceLimit"));null}else{
                require(e.has("occurrenceLimit"));if(e.isNull("occurrenceLimit"))null else whole(e,"occurrenceLimit").let{require(it in 1L..600L);it.toInt()}
            }
            Entry(e.getString("id"), e.getString("name"), LocalDate.parse(e.getString("date")),
                whole(e,"cents"), Direction.valueOf(e.getString("direction")),
                Repeat.valueOf(e.getString("repeat")), e.getBoolean("estimated"),url,app,offset,limit)
        }
        // Older v1 records did not include adjustments. Future malformed values fail closed.
        val adjustments = if(version==1 && !o.has("adjustments")) emptyList() else {
            val array = o.getJSONArray("adjustments")
            require(array.length() <= 2000)
            (0 until array.length()).map { i ->
                val a = array.getJSONObject(i)
                val payments=if(version==1){require(!a.has("payments"));emptyList()}else{
                    val items=a.getJSONArray("payments");require(items.length()<=50)
                    (0 until items.length()).map{j->val p=items.getJSONObject(j);Payment(p.getString("id"),LocalDate.parse(p.getString("date")),whole(p,"cents"))}
                }
                Adjustment(a.getString("entryId"),LocalDate.parse(a.getString("originalDate")),
                    LocalDate.parse(a.getString("date")),whole(a,"cents"),a.getBoolean("estimated"),a.getBoolean("settled"),payments)
            }
        }
        val history=if(version<4){require(!o.has("history"));emptyList()}else{
            val rows=o.getJSONArray("history");require(rows.length()<=2000)
            (0 until rows.length()).map{i->val p=rows.getJSONObject(i);HistoricalPayment(p.getString("id"),p.getString("entryId"),LocalDate.parse(p.getString("date")),whole(p,"cents"))}
        }
        val debts=if(version<6){require(!o.has("debts"));emptyList()}else{
            val rows=o.getJSONArray("debts");require(rows.length()<=200)
            (0 until rows.length()).map{i->
                val d=rows.getJSONObject(i)
                fun optionalWhole(k:String):Long?{require(d.has(k));return if(d.isNull(k))null else whole(d,k)}
                fun optionalInt(k:String,max:Long):Int?=optionalWhole(k)?.let{require(it in 0L..max);it.toInt()}
                fun optionalString(k:String):String?{require(d.has(k));return if(d.isNull(k))null else d.get(k) as? String ?: error("Invalid debt field")}
                Debt(d.getString("id"),d.getString("name"),DebtType.valueOf(d.getString("type")),d.getString("group"),
                    whole(d,"balanceCents"),LocalDate.parse(d.getString("balanceDate")),optionalWhole("minimumCents"),
                    optionalInt("aprBps",100000L),optionalInt("remainingInstallments",600L),optionalString("nextDue")?.let{LocalDate.parse(it)},optionalString("linkedEntryId"))
            }
        }
        return Plan(LocalDate.parse(o.getString("openingDate")), opening, entries, adjustments,history,debts)
    }
}

internal fun planStore(directory: File, filename: String = "ledger.record") = LocalStore(
    AtomicRecordBackend(File(directory,filename)), 7, PlanCodec,
    { Plan(LocalDate.now().coerceIn(Ledger.MIN_DATE, Ledger.MAX_DATE), null, emptyList()) },
    { true }, MAX_PLAN_RECORD_BYTES, mapOf(1 to PlanCodec::decodeLegacy,2 to PlanCodec::decodeV2,3 to PlanCodec::decodeV3,4 to PlanCodec::decodeV4,5 to PlanCodec::decodeV5,6 to PlanCodec::decodeV6))

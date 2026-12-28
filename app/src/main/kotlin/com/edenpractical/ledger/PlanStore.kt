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
                put("estimated", e.estimated)
            }) }
        })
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
    override fun decode(text: String): Plan = decodeVersion(text,false)
    fun decodeLegacy(text: String): Plan = decodeVersion(text,true)
    private fun decodeVersion(text:String,legacy:Boolean):Plan {
        val o = JSONObject(text)
        require(o.has("openingCents"))
        val opening = if (o.isNull("openingCents")) null else whole(o, "openingCents")
        val a = o.getJSONArray("entries")
        require(a.length() <= 500)
        val entries = (0 until a.length()).map { i ->
            val e = a.getJSONObject(i)
            Entry(e.getString("id"), e.getString("name"), LocalDate.parse(e.getString("date")),
                whole(e,"cents"), Direction.valueOf(e.getString("direction")),
                Repeat.valueOf(e.getString("repeat")), e.getBoolean("estimated"))
        }
        // Older v1 records did not include adjustments. Future malformed values fail closed.
        val adjustments = if(legacy && !o.has("adjustments")) emptyList() else {
            val array = o.getJSONArray("adjustments")
            require(array.length() <= 2000)
            (0 until array.length()).map { i ->
                val a = array.getJSONObject(i)
                val payments=if(legacy){require(!a.has("payments"));emptyList()}else{
                    val items=a.getJSONArray("payments");require(items.length()<=50)
                    (0 until items.length()).map{j->val p=items.getJSONObject(j);Payment(p.getString("id"),LocalDate.parse(p.getString("date")),whole(p,"cents"))}
                }
                Adjustment(a.getString("entryId"),LocalDate.parse(a.getString("originalDate")),
                    LocalDate.parse(a.getString("date")),whole(a,"cents"),a.getBoolean("estimated"),a.getBoolean("settled"),payments)
            }
        }
        return Plan(LocalDate.parse(o.getString("openingDate")), opening, entries, adjustments)
    }
}

internal fun planStore(directory: File, filename: String = "ledger.record") = LocalStore(
    AtomicRecordBackend(File(directory,filename)), 2, PlanCodec,
    { Plan(LocalDate.now().coerceIn(Ledger.MIN_DATE, Ledger.MAX_DATE), null, emptyList()) },
    { true }, MAX_PLAN_RECORD_BYTES, 1, PlanCodec::decodeLegacy)

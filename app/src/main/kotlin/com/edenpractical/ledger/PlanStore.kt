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
    }.toString()
    private fun whole(o: JSONObject, key: String): Long {
        val v = o.get(key)
        require(v is Int || v is Long)
        return (v as Number).toLong()
    }
    override fun decode(text: String): Plan {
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
        return Plan(LocalDate.parse(o.getString("openingDate")), opening, entries)
    }
}

internal fun planStore(directory: File) = LocalStore(
    AtomicRecordBackend(File(directory,"ledger.record")), 1, PlanCodec,
    { Plan(LocalDate.now().coerceIn(Ledger.MIN_DATE, Ledger.MAX_DATE), null, emptyList()) },
    { true }, 524288)

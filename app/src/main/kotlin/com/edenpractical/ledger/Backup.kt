package com.edenpractical.ledger

import com.edenpractical.ledger.core.*
import com.edenpractical.ledger.core.Ledger.Plan
import org.json.JSONObject
import java.io.File
import java.io.InputStream

internal const val MAX_PLAN_RECORD_BYTES = 524288
internal const val MAX_BACKUP_BYTES = 1048576
private const val PREVIOUS_PLAN = "ledger.before-restore.record"

/** Portable plaintext backup, distinct from additive import. No credential fields; keep backups private and avoid personal/session URLs. */
internal object BackupCodec {
    fun encode(plan: Plan): String {
        val payload=PlanCodec.encode(plan)
        require(("eden-local\n7\n"+payload).toByteArray(Charsets.UTF_8).size<=MAX_PLAN_RECORD_BYTES)
        return JSONObject().apply{
            put("format","eden-ledger-backup")
            put("version",7)
            put("currency","USD")
            put("plan",JSONObject(payload))
        }.toString()
    }

    fun decode(text: String): Plan {
        require(text.toByteArray(Charsets.UTF_8).size<=MAX_BACKUP_BYTES)
        val root=JSONObject(text)
        require(root.opt("format")=="eden-ledger-backup" && (root.opt("version")==1 || root.opt("version")==2 || root.opt("version")==3 || root.opt("version")==4 || root.opt("version")==5 || root.opt("version")==6 || root.opt("version")==7) && root.opt("currency")=="USD")
        val payload=root.getJSONObject("plan")
        // Full backups must include occurrence history, even if empty.
        require(payload.has("adjustments"))
        val plan=when(root.opt("version")){1->PlanCodec.decodeLegacy(payload.toString());2->PlanCodec.decodeV2(payload.toString());3->PlanCodec.decodeV3(payload.toString());4->PlanCodec.decodeV4(payload.toString());5->PlanCodec.decodeV5(payload.toString());6->PlanCodec.decodeV6(payload.toString());else->PlanCodec.decode(payload.toString())}
        encode(plan) // reject a plan that cannot fit into the on-device record
        return plan
    }

    fun read(input: InputStream): Plan = decode(readImportText(input,MAX_BACKUP_BYTES))
}

internal fun previousPlan(directory: File): ReadResult<Plan> = planStore(directory,PREVIOUS_PLAN).read()

/** A restore first persists the existing readable plan in an independent atomic record.
 * If this step fails, do not replace the current record. Restoring the previous plan
 * uses the same route (swap). Call only on the serialized storage worker.
 */
internal fun restorePlan(directory: File,next: Plan): WriteStatus {
    try { BackupCodec.encode(next) } catch(_:Exception) { return WriteStatus.INVALID }
    val active=planStore(directory)
    val current=active.read()
    if(current.status!=ReadStatus.OK && current.status!=ReadStatus.EMPTY)return WriteStatus.BLOCKED
    val previous=planStore(directory,PREVIOUS_PLAN)
    val result=previous.write(current.value)
    if(result!=WriteStatus.OK)return result
    val verified=previous.read()
    if(verified.status!=ReadStatus.OK || PlanCodec.encode(verified.value)!=PlanCodec.encode(current.value))
        return WriteStatus.UNAVAILABLE
    return active.write(next)
}

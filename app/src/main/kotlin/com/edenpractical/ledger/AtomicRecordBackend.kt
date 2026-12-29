package com.edenpractical.ledger

import android.util.AtomicFile
import com.edenpractical.ledger.core.RecordBackend
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** Serialize AtomicFile access across activity/widget/backend instances in this process. No cross-process locking or encryption. */
class AtomicRecordBackend(private val file: File) : RecordBackend {
    private val atomic = AtomicFile(file)
    private companion object { val fileAccess = Any() }
    override fun read(maxBytes: Int): ByteArray? = synchronized(fileAccess) {
        val input = try { atomic.openRead() } catch (e: FileNotFoundException) {
            if (!file.exists() && !File(file.path + ".bak").exists() && !File(file.path + ".new").exists()) return@synchronized null
            throw e
        }
        input.use {
            val bytes = ByteArray(maxBytes + 1)
            var total = 0
            while (total < bytes.size) {
                val n = it.read(bytes, total, bytes.size - total)
                if (n < 0) break
                if (n == 0) throw IOException("No read progress")
                total += n
            }
            bytes.copyOf(total)
        }
    }
    override fun replace(bytes: ByteArray) { synchronized(fileAccess) {
        val output = atomic.startWrite()
        try { output.write(bytes); atomic.finishWrite(output) }
        catch (e: Exception) { atomic.failWrite(output); throw e }
        // AtomicFile can log a rename/sync failure without throwing. Verify visible bytes.
        if (read(bytes.size)?.contentEquals(bytes) != true) throw IOException("Write readback mismatch")
    } }
}

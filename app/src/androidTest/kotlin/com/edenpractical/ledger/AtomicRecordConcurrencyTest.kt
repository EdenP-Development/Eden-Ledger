package com.edenpractical.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AtomicRecordConcurrencyTest {
    @Test fun independentBackendsNeverInterruptAnActiveReplacement(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(context.packageName.endsWith(".debug"))
        val file=File(context.cacheDir,"atomic-concurrency-"+UUID.randomUUID())
        val writer=AtomicRecordBackend(file)
        val reader=AtomicRecordBackend(file)
        val size=128*1024
        val first=ByteArray(size){0x17.toByte()}
        val second=ByteArray(size){0x59.toByte()}
        val pool=Executors.newFixedThreadPool(2)
        val start=CountDownLatch(1)
        try {
            writer.replace(first)
            val writing=pool.submit {
                start.await()
                repeat(40){writer.replace(if(it%2==0)second else first)}
                writer.replace(second)
            }
            val reading=pool.submit {
                start.await()
                repeat(160){
                    val bytes=reader.read(size)
                    assertNotNull(bytes)
                    assertTrue("Reader saw incomplete or unexpected record",bytes!!.contentEquals(first)||bytes.contentEquals(second))
                }
            }
            start.countDown()
            writing.get(45,TimeUnit.SECONDS)
            reading.get(45,TimeUnit.SECONDS)
            assertArrayEquals(second,reader.read(size))
            assertFalse(File(file.path+".new").exists())
        }finally{
            pool.shutdownNow()
            if(pool.awaitTermination(10,TimeUnit.SECONDS)){
                file.delete();File(file.path+".bak").delete();File(file.path+".new").delete()
            }
        }
    }
}

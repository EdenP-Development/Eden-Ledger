package com.edenpractical.ledger

import android.graphics.Bitmap
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream

/** Synthetic debug instrumentation only. Send PNG bytes over shell stdin, not MediaStore or run-as. */
internal object QaCapture{
    fun write(bitmap:Bitmap,name:String){
        val test=InstrumentationRegistry.getInstrumentation()
        check(test.targetContext.packageName=="com.edenpractical.ledger.debug")
        require(name.matches(Regex("[a-z0-9-]+[.]png")))
        if(Build.VERSION.SDK_INT<34)error("QA capture requires the API 34+ verification emulator")
        val bytes=ByteArrayOutputStream().apply{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,this))}.toByteArray()
        check(bytes.isNotEmpty())
        val path="/data/local/tmp/eden-ledger-visual/$name"
        // UiAutomation executes an argv-style command; do not depend on shell metacharacters or app-private path access.
        val pipes=test.uiAutomation.executeShellCommandRwe("dd of=$path bs=4096")
        val failure=runCatching{ParcelFileDescriptor.AutoCloseOutputStream(pipes[1]).use{it.write(bytes)}}.exceptionOrNull()
        val stdout=ParcelFileDescriptor.AutoCloseInputStream(pipes[0]).bufferedReader().use{it.readText().trim()}
        val stderr=ParcelFileDescriptor.AutoCloseInputStream(pipes[2]).bufferedReader().use{it.readText().trim()}
        check(failure==null){"QA capture stdin failed for $name: $failure; $stderr"}
        val size=ParcelFileDescriptor.AutoCloseInputStream(test.uiAutomation.executeShellCommand("wc -c $path")).bufferedReader().use{it.readText().trim()}
        check(size.split(Regex("\\s+")).firstOrNull()?.toLongOrNull()==bytes.size.toLong()){
            "QA capture transfer failed for $name: expected ${bytes.size} bytes, wc=$size; stdout=$stdout; stderr=$stderr"
        }
    }
}

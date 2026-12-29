package com.edenpractical.ledger

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Synthetic debug instrumentation only. Copy while the app is still installed;
 * shell-owned output avoids MediaStore ownership/URI permission races and the user gallery. */
internal object QaCapture{
    fun write(bitmap:Bitmap,name:String){
        val test=InstrumentationRegistry.getInstrumentation()
        val context=test.targetContext
        check(context.packageName=="com.edenpractical.ledger.debug")
        require(name.matches(Regex("[a-z0-9-]+[.]png")))
        val temp=File.createTempFile("ledger-qa-",".png",context.cacheDir)
        try{
            temp.outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
            val expected=temp.length()
            check(expected>0L)
            val path="/data/local/tmp/eden-ledger-visual/$name"
            val command="mkdir -p /data/local/tmp/eden-ledger-visual && run-as ${context.packageName} cat cache/${temp.name} > $path && wc -c < $path"
            val result=ParcelFileDescriptor.AutoCloseInputStream(test.uiAutomation.executeShellCommand(command)).bufferedReader().use{it.readText().trim()}
            check(result.toLongOrNull()==expected){"QA capture transfer failed for $name: expected $expected bytes, shell said $result"}
        }finally{temp.delete()}
    }
}

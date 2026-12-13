package com.dctcinema.nativebeta

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Capture only the isolated test screens. Never capture a real signed-in account or vault. */
internal object VisualEvidence {
    fun capture(name:String) {
        require(Regex("[a-z0-9-]+").matches(name))
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val directory=File(instrumentation.targetContext.filesDir,"visual-evidence")
        check(directory.isDirectory||directory.mkdirs())
        val bitmap=instrumentation.uiAutomation.takeScreenshot() ?: error("Screenshot unavailable")
        try {
            File(directory,"$name.png").outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        } finally {
            bitmap.recycle()
        }
    }
}

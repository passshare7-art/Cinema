package com.dctcinema.nativebeta

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Capture only the isolated test screens. Never capture a real signed-in account or vault. */
internal object VisualEvidence {
    fun capture(name:String,image:ImageBitmap) {
        require(Regex("[a-z0-9-]+").matches(name))
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val directory=File(instrumentation.targetContext.filesDir,"visual-evidence")
        check(directory.isDirectory||directory.mkdirs())
        val bitmap=image.asAndroidBitmap()
        try {
            File(directory,"$name.png").outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        } finally {
            bitmap.recycle()
        }
    }
}

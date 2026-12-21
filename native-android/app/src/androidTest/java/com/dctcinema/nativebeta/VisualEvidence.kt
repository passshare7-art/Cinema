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
            // An activity capture behind a dialog can be a valid PNG with no content.
            val sample = Bitmap.createScaledBitmap(bitmap, 64, 64, true)
            val readable = if (sample.config == Bitmap.Config.HARDWARE) sample.copy(Bitmap.Config.ARGB_8888, false) else sample
            try {
                val pixels = IntArray(64 * 64)
                readable.getPixels(pixels, 0, 64, 0, 0, 64, 64)
                check(pixels.distinct().size > 8) { "Blank or empty synthetic screenshot for $name" }
            } finally {
                if (readable !== sample) readable.recycle()
                if (sample !== bitmap) sample.recycle()
            }
            File(directory,"$name.png").outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        } finally {
            bitmap.recycle()
        }
    }
}

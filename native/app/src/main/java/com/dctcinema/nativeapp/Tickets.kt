package com.dctcinema.nativeapp

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await
import java.io.File
import java.time.LocalDate
import java.util.Locale

val formats = listOf("Standard","IMAX","Premium","4DX","Dolby","Recliner")
val genres = listOf("Action","Adventure","Animation","Comedy","Crime","Drama","Fantasy",
    "Horror","Romance","Sci-Fi","Thriller","Biopic","Other")
val genreIds = mapOf(28 to "Action",12 to "Adventure",16 to "Animation",35 to "Comedy",
    80 to "Crime",18 to "Drama",14 to "Fantasy",27 to "Horror",10749 to "Romance",
    878 to "Sci-Fi",53 to "Thriller",36 to "Biopic",9648 to "Thriller",10752 to "Drama",37 to "Action")

data class Ticket(val title: String = "", val cinema: String = "", val date: String = "",
    val time: String = "", val seats: String = "", val bookingId: String = "",
    val platform: String = "", val format: String = "", val original: String = "", val paid: String = "")

// Only suggest posters and genres. A match must never reuse the old visit ID,
// booking reference, seats, price or review.
fun localMatches(query: String, visits: List<Visit>): List<Visit> {
    fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    val needle = key(query)
    if (needle.length !in 2..100) return emptyList()
    return visits.asSequence().filter { it.visible }.map { it to key(it.title) }
        .filter { needle in it.second }
        .sortedBy { (_,title) -> when {
            title == needle -> 0
            title.startsWith(needle) -> 1
            else -> 2
        } }.distinctBy { it.second to it.first.poster }.take(4).map { it.first }.toList()
}

object TicketParser {
    private val months = "jan feb mar apr may jun jul aug sep oct nov dec".split(" ")
    fun parse(text: String): Ticket {
        val lines = text.lineSequence().map { it.trim().replace(Regex("[ \\t]+")," ") }.filter { it.isNotEmpty() }.toList()
        val all = lines.joinToString("\n")
        fun find(pattern: String) = Regex(pattern,RegexOption.IGNORE_CASE).find(all)
        fun captured(pattern: String) = find(pattern)?.groupValues?.get(1).orEmpty().trim()
        val platform = when {
            find("book\\s*my\\s*show|\\bbms\\b|m-ticket") != null -> "BookMyShow"
            find("paytm") != null -> "Paytm"
            find("district") != null -> "District"
            find("ticket\\s*new") != null -> "TicketNew"
            else -> "Other"
        }
        val cinema = lines.firstOrNull { Regex("(?i)\\b(pvr|inox|cin[eé]polis|miraj|rajhans|moviemax|movie ?time|carnival|cinemax|mukta|ags cinemas|sathyam|wave cinemas|gold cinema)\\b").containsMatchIn(it) }
            ?: captured("(?:venue|cinema|theatre)\\s*[:-]\\s*([^\\n]+)")
        val title = captured("(?m)^(?:movie(?: name| title)?|film|tickets? for|booking for)\\s*[:\\-]? +([^\\n|]{2,80})")
            .ifEmpty { lines.firstOrNull { line ->
                line != cinema && line.length in 3..80 && line.count(Char::isLetter) >= 3 &&
                    !Regex("(?i)ticket|book|paytm|district|screen|seat|audi|confirmed|amount|:|₹|\\b20\\d\\d\\b").containsMatchIn(line)
            }.orEmpty() }.replace(Regex("(?i)\\s+\\(?(?:U/A|UA|U|A|2D|3D)\\)?$"),"")
        val format = listOf("i\\s*max" to "IMAX","m?x?4\\s*d\\s*x" to "4DX","dolby" to "Dolby",
            "screen\\s*x|laser|onyx|ice|d-?box" to "Premium","recliner|luxe" to "Recliner",
            "3d" to "Premium","2d" to "Standard").firstOrNull { find("\\b(${it.first})\\b") != null }?.second.orEmpty()
        val stamp = find("\\b(20\\d\\d|\\d{1,2})[./ -](\\d{1,2}|[a-z]{3,9})[./ ,\\-]+(20\\d\\d|\\d{1,2})\\b")
        val date = stamp?.groupValues?.let { g -> runCatching {
            val month = g[2].toIntOrNull() ?: (months.indexOf(g[2].take(3).lowercase()) + 1)
            val first = g[1].length == 4
            val year = g[if (first) 1 else 3].toInt()
            require(year in 2000..2099)
            LocalDate.of(year,month,g[if (first) 3 else 1].toInt()).toString()
        }.getOrNull() }.orEmpty()
        val time = find("\\b([01]?\\d|2[0-3]):([0-5]\\d)[ ]*(am|pm)?\\b")?.groupValues?.let { g ->
            val h = g[1].toInt()
            val hr = when (g[3].lowercase()) { "pm" -> h % 12 + 12; "am" -> h % 12; else -> h }
            "%02d:${g[2]}".format(Locale.US,hr)
        }.orEmpty()
        val seats = captured("(?:seats?(?:\\(s\\)| numbers?| no| details)?|balcony|gold|platinum)\\s*[:#-]?\\s*((?:[a-z]{0,3}[ -]?\\d{1,3}[ ,;&]*)+)")
            .uppercase().replace("-","").trimEnd(',', ' ')
        val booking = captured("(?:booking\\s*(?:id|no|ref(?:erence)?)|order id|transaction id|confirmation no)\\s*[:#-]?\\s*([a-z0-9-]{5,40})")
        fun amount(label: String) = captured("(?m)^(?:$label)\\s*[:=-]?\\s*(?:₹|rs\\.?|inr)?\\s*([0-9,]+(?:\\.\\d{1,2})?)\\b").replace(",","")
        return Ticket(title, cinema, date, time, seats, booking,platform,format,
            amount("original(?: ticket)? price|ticket (?:price|amount)|base fare|face value|sub ?total|total ticket price"),
            amount("total amount paid|amount paid|grand total|net payable|total payable|booking amount|final amount|paid amount|total paid|amount payable|order total|total|payable"))
    }
}

fun readBounded(context: Context, uri: Uri, max: Int): ByteArray =
    requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(32768)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            require(out.size() + count <= max) { "File too large" }
            out.write(buffer,0,count)
        }
        out.toByteArray()
    }

fun decodePhoto(bytes: ByteArray, limit: Int): Bitmap {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
    require(opts.outWidth > 0 && opts.outHeight > 0)
    opts.inJustDecodeBounds = false
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > limit) {
        opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
    }
    val img = requireNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts))
    val angle = ExifInterface(bytes.inputStream()).rotationDegrees
    return if (angle == 0) img else Bitmap.createBitmap(img,0,0,img.width,img.height,
        Matrix().apply { postRotate(angle.toFloat()) },true).also { if (it !== img) img.recycle() }
}

fun photoUri(context: Context, uri: Uri, limit: Int, square: Boolean = false): String {
    val image = decodePhoto(readBounded(context,uri,10 * 1024 * 1024),limit * 2)
    val side = minOf(image.width,image.height)
    val crop = if (square) Bitmap.createBitmap(image,(image.width-side)/2,(image.height-side)/2,side,side) else image
    val scale = minOf(1f,limit.toFloat()/maxOf(crop.width,crop.height))
    val scaled = Bitmap.createScaledBitmap(crop,(crop.width*scale).toInt().coerceAtLeast(1),(crop.height*scale).toInt().coerceAtLeast(1),true)
    val out = java.io.ByteArrayOutputStream()
    check(scaled.compress(Bitmap.CompressFormat.JPEG,80,out))
    setOf(scaled,crop,image).forEach { it.recycle() }
    return "data:image/jpeg;base64," + out.toByteArray().base64()
}

suspend fun scanTicket(context: Context, uri: Uri): Ticket {
    val bytes = readBounded(context,uri,20*1024*1024)
    val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    suspend fun recognize(bitmap: Bitmap): String {
        try {
            return client.process(InputImage.fromBitmap(bitmap,0)).await().text
        } finally { bitmap.recycle() }
    }
    try {
        val text = if (bytes.take(5).toByteArray().contentEquals("%PDF-".toByteArray())) {
            val file = File.createTempFile("ticket",".pdf",context.cacheDir)
            try {
                file.writeBytes(bytes)
                ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { doc ->
                        (0 until minOf(doc.pageCount,2)).map { index ->
                            doc.openPage(index).use { page ->
                                val scale = 2300f/maxOf(page.width,page.height)
                                val image = Bitmap.createBitmap((scale*page.width).toInt(),(scale*page.height).toInt(),Bitmap.Config.ARGB_8888)
                                image.eraseColor(Color.WHITE)
                                page.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                image
                            }.let { recognize(it) }
                        }.joinToString("\n")
                    }
                }
            } finally { file.delete() }
        } else recognize(decodePhoto(bytes,2600))
        return TicketParser.parse(text)
    } finally { client.close() }
}

package com.dctcinema.nativebeta

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class TicketScannerUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun readsSyntheticImageAndMultipagePdfAndShowsReview() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File(context.cacheDir, "synthetic-ticket-scanner").apply { mkdirs() }
        val header = listOf(
            "BookMyShow", "YOUR TICKET", "Movie: Synthetic Feature", "PVR Cedar House",
            "Reference printed 2026-12-01", "Show Date: 16 Dec 2026", "Show Time: 7:30 PM",
            "Format: IMAX", "Seats: C12, C13", "Booking ID: REF40925"
        )
        val prices = listOf("Original Ticket Price: INR 250.00", "Amount Paid: INR 175.00")
        val png = File(fixture, "sample.png")
        val pdf = File(fixture, "sample.pdf")
        val (imageTicket, pdfTicket) = try {
            val bitmap = Bitmap.createBitmap(980, 860, Bitmap.Config.ARGB_8888)
            try {
                drawTicket(Canvas(bitmap), 980, 860, header + prices, 38f)
                png.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                bitmap.recycle()
            }
            val document = PdfDocument()
            try {
                listOf(header, prices).forEachIndexed { index, lines ->
                    val page = document.startPage(PdfDocument.PageInfo.Builder(620, 740, index + 1).create())
                    drawTicket(page.canvas, 620, 740, lines, 27f)
                    document.finishPage(page)
                }
                pdf.outputStream().use { document.writeTo(it) }
            } finally {
                document.close()
            }
            runBlocking {
                val image = withTimeout(45_000) { NativeTicketScanner.read(context, Uri.fromFile(png)) }
                val document = withTimeout(45_000) { NativeTicketScanner.read(context, Uri.fromFile(pdf)) }
                image to document
            }
        } finally {
            png.delete()
            pdf.delete()
            fixture.delete()
        }
        mapOf("PNG" to imageTicket, "PDF" to pdfTicket).forEach { (format, ticket) ->
            assertEquals(format, "Synthetic Feature", ticket.title)
            assertEquals(format, "PVR Cedar House", ticket.cinema)
            assertEquals(format, "2026-12-16", ticket.date)
            assertEquals(format, "19:30", ticket.time)
            assertEquals(format, "IMAX", ticket.format)
            assertEquals(format, "C12, C13", ticket.seats)
            assertEquals(format, "REF40925", ticket.bookingId)
            assertEquals(format, "BookMyShow", ticket.platform)
            assertEquals(format, "250.00", ticket.original?.setScale(2)?.toPlainString())
            assertEquals(format, "175.00", ticket.paid?.setScale(2)?.toPlainString())
        }
        assertNull(TicketParser.parse("Amount Paid\nINR 99999999.00").paid)
        rule.setContent {
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                Surface(Modifier.fillMaxSize().dctBackdrop(false), color = androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = DctForeground) {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 48.dp)) { TicketScanReview(pdfTicket) }
                }
            }
        }
        rule.onNodeWithText("Detected 10 details from BookMyShow").assertIsDisplayed()
        rule.onNodeWithText("Original ₹250 · Paid ₹175").assertIsDisplayed()
        VisualEvidence.capture("screening-scan-review", rule.onRoot().captureToImage())
    }

    private fun drawTicket(canvas: Canvas, width: Int, height: Int, lines: List<String>, fontSize: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.color = Color.BLACK
        paint.textSize = fontSize
        paint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        lines.forEachIndexed { index, line ->
            canvas.drawText(line, 32f, 60f + index * (fontSize + 17f), paint)
        }
    }
}

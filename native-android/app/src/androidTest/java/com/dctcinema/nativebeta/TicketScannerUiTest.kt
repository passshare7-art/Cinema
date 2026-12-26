package com.dctcinema.nativebeta

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.YearMonth

@RunWith(AndroidJUnit4::class)
class TicketScannerUiTest {
    @get:Rule val rule = createComposeRule()

    private val header = listOf(
        "BookMyShow", "YOUR TICKET", "Movie: Synthetic Feature", "PVR Cedar House",
        "Reference printed 2026-12-01", "Show Date: 16 Dec 2026", "Show Time: 7:30 PM",
        "Format: IMAX", "Seats: C12, C13", "Booking ID: REF40925"
    )
    private val prices = listOf("Original Ticket Price: INR 250.00", "Amount Paid: INR 175.00")

    private fun writePng(png: File, lines: List<String> = header) {
        val bitmap = Bitmap.createBitmap(980, 860, Bitmap.Config.ARGB_8888)
        try {
            drawTicket(Canvas(bitmap), 980, 860, lines + prices, 38f)
            png.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun readsSyntheticImageAndMultipagePdf() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File(context.cacheDir, "synthetic-ticket-scanner").apply { mkdirs() }
        val png = File(fixture, "sample.png")
        val pdf = File(fixture, "sample.pdf")
        val (imageTicket, pdfTicket) = try {
            writePng(png)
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
    }

    @Test fun scanFillsEditorAndPreservesDraftOnPickerCancellation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val png = File.createTempFile("synthetic-screening-", ".png", context.cacheDir)
        val launches = mutableListOf<Intent>()
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
                ) {
                    // Exercise the real OpenDocument intent and result parsing without opening device storage.
                    launches += contract.createIntent(context, input)
                    if (launches.size == 2) {
                        dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(Uri.fromFile(png)))
                    } else {
                        dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                    }
                }
            }
        }
        val session = Session("00000000-0000-0000-0000-000000000000", "synthetic@example.invalid", "", "", 0L)
        val lookups = mutableListOf<String>()
        val pending = CompletableDeferred<List<MovieHit>>()
        val saves = mutableListOf<MovieDraft>()
        try {
            // Match the browser fixture. The separate OCR regression also includes a conflicting print date.
            writePng(png, header.filterNot { it.startsWith("Reference printed") })
            rule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                        MovieEditor(session, null, YearMonth.of(2026, 12), busy = false, serverError = "",
                            scanOnOpen = true, onClose = {}, onSave = { draft, _ -> saves.add(draft) },
                            searchMovies = { _, query -> lookups.add(query); pending.await() })
                    }
                }
            }
            val upload = rule.onNodeWithText("Upload Ticket / Scan Now")
            upload.assertIsDisplayed().assertIsEnabled()
            rule.onNodeWithTag("ticket-scan-review").assertDoesNotExist()
            rule.runOnIdle {
                assertEquals(Intent.ACTION_OPEN_DOCUMENT, launches.single().action)
                assertEquals(setOf("image/*", "application/pdf"),
                    launches.single().getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toSet())
                assertEquals(0, lookups.size)
            }
            upload.performClick()
            rule.waitUntil(timeoutMillis = 60_000) {
                rule.onAllNodesWithTag("ticket-scan-review").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Synthetic Feature").assertIsDisplayed().assertIsEnabled()
            rule.onNodeWithTag("save-screening").assertIsEnabled()
            rule.runOnIdle {
                assertEquals(2, launches.size)
                assertEquals(listOf("Synthetic Feature"), lookups)
                assertEquals(0, saves.size)
                pending.complete(emptyList())
            }
            rule.onNodeWithText("No poster matches.").assertExists()
            rule.onNodeWithText("Detected 10 details from BookMyShow").assertIsDisplayed()
            rule.onNodeWithText("Original ₹250 · Paid ₹175").assertIsDisplayed()
            val dialog = rule.onNode(isDialog(), useUnmergedTree = true)
            VisualEvidence.capture("screening-scan-review", dialog.captureToImage())
            upload.assertIsEnabled().performClick()
            rule.onNodeWithText("IMAX").performScrollTo().assertIsSelected()
            rule.onNodeWithText("YOUR SAVINGS").performScrollTo()
            rule.onNodeWithText("₹75").assertIsDisplayed()
            VisualEvidence.capture("screening-scan-receipt", dialog.captureToImage())
            rule.runOnIdle {
                assertEquals(3, launches.size)
                assertEquals(0, saves.size)
            }
            rule.onNodeWithTag("save-screening").performClick()
            rule.runOnIdle {
                val draft = saves.single()
                assertEquals("Synthetic Feature", draft.title)
                assertEquals("PVR Cedar House", draft.cinema)
                assertEquals("2026-12-16", draft.date)
                assertEquals("19:30", draft.time)
                assertEquals("IMAX", draft.format)
                assertEquals("C12, C13", draft.seats)
                assertEquals("REF40925", draft.bookingId)
                assertEquals("BookMyShow", draft.platform)
                assertEquals("250.00", draft.original.toPlainString())
                assertEquals("175.00", draft.paid.toPlainString())
            }
        } finally {
            pending.cancel()
            png.delete()
        }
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

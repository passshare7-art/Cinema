package com.dctcinema.nativebeta

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.YearMonth
import java.time.LocalDate
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeShellUiTest {
    @get:Rule val rule=createComposeRule()

    @Test fun signUpKeepsEmailAndClearsPasswordAndFocusWhenSwitchingModes() {
        val submitted = mutableListOf<List<String>>()
        rule.setContent {
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                AuthScreen(busy = false, status = "") { email, password, mode, name ->
                    submitted += listOf(email, password, mode, name)
                }
            }
        }
        val email = rule.onNodeWithTag("auth-field-email")
        val password = rule.onNodeWithTag("auth-field-password")
        val submit = rule.onNodeWithTag("auth-submit")
        email.performTextInput("tester@example.invalid")
        password.performScrollTo().performTextInput("test-pass")
        rule.onNodeWithText("Show").performScrollTo().performClick()
        password.assertTextContains("test-pass")
        rule.onNodeWithText("Create account").performScrollTo().performClick()

        rule.onNodeWithTag("auth-title").assertTextEquals("Create your account")
        email.assertTextContains("tester@example.invalid").assertIsNotFocused()
        password.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        password.assertIsNotFocused()
        rule.onNodeWithText("Show").assertExists()
        submit.assertIsNotEnabled()
        rule.onNodeWithTag("auth-field-your name").performScrollTo().performTextInput("Cinema Tester")
        password.performScrollTo().performTextInput("short")
        submit.assertIsNotEnabled()
        password.performTextReplacement("test-pass")
        submit.performScrollTo().assertIsEnabled().performClick()
        password.assertIsNotFocused()
        rule.runOnIdle {
            assertEquals(listOf(listOf("tester@example.invalid", "test-pass", "register", "Cinema Tester")), submitted)
        }
        rule.onNodeWithText("Back to sign in").performScrollTo().performClick()
        rule.onNodeWithTag("auth-title").assertTextEquals("Sign in")
        email.assertTextContains("tester@example.invalid").assertIsNotFocused()
    }

    @Test fun compactSignInShowsPrivacyFooterAndOpensRecovery() {
        val submitted = mutableListOf<Triple<String, String, String>>()
        rule.setContent {
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                AuthScreen(busy = false, status = "") { email, password, mode, _ ->
                    submitted += Triple(email, password, mode)
                }
            }
        }
        val footer = rule.onNodeWithTag("auth-privacy")
        footer.assertIsDisplayed()
        val rootBottom = rule.onRoot().getUnclippedBoundsInRoot().bottom
        check(footer.getUnclippedBoundsInRoot().bottom <= rootBottom - 12.dp) {
            "The privacy footer must fit inside the sign-in viewport."
        }
        rule.onNodeWithText("Forgot password?").performScrollTo().performClick()
        rule.onNodeWithText("Reset your password").assertIsDisplayed()
        rule.onNodeWithTag("auth-field-password").assertDoesNotExist()
        VisualEvidence.capture("auth-recovery", rule.onRoot().captureToImage())
        rule.onNodeWithTag("auth-field-email").performTextInput("tester@example.invalid")
        rule.onNodeWithTag("auth-field-email").assertTextContains("tester@example.invalid")
        rule.onNodeWithTag("auth-submit").assertIsEnabled().performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(listOf(Triple("tester@example.invalid", "", "recover")), submitted)
        }
    }

    @Test fun fourSlotNavigationPreservesAllActions() {
        var choice=""
        rule.setContent {
            var selected by remember { mutableStateOf("Home") }
            MaterialTheme(colorScheme=dctColorScheme(false),typography=DctTypography) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    CinemaTabBar(selected,false){ choice=it; if(it!="Add")selected=it }
                }
            }
        }
        rule.onNodeWithContentDescription("Home").assertIsDisplayed()
        rule.onNodeWithContentDescription("Masterpiece").performClick()
        rule.runOnIdle { assertEquals("Masterpiece",choice) }
        rule.onNodeWithContentDescription("Insights").performClick()
        rule.runOnIdle { assertEquals("Insights",choice) }
        rule.onNodeWithContentDescription("Add movie").performClick()
        rule.runOnIdle { assertEquals("Add",choice) }
        rule.onNodeWithContentDescription("Gift Cards").assertDoesNotExist()
        rule.onNodeWithContentDescription("Home").performClick()
        rule.runOnIdle { assertEquals("Home",choice) }
        rule.onNodeWithContentDescription("Home").assertIsSelected()
        rule.onNodeWithContentDescription("Insights").assertIsNotSelected()
    }

    @Test fun addScreeningSheetRoutesScannerAndManual() {
        var choice = ""
        val acceptsNewScreening = mutableStateOf(false)
        val visible = mutableStateOf(true)
        rule.setContent {
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                Box(Modifier.fillMaxSize().dctBackdrop(false)) {
                    if (visible.value) AddScreeningSheet(
                        enabled = acceptsNewScreening.value,
                        close = { choice = "close"; visible.value = false },
                        scan = { choice = "scan" },
                        manual = { choice = "manual" }
                    )
                }
            }
        }
        val scan = rule.onNodeWithText("SCAN CINEMA TICKET")
        val manual = rule.onNodeWithText("ADD MANUALLY")
        scan.assertIsDisplayed().assertIsNotEnabled()
        manual.assertIsDisplayed().assertIsNotEnabled()
        rule.runOnIdle { acceptsNewScreening.value = true }
        scan.assertIsEnabled()
        manual.assertIsEnabled()
        rule.waitForIdle()
        VisualEvidence.capture("add-screening", rule.onNode(isDialog(), useUnmergedTree = true).captureToImage())
        scan.performClick()
        rule.runOnIdle { assertEquals("scan", choice) }
        manual.performClick()
        rule.runOnIdle { assertEquals("manual", choice) }
        rule.onNodeWithContentDescription("Close add screening").assertIsDisplayed().performClick()
        scan.assertDoesNotExist()
        rule.runOnIdle { assertEquals("close", choice) }
    }

    @Test fun screeningEditorValidatesNewTitleAndPreservesAnExistingDraft() {
        val fake = Session("00000000-0000-0000-0000-000000000000", "synthetic@example.invalid", "", "", 0L)
        val visit = Screening("501", "Synthetic Matinee", "2025-11-14", "Synthetic Auditorium", "IMAX",
            "", true, 135.50, 64.50, false, 4.5, "Drama", "15:30", "A12", "TEST-501", "Synthetic Desk", "{}", "")
        val edit = mutableStateOf(false)
        var result: Pair<MovieDraft, Long>? = null
        rule.setContent {
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                key(edit.value) {
                    MovieEditor(fake, visit.takeIf { edit.value }, YearMonth.of(2025, 11),
                        busy = false, serverError = "", scanOnOpen = false, onClose = {}, onSave = { draft, id -> result = draft to id })
                }
            }
        }
        rule.onNodeWithText("Add a screening").assertIsDisplayed()
        rule.onNodeWithText("OFFICIAL ARTWORK").assertIsDisplayed()
        rule.onNodeWithText("Upload Ticket / Scan Now").assertIsDisplayed()
        rule.onNodeWithText("Find movie / poster").assertIsNotEnabled()
        rule.waitForIdle()
        VisualEvidence.capture("screening-editor", rule.onNode(isDialog(), useUnmergedTree = true).captureToImage())
        rule.onNodeWithTag("save-screening").performClick()
        rule.onNodeWithText("Enter the movie name.").assertIsDisplayed()
        rule.runOnIdle { assertEquals(null, result); edit.value = true }
        rule.onNodeWithText("Edit screening").assertIsDisplayed()
        rule.onNodeWithText("IMAX").performScrollTo().assertIsSelected()
        rule.onNodeWithText("Dolby").performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
        rule.onNodeWithText("IMAX").assertIsNotSelected()
        rule.onNodeWithTag("projection-formats").performScrollTo()
        VisualEvidence.capture("screening-formats", rule.onNode(isDialog(), useUnmergedTree = true).captureToImage())
        rule.onNodeWithText("YOUR SAVINGS").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("₹64.5").assertIsDisplayed()
        VisualEvidence.capture("screening-receipt", rule.onNode(isDialog(), useUnmergedTree = true).captureToImage())
        rule.onNodeWithTag("screening-genre").performScrollTo().performClick()
        rule.onNodeWithText("Action").performClick()
        rule.onNodeWithTag("screening-genre").assert(hasText("Action"))
        rule.onNodeWithText("Clear rating").performScrollTo().performClick()
        rule.onNodeWithText("Not rated").assertExists()
        val fourthStar = rule.onNodeWithTag("rating-star-4")
        fourthStar.performScrollTo().performTouchInput { click(center.copy(x = center.x + center.x / 2f)) }
        rule.onNodeWithText("4.0 / 5.0").assertIsDisplayed()
        fourthStar.performTouchInput { click(center.copy(x = center.x / 2f)) }
        rule.onNodeWithText("3.5 / 5.0").assertIsDisplayed()
        rule.onNodeWithContentDescription("Masterpiece Vault").performScrollTo().assertIsOn().performClick().assertIsOff()
        rule.onNodeWithContentDescription("Masterpiece Vault").performClick().assertIsOn()
        rule.onNodeWithTag("screening-rating").performScrollTo()
        VisualEvidence.capture("screening-rating", rule.onNode(isDialog(), useUnmergedTree = true).captureToImage())
        rule.onNodeWithTag("save-screening").performClick()
        rule.runOnIdle {
            val (draft, id) = checkNotNull(result)
            assertEquals(501L, id)
            assertEquals(visit.title, draft.title)
            assertEquals(visit.date, draft.date)
            assertEquals("Dolby", draft.format)
            assertEquals("200.00", draft.original.toPlainString())
            assertEquals("135.50", draft.paid.toPlainString())
            assertEquals(visit.bookingId, draft.bookingId)
            assertEquals("Action", draft.genre)
            assertEquals(3.5, checkNotNull(draft.rating), 0.0)
            assertEquals(true, draft.masterpiece)
            assertEquals(false, draft.posterChanged)
        }
    }

    @Test fun screeningDetailsShowsTicketAndRoutesActions() {
        val visit = Screening("501", "Synthetic Matinee", "2025-11-14", "Synthetic Auditorium", "IMAX",
            "", true, 135.50, 64.50, false, 3.5, "Action", "15:30", "A12", "TEST-501", "Synthetic Desk", "{}", "")
        val visible = mutableStateOf(true)
        var choice = ""
        rule.setContent {
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                Box(Modifier.fillMaxSize().dctBackdrop(false)) {
                    if (visible.value) MovieDetails(visit, { visible.value = false },
                        { choice = "edit" }, { choice = "delete" }, { choice = "review" })
                }
            }
        }
        rule.onNodeWithText(visit.title).assertIsDisplayed()
        rule.onNodeWithText("₹135.5").assertIsDisplayed()
        rule.onNodeWithText("₹200").assertIsDisplayed()
        rule.onNodeWithText("₹64.5").assertIsDisplayed()
        rule.waitForIdle()
        VisualEvidence.capture("screening-details", rule.onNode(isDialog(), useUnmergedTree = true).captureToImage())
        rule.onNodeWithText(visit.bookingId).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Manage Masterpiece").performScrollTo().performClick()
        rule.runOnIdle { assertEquals("edit", choice) }
        rule.onNodeWithText("Write a review").performScrollTo().performClick()
        rule.runOnIdle { assertEquals("review", choice) }
        rule.onNodeWithText("Delete movie").performScrollTo().performClick()
        rule.runOnIdle { assertEquals("delete", choice) }
        rule.onNodeWithContentDescription("Close screening details").performClick()
        rule.onNodeWithText(visit.title).assertDoesNotExist()
    }

    @Test fun personalReviewUsesHalfStarsAndKeepsDiaryRatingIndependent() {
        val prior = JSONObject().put("review", JSONObject()
            .put("story", 3.5).put("text", "A synthetic review").put("highlight", "Synthetic highlight"))
        val visit = Screening("501", "Synthetic Matinee", "2025-11-14", "Synthetic Auditorium", "IMAX",
            "", true, 135.50, 64.50, false, 3.5, "Action", "15:30", "A12", "TEST-501", "Synthetic Desk", prior.toString(), "")
        var saved: JSONObject? = null
        val visible = mutableStateOf(true)
        rule.setContent {
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                if (visible.value) NativeReview(visit, false, "", { visible.value = false }) { saved = it }
            }
        }
        rule.onNodeWithText("YOUR PERSONAL REVIEW").assertIsDisplayed()
        rule.onNodeWithText("Save review").performClick()
        rule.onNodeWithText("Please choose your overall rating before saving.").assertIsDisplayed()
        rule.runOnIdle { assertEquals(null, saved) }
        rule.onNodeWithContentDescription("Clear Story rating").performScrollTo().performClick()
        rule.onNodeWithTag("review-story-4").performTouchInput { click(center.copy(x = center.x / 2f)) }
        rule.onNodeWithTag("review-score-story").assert(hasText("3.5/5 ×"))
        rule.onNodeWithTag("review-overall-5").performScrollTo()
            .performTouchInput { click(center.copy(x = center.x / 2f)) }
        rule.onNodeWithTag("review-score-overall").assert(hasText("4.5/5 ×"))
        rule.onNodeWithText("Please choose your overall rating before saving.").assertDoesNotExist()
        rule.onNodeWithText("How did this film make you feel?").performScrollTo()
        VisualEvidence.capture("personal-review", rule.onNode(isDialog(), useUnmergedTree = true).captureToImage())
        rule.onNodeWithTag("review-spoilers").performScrollTo().performClick().assertIsOn()
        rule.onNodeWithTag("review-rewatch").performScrollTo().performClick()
        rule.onNodeWithText("Maybe").performClick()
        rule.onNodeWithTag("review-rewatch").assertIsDisplayed()
        rule.waitForIdle()
        VisualEvidence.capture("personal-review-options", rule.onNode(isDialog(), useUnmergedTree = true).captureToImage())
        rule.onNodeWithText("Save review").performClick()
        rule.runOnIdle {
            val review = checkNotNull(saved)
            assertEquals(4.5, review.getDouble("overall"), 0.0)
            assertEquals(3.5, review.getDouble("story"), 0.0)
            assertEquals(3.5, checkNotNull(visit.rating), 0.0)
            assertEquals("A synthetic review", review.getString("text"))
            assertEquals("Synthetic highlight", review.getString("highlight"))
            assertEquals(true, review.getBoolean("spoilers"))
            assertEquals("maybe", review.getString("rewatch"))
        }
        rule.onNodeWithContentDescription("Close review").performClick()
        rule.onNodeWithText("YOUR PERSONAL REVIEW").assertDoesNotExist()
    }

    @Test fun reviewLibraryFiltersRatedFilmsAndOpensTheSelectedReview() {
        val reviewed = Screening("501", "Synthetic Matinee", "2025-11-14", "Synthetic Auditorium", "IMAX",
            "", true, 135.50, 64.50, false, 3.5, "Action", "", "", "", "",
            JSONObject().put("review", JSONObject().put("overall", 4.5).put("text", "A synthetic review")).toString(), "")
        val pending = reviewed.copy(id = "502", title = "Synthetic Evening", date = "2026-12-12", rating = 4.5, raw = "{}")
        val hidden = reviewed.copy(id = "503", title = "Synthetic Imported Film", legacy = true)
        val unrated = pending.copy(id = "504", title = "Synthetic Unrated Film", rating = null)
        var opened = ""
        rule.setContent {
            var tab by remember { mutableStateOf("Home") }
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                Surface(Modifier.fillMaxSize().dctBackdrop(false), color = androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = DctForeground) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        CinemaHeader(tab, false, null, {}, {}, {}, {}, {}, false, onReviews = { tab = "Reviews" })
                        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)) {
                            if (tab == "Reviews") ReviewLibrary(listOf(reviewed, pending, hidden, unrated)) { opened = it.id }
                        }
                        CinemaTabBar(tab, false) { tab = it }
                    }
                }
            }
        }
        rule.onNodeWithContentDescription("Open Cinema Hub").performClick()
        rule.onNodeWithText("Personal Reviews").performClick()
        rule.onNodeWithText("Every film.").assertIsDisplayed()
        rule.onNodeWithTag("journal-stat-RATED FILMS", useUnmergedTree = true).assert(hasAnyDescendant(hasText("2")))
        rule.onNodeWithTag("journal-stat-AVG DIARY RATING", useUnmergedTree = true).assert(hasAnyDescendant(hasText("4.0")))
        VisualEvidence.capture("review-library", rule.onRoot().captureToImage())
        val list = rule.onNodeWithTag("review-library")
        list.performScrollToNode(hasTestTag("review-library-sort"))
        rule.onNodeWithTag("review-library-sort").performClick()
        rule.onNodeWithText("Highest rated").performClick()
        rule.onNodeWithTag("review-library-sort").assert(hasText("Highest rated ⌄"))
        list.performScrollToNode(hasText("Reviewed 1"))
        rule.onNodeWithText("Reviewed 1").performClick().assertIsSelected()
        list.performScrollToNode(hasTestTag("journal-film-501"))
        rule.onNodeWithText("Written review · 4.5/5").assertIsDisplayed()
        rule.onNodeWithText("Diary rating · 3.5/5").assertIsDisplayed()
        VisualEvidence.capture("review-library-reviewed", rule.onRoot().captureToImage())
        rule.onNodeWithTag("journal-film-501").performClick()
        rule.runOnIdle { assertEquals("501", opened) }
        list.performScrollToNode(hasText("Need a review 1"))
        rule.onNodeWithText("Need a review 1").performClick().assertIsSelected()
        list.performScrollToNode(hasTestTag("journal-film-502"))
        rule.onNodeWithText("Written review not added yet").assertIsDisplayed()
        rule.onNodeWithTag("journal-film-502").performClick()
        rule.runOnIdle { assertEquals("502", opened) }
        rule.onNodeWithTag("journal-film-503").assertDoesNotExist()
        rule.onNodeWithTag("journal-film-504").assertDoesNotExist()
        list.performScrollToNode(hasTestTag("review-library-search"))
        val search = rule.onNodeWithTag("review-library-search")
        search.performTextInput("No such genre")
        search.performImeAction()
        rule.waitForIdle()
        search.assertIsNotFocused()
        list.performScrollToNode(hasText("No films match this view"))
        rule.onNodeWithText("No films match this view").assertIsDisplayed()
    }

    @Test fun spendingTrackerReconcilesTicketTotalsAndOpensHistory() {
        val december = YearMonth.of(2026, 12)
        val preferences = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("synthetic_spending_limits", android.content.Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val limits = SpendingLimits(preferences, "synthetic-a")
        val current = Screening("501", "Synthetic December Ticket", "2026-12-14", "Synthetic Auditorium", "IMAX",
            "", false, 135.50, 64.50, false, 3.5, "Action", "", "", "", "", "{}", "")
        val november = current.copy(id = "502", title = "Synthetic November Ticket", date = "2026-11-12", paid = 90.0, saved = 10.0)
        val previousYear = current.copy(id = "503", title = "Synthetic Earlier Ticket", date = "2025-12-02", paid = 50.0, saved = 0.0)
        val legacy = current.copy(id = "504", title = "Imported release", legacy = true, paid = 5000.0)
        var opened = ""
        rule.setContent {
            var tab by remember { mutableStateOf("Home") }
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                Surface(Modifier.fillMaxSize().dctBackdrop(false), color = androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = DctForeground) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        CinemaHeader(tab, false, null, {}, {}, {}, {}, {}, false, onSpending = { tab = "Spending" })
                        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)) {
                            if (tab == "Spending") SpendingTracker(listOf(current, november, previousYear, legacy), december, limits,
                                onVisit = { opened = it.id }, currentYear = 2026)
                        }
                        CinemaTabBar(tab, false) { tab = it }
                    }
                }
            }
        }
        rule.onNodeWithContentDescription("Open Cinema Hub").performClick()
        rule.onNodeWithText("Spending Tracker").performClick()
        val total = rule.onNodeWithTag("spending-total-paid")
        total.assertTextEquals("₹135.5").assertIsDisplayed()
        VisualEvidence.capture("spending-month", rule.onRoot().captureToImage())
        val list = rule.onNodeWithTag("spending-tracker")
        list.performScrollToNode(hasText("32.3%"))
        rule.onNodeWithText("32.3%").assertIsDisplayed()
        list.performScrollToNode(hasTestTag("spending-limit-card"))
        val limitInput = rule.onNodeWithTag("spending-limit-input")
        limitInput.performClick().performTextReplacement("200.001")
        rule.onNodeWithText("Save").assertIsNotEnabled()
        limitInput.performTextReplacement("200")
        limitInput.performImeAction()
        list.performScrollToNode(hasText("₹64.5 left"))
        rule.onNodeWithText("68% used").assertIsDisplayed()
        rule.onNodeWithText("₹64.5 left").assertIsDisplayed()
        VisualEvidence.capture("spending-limit", rule.onRoot().captureToImage())
        rule.runOnIdle {
            assertEquals("200", SpendingLimits(preferences, "synthetic-a").load("m_2026-12")?.toPlainString())
            assertEquals(null, SpendingLimits(preferences, "synthetic-b").load("m_2026-12"))
            assertEquals(null, limits.load("m_2026-11"))
            assertEquals(null, limits.load("y_2026"))
        }
        list.performScrollToNode(hasText("Yearly"))
        rule.onNodeWithText("Yearly").performClick().assertIsSelected()
        list.performScrollToIndex(0)
        rule.onNodeWithText("YOUR CINEMA FINANCES").assertIsDisplayed()
        total.assertTextEquals("₹225.5").assertIsDisplayed()
        VisualEvidence.capture("spending-year", rule.onRoot().captureToImage())
        list.performScrollToNode(hasText("24.8%"))
        rule.onNodeWithText("24.8%").assertIsDisplayed()
        list.performScrollToNode(hasText("Set a limit to track how close you are to your target."))
        rule.onNodeWithText("Set a limit to track how close you are to your target.").assertIsDisplayed()
        list.performScrollToNode(hasTestTag("spending-year"))
        rule.onNodeWithTag("spending-year").performClick()
        rule.onNodeWithText("2025").performClick()
        list.performScrollToNode(hasTestTag("spending-total-paid"))
        total.assertTextEquals("₹50")
        list.performScrollToNode(hasText("Synthetic Earlier Ticket"))
        rule.onNodeWithText("Synthetic Earlier Ticket").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals("503", opened) }
        list.performScrollToNode(hasTestTag("spending-search"))
        val search = rule.onNodeWithTag("spending-search")
        search.performTextInput("No such title")
        search.performImeAction()
        rule.waitForIdle()
        search.assertIsNotFocused()
        list.performScrollToNode(hasText("No tickets match your search"))
        rule.onNodeWithText("No tickets match your search").assertIsDisplayed()
    }

    @Test fun memoriesLoadsSavedEntriesAndFiltersByMood() {
        val november = Screening("601", "Synthetic November Screening", "2026-11-10", "Synthetic Cinema", "2D",
            "", false, 100.0, 0.0, false, null, "", "", "", "", "", """
                {"memories":[{"id":"memory-a","title":"The first applause","story":"The audience applauded together.",
                "highlight":"The last scene","mood":"Magical","createdAt":"2026-11-11T10:00:00Z"}]}
                """.trimIndent(), "")
        val december = november.copy(id = "602", title = "Synthetic December Screening", date = "2026-12-15", raw = """
                {"memories":[null,{},{"id":"memory-b","title":"A night with friends","story":"We stayed to watch the credits.",
                "highlight":"The lobby after the film","mood":"Fun","createdAt":"2026-12-16T10:00:00Z"}]}
                """.trimIndent())
        val imported = november.copy(id = "603", legacy = true, title = "Imported screening")
        rule.setContent {
            var tab by remember { mutableStateOf("Home") }
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                Surface(Modifier.fillMaxSize().dctBackdrop(false), color = androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = DctForeground) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        CinemaHeader(tab, false, null, {}, {}, {}, {}, {}, false, onMemories = { tab = "Memories" })
                        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)) {
                            if (tab == "Memories") CinemaMemories(listOf(november, december, imported), false, "", {}) { _, _, _ -> }
                        }
                        CinemaTabBar(tab, false) { tab = it }
                    }
                }
            }
        }
        rule.onNodeWithContentDescription("Open Cinema Hub").performClick()
        rule.onNodeWithText("Cinema Memories").performClick()
        rule.onNodeWithTag("memory-stat-MEMORIES SAVED").assertTextEquals("2")
        rule.onNodeWithTag("memory-stat-MONTHS CAPTURED").assertTextEquals("2")
        rule.onNodeWithTag("memory-stat-SCREENINGS IN DIARY").assertTextEquals("2")
        val scrapbook = rule.onNodeWithTag("cinema-memories")
        rule.onNodeWithTag("memory-featured").assertIsDisplayed()
        VisualEvidence.capture("memories-journal", rule.onRoot().captureToImage())
        scrapbook.performScrollToNode(hasTestTag("memory-mood-Magical"))
        rule.onNodeWithTag("memory-mood-Magical").performClick().assertIsSelected()
        scrapbook.performScrollToNode(hasTestTag("memory-entry-memory-a"))
        rule.onNodeWithTag("memory-entry-memory-b").assertDoesNotExist()
        rule.onNodeWithTag("memory-entry-memory-a").assertIsDisplayed()
        VisualEvidence.capture("memories-filtered", rule.onRoot().captureToImage())
        rule.onNodeWithTag("memory-entry-memory-a").performClick()
        rule.onNodeWithText("The audience applauded together.").assertIsDisplayed()
        rule.onNodeWithText("Close").performClick()
        scrapbook.performScrollToNode(hasTestTag("memory-search"))
        val search = rule.onNodeWithTag("memory-search")
        search.performTextInput("missing memory")
        search.performImeAction()
        scrapbook.performScrollToNode(hasText("No memories match this filter"))
        rule.onNodeWithText("No memories match this filter").assertIsDisplayed()
    }

    @Test fun memoriesEditsOneScreeningWithoutChangingOtherFields() {
        val initial = Screening("601", "Synthetic November Screening", "2026-11-10", "Synthetic Cinema", "2D",
            "", false, 100.0, 0.0, false, null, "", "", "", "", "", """
                {"foreign":{"flag":true},"review":{"overall":4.5},"memories":[
                {"id":"memory-a","title":"The first applause","story":"The audience applauded together.",
                "highlight":"The last scene","mood":"Magical","createdAt":"2026-11-11T10:00:00Z","futureField":"keep"},
                {"id":"memory-other","title":"Keep this memory","createdAt":"2026-11-08T10:00:00Z"}]}
                """.trimIndent(), "")
        var screening by mutableStateOf(initial)
        var changes = 0
        rule.setContent {
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding(), contentColor = DctForeground) {
                    CinemaMemories(listOf(screening), false, "", {}) { film, change, done ->
                        assertEquals(initial.id, film.id)
                        val data = applyMemoryChange(film, change, "2026-12-26T11:00:00Z")
                        screening = film.copy(raw = data.toString())
                        changes++
                        done()
                    }
                }
            }
        }
        rule.onNodeWithText("Save a memory").performClick()
        rule.onNodeWithText("Save memory").performClick()
        rule.onNodeWithText("Add a story or a favourite moment before saving.").assertIsDisplayed()
        rule.runOnIdle { assertEquals(0, changes) }
        val story = rule.onNodeWithTag("memory-story")
        story.performScrollTo().performTextReplacement("A second synthetic memory.")
        rule.onNodeWithText("Save memory").performClick()
        rule.runOnIdle {
            val data = JSONObject(screening.raw)
            assertEquals(3, data.getJSONArray("memories").length())
            assertEquals("A second synthetic memory.", data.getJSONArray("memories").getJSONObject(2).getString("story"))
            assertEquals(1, changes)
            screening = initial
        }
        rule.onNodeWithTag("memory-featured").performClick()
        rule.onNodeWithText("Edit memory").performClick()
        rule.onNodeWithTag("memory-title").assertTextContains("The first applause")
        VisualEvidence.capture("memories-editor", rule.onNode(isDialog(), useUnmergedTree = true).captureToImage())
        story.performScrollTo().performTextReplacement("Updated synthetic story.")
        rule.onNodeWithText("Save changes").performClick()
        rule.runOnIdle {
            val data = JSONObject(screening.raw)
            val memories = data.getJSONArray("memories")
            val revised = memories.getJSONObject(0)
            assertEquals("Updated synthetic story.", revised.getString("story"))
            assertEquals("2026-11-11T10:00:00Z", revised.getString("createdAt"))
            assertEquals("keep", revised.getString("futureField"))
            assertEquals("memory-other", memories.getJSONObject(1).getString("id"))
        }
        rule.onNodeWithTag("memory-featured").performClick()
        rule.onNodeWithText("Edit memory").performClick()
        rule.onNodeWithTag("memory-delete").performScrollTo().performClick()
        rule.onNodeWithText("Delete").performClick()
        rule.runOnIdle {
            val data = JSONObject(screening.raw)
            val memories = data.getJSONArray("memories")
            assertEquals(1, memories.length())
            assertEquals("memory-other", memories.getJSONObject(0).getString("id"))
            assertEquals(true, data.getJSONObject("foreign").getBoolean("flag"))
            assertEquals(4.5, data.getJSONObject("review").getDouble("overall"), 0.0)
            assertEquals(3, changes)
        }
    }

    @Test fun profilePicturePreviewAndSaveStayWithinTheSelectedAccount() {
        val parsed = parseProfileArtwork(JSONObject(
            """{"cast":[{"name":"Synthetic performer","character":"Synthetic guide","profile_path":"/portrait.jpg"}],
                "posters":["/poster.jpg","/poster.jpg","//untrusted.invalid/image.jpg"],"backdrops":["/scene.webp"]}"""
        ), "Synthetic Matinee")
        assertEquals(listOf("Character & cast portraits", "Movie posters", "Movie scenes"), parsed.map(AvatarGroup::label))
        assertEquals(listOf(1, 1, 1), parsed.map { it.choices.size })
        assertEquals("Synthetic guide · Synthetic performer", parsed.first().choices.single().label)
        assertEquals("https://image.tmdb.org/t/p/w342/poster.jpg", parsed[1].choices.single().image)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = "synthetic-avatar-owner"
        val other = "synthetic-avatar-other"
        val bitmap = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
        val poster = try {
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(0xff272146.toInt())
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            paint.color = 0xffffb057.toInt()
            canvas.drawCircle(32f, 32f, 21f, paint)
            val encoded = ByteArrayOutputStream()
            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, encoded))
            "data:image/jpeg;base64," + android.util.Base64.encodeToString(encoded.toByteArray(), android.util.Base64.NO_WRAP)
        } finally {
            bitmap.recycle()
        }
        val film = Screening("501", "Synthetic Matinee", "2026-12-12", "Synthetic Cinema", "2D", poster,
            false, 100.0, 0.0, false, null, "", "", "", "", "", "{}", "")
        runBlocking {
            ProfilePhoto.save(context, owner, null)
            ProfilePhoto.save(context, other, poster)
        }
        val editing = mutableStateOf(true)
        var current by mutableStateOf<String?>(null)
        var searched = ""
        var requestedId: Long? = null
        try {
            rule.setContent {
                MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                    Box(Modifier.fillMaxSize().dctBackdrop(false)) {
                        if (editing.value) ProfilePictureEditor(
                            owner, current, listOf(film, film.copy(id = "502", title = "Duplicate artwork"),
                                film.copy(id = "503", title = "Unsupported artwork", poster = "file:///synthetic.jpg")), false,
                            searchMovies = { query ->
                                searched = query
                                listOf(MovieHit("Synthetic Matinee", "2026", "", "", tmdbId = 501))
                            },
                            loadArtwork = { hit ->
                                requestedId = hit.tmdbId
                                listOf(AvatarGroup("Character & cast portraits", listOf(AvatarChoice(poster, "Synthetic portrait"))))
                            },
                            close = { editing.value = false }, saved = { current = it; editing.value = false }
                        )
                    }
                }
            }
            val editor = rule.onNodeWithTag("profile-picture-editor")
            val tile = rule.onNodeWithContentDescription("Choose Synthetic Matinee")
            rule.onNodeWithText("From your diary").assertIsDisplayed()
            rule.onNodeWithContentDescription("Choose Duplicate artwork").assertDoesNotExist()
            rule.onNodeWithContentDescription("Choose Unsupported artwork").assertDoesNotExist()
            tile.performClick().assertIsSelected()
            rule.onNodeWithContentDescription("Selected picture").assertIsDisplayed()
            rule.runOnIdle {
                assertNull(ProfilePhoto.load(context, owner))
                assertEquals(poster, ProfilePhoto.load(context, other))
            }
            // Wait for the synthetic JPEG to decode in the preview before capturing it.
            rule.waitUntil(timeoutMillis = 5000) {
                val captured = rule.onNodeWithContentDescription("Selected picture", useUnmergedTree = true)
                    .captureToImage().asAndroidBitmap()
                val bmp = if (captured.config == android.graphics.Bitmap.Config.HARDWARE)
                    checkNotNull(captured.copy(android.graphics.Bitmap.Config.ARGB_8888, false)) else captured
                try {
                    val pixel = bmp.getPixel(bmp.width / 2, bmp.height / 2)
                    android.graphics.Color.red(pixel) > 220 && android.graphics.Color.blue(pixel) < 135
                } finally {
                    if (bmp !== captured) bmp.recycle()
                    captured.recycle()
                }
            }
            VisualEvidence.capture("profile-library", rule.onNode(isDialog(), useUnmergedTree = true).captureToImage())
            rule.onNodeWithText("Upload").performClick().assertIsSelected()
            editor.performScrollToNode(hasText("Choose from gallery"))
            rule.onNodeWithText("Choose from gallery").assertIsDisplayed()
            rule.onNodeWithContentDescription("Close profile picture").performClick()
            rule.runOnIdle {
                assertNull(ProfilePhoto.load(context, owner))
                editing.value = true
            }
            tile.assertIsNotSelected().performClick()
            rule.onNodeWithText("Movie artwork").performClick().assertIsSelected()
            editor.performScrollToNode(hasTestTag("profile-artwork-search"))
            val search = rule.onNodeWithTag("profile-artwork-search")
            search.performTextInput("Synthetic Matinee")
            search.performImeAction()
            rule.waitForIdle()
            search.assertIsNotFocused()
            editor.performScrollToNode(hasText("Synthetic Matinee (2026)"))
            rule.onNodeWithText("Synthetic Matinee (2026)").performClick()
            editor.performScrollToNode(hasContentDescription("Choose Synthetic portrait"))
            rule.onNodeWithContentDescription("Choose Synthetic portrait").performClick().assertIsSelected()
            editor.performScrollToIndex(0)
            rule.onNodeWithText("Character & cast portraits").assertIsDisplayed()
            rule.runOnIdle {
                assertEquals("Synthetic Matinee", searched)
                assertEquals(501L, requestedId)
                assertNull(ProfilePhoto.load(context, owner))
            }
            VisualEvidence.capture("profile-artwork", rule.onNode(isDialog(), useUnmergedTree = true).captureToImage())
            editor.performScrollToNode(hasText("Save picture"))
            rule.onNodeWithText("Save picture").performClick()
            rule.waitUntil(timeoutMillis = 5000) { !editing.value }
            rule.runOnIdle {
                assertEquals(poster, current)
                assertEquals(poster, ProfilePhoto.load(context, owner))
                assertEquals(poster, ProfilePhoto.load(context, other))
                editing.value = true
            }
            tile.assertIsSelected()
            editor.performScrollToNode(hasText("Default logo"))
            rule.onNodeWithText("Default logo").performClick()
            rule.onNodeWithText("Save picture").performClick()
            rule.waitUntil(timeoutMillis = 5000) { !editing.value }
            rule.runOnIdle {
                assertNull(current)
                assertNull(ProfilePhoto.load(context, owner))
                assertEquals(poster, ProfilePhoto.load(context, other))
            }
        } finally {
            runBlocking {
                ProfilePhoto.save(context, owner, null)
                ProfilePhoto.save(context, other, null)
            }
        }
    }

    @Test fun profileGalleryRotatesAndCropsBeforeExplicitSave() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = "synthetic-gallery-owner"
        val photo = File.createTempFile("profile-synthetic", ".jpg", context.cacheDir)
        val invalid = File.createTempFile("profile-invalid", ".jpg", context.cacheDir)
        invalid.writeText("Synthetic invalid image")
        val original = Bitmap.createBitmap(160, 100, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(original)
            canvas.drawColor(0xff172043.toInt())
            val paint = Paint()
            paint.color = 0xff65d6a7.toInt()
            canvas.drawRect(30f, 0f, 80f, 100f, paint)
            paint.color = 0xffe878b0.toInt()
            canvas.drawRect(80f, 0f, 130f, 100f, paint)
            photo.outputStream().use { check(original.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
        } finally {
            original.recycle()
        }
        ExifInterface(photo.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        runBlocking { ProfilePhoto.save(context, owner, null) }
        var launches = 0
        val documents = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
                ) {
                    val intent = contract.createIntent(context, input)
                    assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
                    assertEquals("image/*", intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.single())
                    when (++launches) {
                        1 -> dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                        2 -> dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(Uri.fromFile(invalid)))
                        else -> dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(Uri.fromFile(photo)))
                    }
                }
            }
        }
        val saved = mutableStateOf(false)
        try {
            rule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides documents) {
                    MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                        Box(Modifier.fillMaxSize().dctBackdrop(false)) {
                            if (!saved.value) ProfilePictureEditor(owner, null, emptyList(), false,
                                searchMovies = { error("Unexpected search") },
                                loadArtwork = { error("Unexpected artwork lookup") },
                                close = {}, saved = { saved.value = true })
                        }
                    }
                }
            }
            rule.onNodeWithText("Upload").performClick().assertIsSelected()
            val editor = rule.onNodeWithTag("profile-picture-editor")
            val gallery = rule.onNodeWithText("Choose from gallery")
            gallery.performClick()
            rule.onNodeWithContentDescription("Selected picture").assertDoesNotExist()
            gallery.performClick()
            val message = rule.onNodeWithText("Choose a supported image under 10 MB.")
            rule.waitUntil(timeoutMillis = 5000) { message.isDisplayed() }
            rule.onNodeWithContentDescription("Selected picture").assertDoesNotExist()
            gallery.performClick()
            rule.waitUntil(timeoutMillis = 5000) { rule.onNodeWithText("Uploaded picture").isDisplayed() }
            rule.runOnIdle { assertNull(ProfilePhoto.load(context, owner)) }
            editor.performScrollToIndex(0)
            rule.waitUntil(timeoutMillis = 5000) {
                val bitmap = rule.onNodeWithContentDescription("Selected picture", useUnmergedTree = true)
                    .captureToImage().asAndroidBitmap()
                val sample = if (bitmap.config == Bitmap.Config.HARDWARE)
                    checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false)) else bitmap
                try {
                    val top = sample.getPixel(sample.width / 2, sample.height / 4)
                    val bottom = sample.getPixel(sample.width / 2, 3 * sample.height / 4)
                    android.graphics.Color.green(top) > 185 && android.graphics.Color.red(bottom) > 205
                } finally {
                    if (sample !== bitmap) sample.recycle()
                    bitmap.recycle()
                }
            }
            VisualEvidence.capture("profile-upload", rule.onNode(isDialog(), useUnmergedTree = true).captureToImage())
            editor.performScrollToNode(hasText("Save picture"))
            rule.onNodeWithText("Save picture").performClick()
            rule.waitUntil(timeoutMillis = 5000) { saved.value }
            rule.runOnIdle {
                assertEquals(3, launches)
                val bytes = Base64.decode(checkNotNull(ProfilePhoto.load(context, owner)).substringAfter(','), Base64.DEFAULT)
                val decoded = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                try {
                    assertEquals(256, decoded.width)
                    assertEquals(256, decoded.height)
                    val top = decoded.getPixel(15, 64)
                    val bottom = decoded.getPixel(240, 192)
                    check(android.graphics.Color.green(top) > 185 && android.graphics.Color.red(bottom) > 205)
                } finally {
                    decoded.recycle()
                }
            }
        } finally {
            photo.delete()
            invalid.delete()
            runBlocking { ProfilePhoto.save(context, owner, null) }
        }
    }

    @Test fun releaseCalendarShowsCountdownAndFiltersSyntheticReleases() {
        val today = LocalDate.of(2026, 12, 20)
        val date = today.plusDays(4)
        val films = listOf(
            Release("702", "Synthetic English Release", date.toString(), "en", "", ""),
            Release("701", "Synthetic Hindi Release", date.toString(), "hi", "", ""),
            Release("703", "Synthetic Late Release", date.plusDays(3).toString(), "hi", "", "")
        )
        var opened = ""
        var alerted = ""
        var refreshed = false
        var managed = false
        rule.setContent {
            var view by remember {
                mutableStateOf(CalendarView(today, YearMonth.from(today), date, "all", films, setOf(today.toString()),
                    setOf("701"), syncedAt = "20 Dec, 10:00 am"))
            }
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                CinemaPageLayout("Calendar", true, false, {}, "synthetic-calendar", {}) { insets ->
                    Column(Modifier.fillMaxSize().padding(insets)) {
                        CinemaHeader("Calendar", false, null, {}, {}, {}, {}, {}, false)
                        Box(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                            CalendarContent(view,
                                onMonth = { view = view.copy(month = it, day = it.atDay(1)) },
                                onDay = { view = view.copy(day = it) },
                                onToday = { view = view.copy(month = YearMonth.from(today), day = today) },
                                onLanguage = { view = view.copy(language = it) },
                                onRefresh = { refreshed = true }, onManage = { managed = true },
                                onRelease = { opened = it.id }, onAlert = { alerted = it.id }, onMore = {})
                        }
                    }
                }
            }
        }
        val calendar = rule.onNodeWithTag("release-calendar")
        val releaseDay = rule.onNodeWithContentDescription("$date, 2 upcoming releases")
        rule.onNodeWithText("2 films releasing").assertIsDisplayed()
        rule.onNodeWithText("DAYS LEFT").assertIsDisplayed()
        releaseDay.assertIsSelected().assertIsDisplayed()
        rule.onNodeWithContentDescription("$today, 0 upcoming releases, watched").assertIsDisplayed()
        VisualEvidence.capture("release-calendar", rule.onRoot().captureToImage())
        rule.onNodeWithContentDescription("Next month").performClick()
        rule.onNodeWithText("January 2027").assertIsDisplayed()
        rule.onNodeWithContentDescription("Today").performClick()
        rule.onNodeWithContentDescription("$today, 0 upcoming releases, watched").assertIsSelected()
        releaseDay.performClick().assertIsSelected()
        rule.onNodeWithContentDescription("Refresh releases").performClick()
        rule.onNodeWithContentDescription("Filter releases by language").performClick()
        rule.onNodeWithText("English").performClick()
        rule.onNodeWithText("1 film releasing").assertIsDisplayed()
        rule.onNodeWithContentDescription("$date, 1 upcoming release").assertIsSelected()
        calendar.performScrollToNode(hasContentDescription("My movie alerts"))
        rule.onNodeWithContentDescription("My movie alerts").performClick()
        val info = rule.onNodeWithContentDescription("Calendar rules and information")
        info.performClick()
        calendar.performScrollToNode(hasText("Calendar rules"))
        rule.onNodeWithText("Calendar rules").assertIsDisplayed()
        calendar.performScrollToNode(hasContentDescription("Calendar rules and information"))
        info.performClick()
        rule.onNodeWithText("Calendar rules").assertDoesNotExist()
        rule.onNodeWithContentDescription("Filter releases by language").let { filter ->
            calendar.performScrollToNode(hasContentDescription("Filter releases by language"))
            filter.performClick()
        }
        rule.onNodeWithText("All languages").performClick()
        calendar.performScrollToIndex(4)
        rule.onNodeWithText("Synthetic English Release").assertIsDisplayed()
        rule.onNodeWithText("Synthetic Hindi Release").assertIsDisplayed()
        VisualEvidence.capture("release-calendar-rows", rule.onRoot().captureToImage())
        calendar.performScrollToNode(hasContentDescription("Filter releases by language"))
        rule.onNodeWithContentDescription("Filter releases by language").performClick()
        rule.onNodeWithText("English").performClick()
        calendar.performScrollToNode(hasText("Synthetic English Release"))
        rule.onNodeWithText("Synthetic English Release").performClick()
        rule.onNodeWithContentDescription("Set reminder for Synthetic English Release").performClick()
        rule.onNodeWithText("Synthetic Hindi Release").assertDoesNotExist()
        rule.runOnIdle {
            assertEquals("702", opened)
            assertEquals("702", alerted)
            assertEquals(true, refreshed)
            assertEquals(true, managed)
        }
    }

    @Test fun backupImportPreservesExistingAndDeletedRecords() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val session = Session("00000000-0000-0000-0000-000000000801", "synthetic-import@example.invalid", "", "", 0L)
        val other = Session("00000000-0000-0000-0000-000000000802", "synthetic-other@example.invalid", "", "", 0L)
        fun visit(id: Long, title: String, date: String = "2026-12-21") =
            JSONObject().put("id", id).put("title", title).put("date", date)
        val rows = JSONArray()
            .put(visit(201, "Synthetic first copy"))
            .put(visit(201, "Synthetic duplicate"))
            .put(visit(202, "Synthetic stale existing"))
            .put(visit(203, "Synthetic previously deleted"))
            .put(visit(204, "Synthetic concurrently added"))
            .put(visit(205, "Synthetic late tombstone"))
            .put(visit(206, "Synthetic invalid date", "invalid"))
        val file = File.createTempFile("synthetic-diary", ".json", context.cacheDir)
        file.writeText(JSONObject().put("app", "dct-cinema").put("visits", rows).toString())
        val existing = linkedMapOf(202L to "Synthetic newer cloud record")
        val inserts = mutableListOf<Long>()
        var requests = 0
        var lateDeleteChecked = false
        val importer = BackupImporter { active, path, body, prefer ->
            assertEquals(session.id, active.id)
            requests++
            if (body == null) check(path.contains("user_id=eq.${session.id}"))
            when {
                path.startsWith("/rest/v1/movie_deletions") && path.contains("movie_id=eq.205") -> {
                    lateDeleteChecked = true
                    """[{"movie_id":205}]"""
                }
                path.startsWith("/rest/v1/movie_deletions") && path.contains("movie_id=eq.") -> "[]"
                path.startsWith("/rest/v1/movie_deletions") -> """[{"movie_id":203}]"""
                path.startsWith("/rest/v1/movies?select=id") ->
                    JSONArray(existing.keys.map { JSONObject().put("id", it) }).toString()
                path == "/rest/v1/movies?on_conflict=user_id,id" -> {
                    val row = checkNotNull(body)
                    val id = row.getLong("id")
                    assertEquals("resolution=ignore-duplicates,return=representation", prefer)
                    assertEquals(session.id, row.getString("user_id"))
                    assertEquals(201L, id)
                    assertEquals("Synthetic first copy", row.getJSONObject("data").getString("title"))
                    check(existing.putIfAbsent(id, row.getJSONObject("data").getString("title")) == null)
                    inserts += id
                    JSONArray().put(JSONObject().put("id", id)).toString()
                }
                else -> error("Unexpected synthetic backup request")
            }
        }
        val picker = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
                ) {
                    val intent = contract.createIntent(context, input)
                    assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
                    check(intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.contains("application/json") == true)
                    dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
                }
            }
        }
        var refreshed = false
        try {
            runBlocking {
                val preview = importer.preview(session, DiaryBackup.read(context, Uri.fromFile(file)))
                val before = requests
                val rejection = runCatching { importer.apply(other, preview) }.exceptionOrNull()
                check(rejection is IllegalArgumentException)
                assertEquals(before, requests)
            }
            rule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                    MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                        NativeSettings(session, false, {}, null, {}, { refreshed = true }, {}, {}, backupImporter = importer)
                    }
                }
            }
            rule.onNodeWithTag("settings-sections").performScrollToNode(hasText("Data"))
            rule.onNodeWithText("Data").performClick()
            val launch = rule.onNodeWithText("Import diary backup")
            val previewTitle = rule.onNodeWithText("Import diary backup?")
            launch.performScrollTo().performClick()
            rule.waitUntil(timeoutMillis = 5000) { previewTitle.isDisplayed() }
            listOf("New screenings: 3", "Already present (skip): 1", "Previously deleted (skip): 1",
                "Duplicate entries (skip): 1", "Invalid entries (skip): 1").forEach { rule.onNodeWithText(it).assertIsDisplayed() }
            rule.onNodeWithText("Account: synthetic-import@example.invalid").assertIsDisplayed()
            val dialog = rule.onAllNodes(isDialog(), useUnmergedTree = true)
                .filter(hasAnyDescendant(hasText("Import diary backup?"))).onFirst()
            VisualEvidence.capture("backup-import-preview", dialog.captureToImage())
            rule.onNodeWithText("Cancel").performClick()
            previewTitle.assertDoesNotExist()
            rule.runOnIdle { check(inserts.isEmpty()) }
            launch.performScrollTo().performClick()
            rule.waitUntil(timeoutMillis = 5000) { previewTitle.isDisplayed() }
            rule.runOnIdle { existing[204L] = "Synthetic concurrent cloud record" }
            rule.onNodeWithText("Import missing records").performClick()
            val statusText = "Imported 1 new screening. 2 skipped during import."
            val status = rule.onNodeWithText(statusText)
            rule.waitUntil(timeoutMillis = 5000) { rule.onAllNodesWithText(statusText).fetchSemanticsNodes().isNotEmpty() }
            status.performScrollTo().assertIsDisplayed()
            rule.runOnIdle {
                assertEquals(listOf(201L), inserts)
                assertEquals("Synthetic newer cloud record", existing[202L])
                assertEquals("Synthetic concurrent cloud record", existing[204L])
                assertNull(existing[203L])
                assertNull(existing[205L])
                check(lateDeleteChecked && refreshed)
            }
        } finally {
            file.delete()
        }
    }

    @Test fun backupImportRepreviewsAfterAnUnconfirmedWrite() = runBlocking {
        val session = Session("00000000-0000-0000-0000-000000000803", "synthetic-retry@example.invalid", "", "", 0L)
        val file = BackupFile((301L..303L).associateWith { id ->
            JSONObject().put("id", id).put("title", "Synthetic visit $id").put("date", "2026-12-21").toString()
        }, duplicates = 0, invalid = 0)
        val stored = linkedSetOf<Long>()
        val attempted = mutableListOf<Long>()
        val importer = BackupImporter { active, path, body, prefer ->
            assertEquals(session.id, active.id)
            when {
                path.startsWith("/rest/v1/movie_deletions") -> "[]"
                body == null -> JSONArray(stored.map { JSONObject().put("id", it) }).toString()
                else -> {
                    assertEquals("resolution=ignore-duplicates,return=representation", prefer)
                    val id = body.getLong("id")
                    attempted += id
                    check(stored.add(id))
                    if (id == 302L) throw java.io.IOException("Synthetic acknowledgement lost")
                    JSONArray().put(JSONObject().put("id", id)).toString()
                }
            }
        }
        val result = importer.apply(session, importer.preview(session, file))
        assertEquals(BackupResult(1, 0, 2), result)
        check(result.interrupted)
        assertEquals(listOf(301L, 302L), attempted)
        val refreshed = importer.preview(session, file)
        assertEquals(2, refreshed.plan.existing)
        assertEquals(listOf(303L), refreshed.plan.eligible)
        assertEquals(BackupResult(1, 0), importer.apply(session, refreshed))
        assertEquals(listOf(301L, 302L, 303L), attempted)
    }

    @Test fun settingsAppearanceAndAccountScreen() {
        val fake=Session("00000000-0000-0000-0000-000000000000","synthetic@example.invalid","","",0L)
        var chosen=false
        rule.setContent {
            var amoled by remember{mutableStateOf(false)}
            MaterialTheme(colorScheme=dctColorScheme(amoled),typography=DctTypography) {
                NativeSettings(fake,amoled,{amoled=it;chosen=it},null,{}, {}, {}, {})
            }
        }
        rule.onNodeWithText("Your account").assertIsDisplayed()
        rule.waitForIdle()
        VisualEvidence.capture("settings-account",rule.onNode(isDialog(), useUnmergedTree=true).captureToImage())
        rule.onNodeWithText("Appearance").performClick()
        rule.onNodeWithText("Choose your appearance").assertIsDisplayed()
        rule.onNodeWithText("AMOLED").assertIsDisplayed()
        // Only inspect synthetic settings, never invoke real account/backend operations.
        rule.onNodeWithText("Account").performClick()
        rule.onNodeWithText("Your account").assertIsDisplayed()
        rule.runOnIdle{assertEquals(false,chosen)}
    }
}

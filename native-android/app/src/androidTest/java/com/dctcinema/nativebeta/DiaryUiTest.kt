package com.dctcinema.nativebeta

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiaryUiTest {
    @get:Rule val rule=createComposeRule()
    private val december=YearMonth.of(2026,12)
    private fun film(id:String,title:String,date:String,masterpiece:Boolean=false)=Screening(
        id,title,date,"Synthetic Cinema","2D","",masterpiece,150.0,50.0,false,4.5,"Drama","10:00","A1","","","{}","2026-12-13T00:00:00Z")
    private val films=listOf(film("101","Synthetic December Film","2026-12-12",true),film("102","Synthetic November Film","2026-11-10"))
    private fun home(records: List<Screening> = films) {
        rule.setContent {
            var period by remember { mutableStateOf(december) }
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                HomeSurface(false, {}) {
                    Diary(records, period, december, { period = it }, {}, {}, {}) {
                        CinemaHeader("Home", false, null, {}, {}, {}, {}, {}, false)
                    }
                }
            }
        }
    }

    @Test fun summarySwipeKeepsDiaryAndMonthInPlace() {
        home()
        rule.onNodeWithContentDescription("Open Cinema Hub").assertIsDisplayed()
        rule.onNodeWithContentDescription("Home").assertIsDisplayed()
        if (rule.onRoot().fetchSemanticsNode().boundsInRoot.width <= 340f * rule.density.density) {
            rule.onNodeWithText("Every film. Every memory.").assertDoesNotExist()
        }
        rule.onNodeWithContentDescription("December, 1 visit").assertIsSelected()
        rule.onNodeWithContentDescription("Monthly summary").assertIsSelected()
        rule.onNodeWithText("Movies in December").assertIsDisplayed()
        rule.onNodeWithText("— 0 vs Nov").assertIsDisplayed()
        rule.waitForIdle()
        // A visible node can still sit underneath the floating navigation bar.
        val lensTop = rule.onNodeWithTag("bottom-navigation").fetchSemanticsNode().boundsInRoot.top
        val controls = rule.onNodeWithTag("summary-controls")
        assertTrue("Monthly controls under navigation", controls.fetchSemanticsNode().boundsInRoot.bottom <= lensTop)
        val savings = rule.onAllNodesWithText("25%").onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("Savings must be above navigation", savings.bottom < lensTop)
        VisualEvidence.capture("diary-monthly", rule.onRoot().captureToImage())
        rule.onNodeWithTag("summary-carousel").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Yearly summary").assertIsSelected()
        rule.onNodeWithText("2026 · January – December").assertIsDisplayed()
        rule.onNodeWithText("₹300").assertIsDisplayed()
        rule.onNodeWithContentDescription("December, 1 visit").assertIsSelected()
        rule.onNodeWithTag("diary-search").assertIsDisplayed()
        assertTrue("Yearly controls under navigation", controls.fetchSemanticsNode().boundsInRoot.bottom <= lensTop)
        val yearlySavings = rule.onAllNodesWithText("25%").onLast().fetchSemanticsNode().boundsInRoot
        assertTrue("Annual savings must be above navigation", yearlySavings.bottom < lensTop)
        VisualEvidence.capture("diary-yearly", rule.onRoot().captureToImage())
        val carousel = rule.onNodeWithTag("summary-carousel")
        val viewport = carousel.fetchSemanticsNode().boundsInRoot
        val carouselWidth = viewport.width
        val searchAtRest = rule.onNodeWithTag("diary-search").fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithContentDescription("Monthly summary").performClick()
            rule.mainClock.advanceTimeBy(176L)
            for (index in 0..1) {
                val visible = rule.onNodeWithTag("summary-card-$index").fetchSemanticsNode().boundsInRoot.width
                assertTrue("Card $index must be partly visible during the transition: $visible",
                    visible in (carouselWidth * .15f)..(carouselWidth * .85f))
            }
            val yearLeft = rule.onNodeWithTag("summary-card-1").fetchSemanticsNode().boundsInRoot.left - viewport.left
            val dot = if (yearLeft < carouselWidth / 2f + 14f * rule.density.density) "Yearly summary" else "Monthly summary"
            rule.onNodeWithContentDescription(dot).assertIsSelected()
            assertEquals(searchAtRest, rule.onNodeWithTag("diary-search").fetchSemanticsNode().boundsInRoot)
            assertTrue("Page controls moved under navigation", controls.fetchSemanticsNode().boundsInRoot.bottom <= lensTop)
            VisualEvidence.capture("diary-summary-midpoint", rule.onRoot().captureToImage())
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.onNodeWithContentDescription("Monthly summary").assertIsSelected()
        rule.onNodeWithText("Movies in December").assertIsDisplayed()
        rule.onNodeWithTag("home-diary").performScrollToNode(hasText("Synthetic December Film"))
        rule.onNodeWithText("Synthetic December Film").assertIsDisplayed()
        rule.onNodeWithTag("home-diary").performScrollToNode(hasTestTag("year-breakdown"))
        rule.waitForIdle()
        VisualEvidence.capture("diary-visits", rule.onRoot().captureToImage())
    }

    @Test fun navigationIndicatorTravelsBetweenHomeAndInsightsInBothDirections() {
        val records = films + films.last().copy(id = "105", title = "Synthetic Earlier Film", date = "2025-11-10",
            paid = 90.0, saved = 10.0, cinema = "Synthetic Archive", genre = "Action")
        rule.setContent {
            var tab by remember { mutableStateOf("Home") }
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                CinemaPageLayout(tab, true, false, { tab = it }, homeKey = "synthetic", home = {
                    Diary(records, december, december, {}, {}, {}, {}) {
                        CinemaHeader("Home", false, null, {}, {}, {}, {}, {}, false)
                    }
                }) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding)) {
                        CinemaHeader(tab, false, null, {}, {}, {}, {}, {}, false)
                        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)) {
                            Insights(records, december, {}, currentYear = 2026)
                        }
                    }
                }
            }
        }
        val homeTab = rule.onNodeWithContentDescription("Home")
        val insightsTab = rule.onNodeWithContentDescription("Insights")
        val indicator = rule.onNodeWithTag("navigation-indicator")
        fun center(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().boundsInRoot.center.x
        homeTab.assertIsSelected()
        val left = center(homeTab)
        val right = center(insightsTab)
        val bar = rule.onNodeWithTag("bottom-navigation")
        val initialBar = bar.fetchSemanticsNode().boundsInRoot
        assertEquals(left, center(indicator), 2f)
        rule.mainClock.autoAdvance = false
        try {
            fun checkSwitch(target: SemanticsNodeInteraction, start: Float, end: Float, capture: String) {
                target.performClick()
                // Allow frames for recomposition and animation start, then sample the 200 ms transition.
                rule.mainClock.advanceTimeBy(128L)
                target.assertIsSelected()
                val progress = (center(indicator) - start) / (end - start)
                assertTrue("Indicator did not move through the middle of the bar: $progress", progress in 0.45f..0.84f)
                assertEquals(initialBar, bar.fetchSemanticsNode().boundsInRoot)
                VisualEvidence.capture(capture, rule.onRoot().captureToImage())
                rule.mainClock.advanceTimeBy(240L)
                assertEquals(end, center(indicator), 2f)
            }
            checkSwitch(insightsTab, left, right, "navigation-insights")
            rule.onNodeWithTag("insights-stat-Screenings").assertIsDisplayed()
            checkSwitch(homeTab, right, left, "navigation")
            rule.onNodeWithText("Movies in December").assertIsDisplayed()
            rule.onNodeWithContentDescription("December, 1 visit").assertIsSelected()
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test fun cinemaHubAnimatesAndKeepsNativeShortcutsAvailable() {
        var destination = ""
        val refreshing = mutableStateOf(true)
        rule.setContent {
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                HomeSurface(false, {}) {
                    Diary(films, december, december, {}, {}, {}, {}) {
                        CinemaHeader("Home", false, null, { destination = "calendar" }, {}, {},
                            { destination = "month" }, { destination = "refresh" }, refreshing.value,
                            onReviews = {}, onSpending = {}, onMemories = {})
                    }
                }
            }
        }
        val trigger = rule.onNodeWithContentDescription("Open Cinema Hub")
        val panel = rule.onNodeWithTag("cinema-hub")
        trigger.assertIsDisplayed()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun composedFrame(): Bitmap {
            val frame = checkNotNull(automation.takeScreenshot())
            if (frame.config != Bitmap.Config.HARDWARE) return frame
            return try {
                checkNotNull(frame.copy(Bitmap.Config.ARGB_8888, false))
            } finally {
                frame.recycle()
            }
        }
        fun panelPixels(frame: Bitmap): IntArray {
            // Sample inside the Hub, away from both system bars and rounded corners.
            val step = frame.width / 32
            return IntArray(16 * 8) { index ->
                frame.getPixel((8 + index % 16) * step, (12 + index / 16) * step)
            }
        }
        fun differs(first: IntArray, second: IntArray): Boolean =
            first.indices.count { index ->
                val a = first[index]
                val b = second[index]
                kotlin.math.abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b)) >= 6
            } >= first.size / 8
        val closedPixels = composedFrame().let { frame ->
            try { panelPixels(frame) } finally { frame.recycle() }
        }
        var openingPixels = closedPixels
        var rendered: Bitmap? = null
        rule.mainClock.autoAdvance = false
        try {
            trigger.performClick()
            // Give Android time to attach and lay out the dialog before sampling its Compose clock.
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            panel.assertIsDisplayed()
            rule.mainClock.advanceTimeBy(80L)
            val opening = panel.fetchSemanticsNode().boundsInRoot
            assertTrue("Opening panel must have a measured width", opening.width > 0f)
            // Read the composited screen so the capture includes the translucent dialog and diary.
            rule.waitUntil(timeoutMillis = 4000) {
                val frame = composedFrame()
                val pixels = panelPixels(frame)
                if (differs(closedPixels, pixels)) {
                    openingPixels = pixels
                    rendered = frame
                    true
                } else {
                    frame.recycle()
                    false
                }
            }
            val openingFrame = checkNotNull(rendered)
            rendered = null
            VisualEvidence.capture("cinema-hub-opening", openingFrame.asImageBitmap())
            rule.mainClock.advanceTimeBy(240L)
            val settled = panel.fetchSemanticsNode().boundsInRoot
            assertTrue("Hub should slide down and expand: $opening to $settled",
                opening.top < settled.top && opening.width < settled.width)
            val dialogWidth = rule.onNode(isDialog(), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.width
            val expectedInset = 16f * rule.density.density + (dialogWidth - 560f * rule.density.density).coerceAtLeast(0f) / 2f
            assertEquals(expectedInset, settled.left, 2f)
        } finally {
            rendered?.recycle()
            rule.mainClock.autoAdvance = true
        }
        val calendar = rule.onNodeWithText("Cinema Calendar").assertIsDisplayed().assertIsEnabled()
        val wrapped = rule.onNodeWithText("Cinema Wrapped").assertIsDisplayed().assertIsNotEnabled()
        val first = calendar.fetchSemanticsNode().boundsInRoot
        val second = wrapped.fetchSemanticsNode().boundsInRoot
        assertEquals(first.top, second.top, 1f)
        assertEquals(first.width, second.width, 1f)
        assertTrue(first.right < second.left)
        rule.onNodeWithText("Coming soon").assertIsDisplayed()
        listOf("Personal Reviews", "Cinema Memories", "Spending Tracker", "Choose viewing month").forEach {
            rule.onNodeWithText(it).assertIsDisplayed().assertIsEnabled()
        }
        rule.onNodeWithText("Refresh diary").assertIsNotEnabled()
        rule.runOnIdle { refreshing.value = false }
        rule.onNodeWithText("Refresh diary").assertIsDisplayed().assertIsEnabled()
        rule.waitUntil(timeoutMillis = 4000) {
            val frame = composedFrame()
            val pixels = panelPixels(frame)
            if (differs(closedPixels, pixels) && differs(openingPixels, pixels)) {
                VisualEvidence.capture("cinema-hub", frame.asImageBitmap())
                true
            } else {
                frame.recycle()
                false
            }
        }
        wrapped.performTouchInput { click() }
        panel.assertIsDisplayed()
        rule.onNodeWithContentDescription("Close Cinema Hub").performClick()
        panel.assertDoesNotExist()
        rule.runOnIdle { assertEquals("", destination) }
        trigger.performClick()
        rule.onNodeWithText("Choose viewing month").performClick()
        panel.assertDoesNotExist()
        rule.runOnIdle { assertEquals("month", destination) }
        trigger.performClick()
        calendar.performClick()
        panel.assertDoesNotExist()
        rule.runOnIdle { assertEquals("calendar", destination) }
    }

    @Test fun wideAmoledHomeRetainsTaglineAndRefresh() {
        var refreshed = false
        rule.setContent {
            // Simulate a 390dp layout on the same emulator, independently of its pixel size.
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val scale = constraints.maxWidth / 390f
                CompositionLocalProvider(LocalDensity provides Density(scale, fontScale = 1f)) {
                    MaterialTheme(colorScheme = dctColorScheme(true), typography = DctTypography) {
                        HomeSurface(true, {}) {
                            Diary(films, december, december, {}, {}, {}, {}) {
                                CinemaHeader("Home", true, null, {}, {}, {}, {}, { refreshed = true }, false)
                            }
                        }
                    }
                }
            }
        }
        rule.onNodeWithText("Every film. Every memory.").assertIsDisplayed()
        rule.onNodeWithText("Movies in December").assertIsDisplayed()
        rule.waitForIdle()
        VisualEvidence.capture("diary-wide-amoled", rule.onRoot().captureToImage())
        rule.onNodeWithContentDescription("Open Cinema Hub").performClick()
        rule.onNodeWithText("Choose viewing month").assertIsDisplayed()
        rule.onNodeWithText("Refresh diary").assertIsDisplayed().performClick()
        rule.runOnIdle { assertTrue(refreshed) }
    }

    @Test fun breakdownSelectsMonthAndCollapses() {
        home()
        rule.onNodeWithContentDescription("Yearly summary").performClick()
        val list = rule.onNodeWithTag("home-diary")
        list.performScrollToNode(hasTestTag("year-breakdown"))
        rule.onNodeWithText("Full year breakdown · 2026").assertExists()
        rule.onNodeWithTag("year-breakdown").performClick()
        list.performScrollToNode(hasTestTag("breakdown-12"))
        list.performTouchInput { swipeUp(startY = height * .72f, endY = height * .35f) }
        rule.waitForIdle()
        val navigationTop = rule.onNodeWithTag("bottom-navigation").fetchSemanticsNode().boundsInRoot.top
        for (month in 11..12) {
            val row = rule.onNodeWithTag("breakdown-$month").assertIsDisplayed()
            assertTrue("The breakdown row for month $month must be above navigation",
                row.fetchSemanticsNode().boundsInRoot.bottom <= navigationTop)
        }
        VisualEvidence.capture("diary-year-breakdown", rule.onRoot().captureToImage())
        rule.onNodeWithTag("breakdown-11").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("November, 1 visit").assertIsSelected()
        rule.onNodeWithContentDescription("Monthly summary").assertIsSelected()
        rule.onNodeWithText("Movies in November").assertIsDisplayed()
        list.performScrollToNode(hasText("Synthetic November Film"))
        rule.onNodeWithText("Synthetic November Film").assertIsDisplayed()
        list.performScrollToNode(hasTestTag("year-breakdown"))
        rule.onNodeWithTag("year-breakdown").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
    }

    @Test fun changingYearPreservesSummaryAndTodayResetsIt() {
        home()
        rule.onNodeWithContentDescription("Yearly summary").performClick()
        rule.onNodeWithContentDescription("Previous year").performClick()
        rule.onNodeWithText("2025 · January – December").assertIsDisplayed()
        rule.onNodeWithContentDescription("Yearly summary").assertIsSelected()
        rule.onNodeWithContentDescription("December, 0 visits").assertIsSelected()
        rule.onNodeWithText("Back to this month").performClick()
        rule.onNodeWithText("Movies in December").assertIsDisplayed()
        rule.onNodeWithContentDescription("Monthly summary").assertIsSelected()
        rule.onNodeWithText("Back to this month").assertDoesNotExist()
    }

    @Test fun searchEmptyStateAndRoundedSavings() {
        home(listOf(films.first().copy(paid = 1.0, saved = 2.0), films.last()))
        rule.onAllNodesWithText("67%").onFirst().assertIsDisplayed()
        rule.onNodeWithTag("diary-search").performTextInput("no such cinema")
        rule.onNodeWithText("No matching screenings").assertIsDisplayed()
        rule.onNodeWithText("Try another title or cinema.").assertIsDisplayed()
        rule.onNodeWithTag("summary-carousel").assertDoesNotExist()
        rule.onNodeWithContentDescription("Clear search").performClick()
        rule.onNodeWithContentDescription("December, 1 visit").assertIsSelected()
        rule.onNodeWithTag("summary-carousel").assertExists()
    }

    @Test fun diarySearchAcrossMonths(){
        var chosen=""
        rule.setContent{
            MaterialTheme(colorScheme=dctColorScheme(false),typography=DctTypography){
                HomeSurface(false, {}) {
                    Diary(films,december,december,{},{chosen=it.id},{},{}) {
                        CinemaHeader("Home", false, null, {}, {}, {}, {}, {}, false)
                    }
                }
            }
        }
        val search = rule.onNodeWithTag("diary-search")
        val list = rule.onNodeWithTag("home-diary")
        val clear = rule.onNodeWithContentDescription("Clear search")
        rule.onNodeWithContentDescription("Yearly summary").performClick()
        search.performTextInput("  ")
        clear.assertDoesNotExist()
        search.performTextReplacement("Synthetic November")
        search.performImeAction()
        search.assertIsNotFocused()
        rule.onNodeWithText("Search results").assertIsDisplayed()
        rule.onNodeWithContentDescription("Yearly summary").assertDoesNotExist()
        rule.onNodeWithText("Synthetic December Film").assertDoesNotExist()
        VisualEvidence.capture("diary-search", rule.onRoot().captureToImage())
        rule.onNodeWithText("Synthetic November Film").assertIsDisplayed().performClick()
        rule.runOnIdle{assertEquals("102",chosen)}
        search.performTextReplacement("No synthetic match")
        search.performImeAction()
        rule.onNodeWithText("No matching screenings").assertIsDisplayed()
        VisualEvidence.capture("diary-search-empty", rule.onRoot().captureToImage())
        clear.performClick()
        search.assertIsFocused()
        search.performImeAction()
        list.performScrollToNode(hasText("2026 · January – December"))
        rule.onNodeWithContentDescription("Yearly summary").assertIsSelected()
        rule.onNodeWithContentDescription("December, 1 visit").assertIsSelected()
    }
    @Test fun masterpieceGridOpensCorrectScreening() {
        var chosen = ""
        val collection = listOf(
            films.first(),
            films.last().copy(id = "103", title = "Synthetic Action Film", masterpiece = true, rating = 3.0, genre = "Action"),
            films.last().copy(id = "104", title = "Synthetic Rated Film", masterpiece = true, rating = 5.0, genre = "Drama")
        )
        rule.setContent {
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                Surface(Modifier.fillMaxSize().dctBackdrop(false), color = Color.Transparent, contentColor = DctForeground) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        CinemaHeader("Masterpiece", false, null, {}, {}, {}, {}, {}, false)
                        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)) {
                            Masterpieces(collection, { chosen = it.id }, {})
                        }
                        CinemaTabBar("Masterpiece", false) {}
                    }
                }
            }
        }
        rule.onNodeWithText("Total Masterpieces").assertIsDisplayed()
        rule.onNodeWithText("All (3)").assertIsSelected()
        rule.waitForIdle()
        VisualEvidence.capture("masterpiece-grid", rule.onRoot().captureToImage())
        rule.onNodeWithText("Drama (2)").performClick().assertIsSelected()
        rule.onNodeWithText("Synthetic Action Film").assertDoesNotExist()
        rule.onNodeWithText("Synthetic December Film").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("masterpiece-format-101", useUnmergedTree = true).assertIsDisplayed()
        rule.waitForIdle()
        VisualEvidence.capture("masterpiece-filtered", rule.onRoot().captureToImage())
        rule.onNodeWithText("Synthetic December Film").performClick()
        rule.runOnIdle { assertEquals("101", chosen) }
        val grid = rule.onNodeWithTag("masterpiece-grid")
        grid.performScrollToNode(hasTestTag("masterpiece-filters"))
        rule.onNodeWithTag("masterpiece-filters").performScrollToNode(hasText("Highest Rated"))
        rule.onNodeWithText("Highest Rated").performClick().assertIsSelected()
        grid.performScrollToNode(hasText("Synthetic Rated Film"))
        val first = rule.onNodeWithText("Synthetic Rated Film").fetchSemanticsNode().boundsInRoot.left
        val second = rule.onNodeWithText("Synthetic December Film").fetchSemanticsNode().boundsInRoot.left
        assertTrue("Highest-rated film should be in the first column", first < second)
        rule.onNodeWithText("Synthetic November Film").assertDoesNotExist()
    }
    @Test fun insightsSwitchesScopeAndViewingYear() {
        val records = films + films.last().copy(id = "105", title = "Synthetic Earlier Film", date = "2025-11-10",
            paid = 90.0, saved = 10.0, cinema = "Synthetic Archive", genre = "Action")
        rule.setContent {
            var period by remember { mutableStateOf(december) }
            MaterialTheme(colorScheme = dctColorScheme(false), typography = DctTypography) {
                Surface(Modifier.fillMaxSize().dctBackdrop(false), color = Color.Transparent, contentColor = DctForeground) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        CinemaHeader("Insights", false, null, {}, {}, {}, {}, {}, false)
                        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)) {
                            Insights(records, period, { period = it }, currentYear = 2026)
                        }
                        CinemaTabBar("Insights", false) {}
                    }
                }
            }
        }
        fun stat(label: String, value: String) = rule
            .onNode(hasText(value) and hasAnyAncestor(hasTestTag("insights-stat-$label")))
            .assertIsDisplayed()
        stat("Screenings", "2")
        stat("Total paid", "₹300")
        stat("Average ticket", "₹150")
        VisualEvidence.capture("insights-year", rule.onRoot().captureToImage())
        rule.onNodeWithText("All Time").performClick().assertIsSelected()
        stat("Screenings", "3")
        stat("Total paid", "₹390")
        stat("Average ticket", "₹130")
        VisualEvidence.capture("insights-all-time", rule.onRoot().captureToImage())
        rule.onNodeWithTag("insights-year").performClick()
        rule.onNodeWithText("2025").performClick()
        rule.onNodeWithText("2025", substring = false).assertIsSelected()
        stat("Screenings", "1")
        stat("Total paid", "₹90")
        rule.onNodeWithTag("insights-list").performScrollToNode(hasText("Avg 0.1 / mo"))
        rule.onNodeWithText("Avg 0.1 / mo").assertIsDisplayed()
        rule.onNodeWithTag("insights-list").performScrollToNode(hasContentDescription("November, 1 screening"))
        rule.onNodeWithContentDescription("November, 1 screening").assertIsDisplayed()
        rule.onNodeWithContentDescription("December, 0 screenings").assertIsDisplayed()
        VisualEvidence.capture("insights-month-chart", rule.onRoot().captureToImage())
    }

}

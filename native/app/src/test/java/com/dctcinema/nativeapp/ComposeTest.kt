package com.dctcinema.nativeapp

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = CinemaApplication::class, qualifiers = "w410dp-h900dp")
class ComposeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun isolatedColdLaunchAndRoutes() = with(compose) {
        mainClock.advanceTimeBy(2500)
        onNodeWithText("Screenings").assertExists()
        onNodeWithContentDescription("Add").performClick()
        onNodeWithText("Enter manually").performClick()
        onNodeWithText("Movie title").assertExists()
        onNodeWithText("Save screening").assertExists()
        Unit
    }

    @Test fun journalAndAccountTabs() = with(compose) {
        mainClock.advanceTimeBy(2500)
        onNodeWithText("Insights").performClick()
        onNodeWithText("Monthly average").assertExists()
        onNodeWithText("Masterpiece").performClick()
        onNodeWithText("Highest rated").assertExists()
        onNodeWithContentDescription("Settings").performClick()
        onNodeWithText("Data & backup").performClick()
        onNodeWithText("Preview file").assertExists()
        Unit
    }
}

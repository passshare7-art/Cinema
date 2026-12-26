package com.dctcinema.nativebeta

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeShellUiTest {
    @get:Rule val rule=createComposeRule()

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
        rule.waitForIdle()
        VisualEvidence.capture("navigation",rule.onRoot().captureToImage())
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

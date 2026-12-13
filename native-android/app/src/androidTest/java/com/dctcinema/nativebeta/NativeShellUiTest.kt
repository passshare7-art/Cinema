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
        var choice=""
        rule.setContent {
            MaterialTheme(colorScheme=dctColorScheme(false),typography=DctTypography) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    AddScreeningSheet(true,{choice="close"},{choice="scan"},{choice="manual"})
                }
            }
        }
        rule.onNodeWithText("SCAN CINEMA TICKET").assertIsDisplayed()
        rule.onNodeWithText("ADD MANUALLY").assertIsDisplayed()
        rule.waitForIdle()
        VisualEvidence.capture("add-screening",rule.onNode(isRoot() and hasAnyDescendant(hasText("Add a screening")),useUnmergedTree=true).captureToImage())
        rule.onNodeWithText("SCAN CINEMA TICKET").performClick()
        rule.runOnIdle { assertEquals("scan",choice) }
        rule.onNodeWithText("ADD MANUALLY").performClick()
        rule.runOnIdle { assertEquals("manual",choice) }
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
        VisualEvidence.capture("settings-account",rule.onNode(isRoot() and hasAnyDescendant(hasText("Settings")),useUnmergedTree=true).captureToImage())
        rule.onNodeWithText("Appearance").performClick()
        rule.onNodeWithText("Choose your appearance").assertIsDisplayed()
        rule.onNodeWithText("AMOLED").assertIsDisplayed()
        // Only inspect synthetic settings, never invoke real account/backend operations.
        rule.onNodeWithText("Account").performClick()
        rule.onNodeWithText("Your account").assertIsDisplayed()
        rule.runOnIdle{assertEquals(false,chosen)}
    }
}

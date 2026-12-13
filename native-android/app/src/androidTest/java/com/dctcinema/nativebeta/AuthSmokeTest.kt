package com.dctcinema.nativebeta

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AuthSmokeTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    private fun clickVisible(label:String){
        rule.waitUntil(15000){rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
        rule.waitForIdle()
    }
    @Test fun startupAndAuthNavigation(){
        rule.waitUntil(15000){rule.onAllNodesWithTag("auth-title").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithTag("auth-title").assertTextEquals("Sign in")
        rule.onNodeWithTag("auth-field-email").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("auth-field-password").performScrollTo().assertIsDisplayed()
        rule.waitForIdle()
        VisualEvidence.capture("auth-sign-in",rule.onRoot().captureToImage())
        clickVisible("Create account")
        rule.onNodeWithText("Create your account").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("auth-field-your name").performScrollTo().assertIsDisplayed()
        rule.waitForIdle()
        VisualEvidence.capture("auth-sign-up",rule.onRoot().captureToImage())
        clickVisible("Back to sign in")
        rule.onNodeWithTag("auth-title").performScrollTo().assertIsDisplayed().assertTextEquals("Sign in")
        clickVisible("Forgot password?")
        rule.onNodeWithText("Reset your password").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("auth-submit").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        clickVisible("Back to sign in")
        rule.onNodeWithTag("auth-title").performScrollTo().assertIsDisplayed().assertTextEquals("Sign in")
    }
}

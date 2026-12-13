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
        rule.waitUntil(15000){rule.onAllNodesWithText("Welcome back").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithText("Email").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Password").performScrollTo().assertIsDisplayed()
        rule.waitForIdle()
        VisualEvidence.capture("auth-sign-in")
        clickVisible("New here? Create an account")
        rule.onNodeWithText("Create your account").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Your name").performScrollTo().assertIsDisplayed()
        rule.waitForIdle()
        VisualEvidence.capture("auth-sign-up")
        clickVisible("Back to sign in")
        rule.onNodeWithText("Welcome back").performScrollTo().assertIsDisplayed()
        clickVisible("Forgot password?")
        rule.onNodeWithText("Reset your password").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Send reset link").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        clickVisible("Back to sign in")
        rule.onNodeWithText("Welcome back").performScrollTo().assertIsDisplayed()
    }
}

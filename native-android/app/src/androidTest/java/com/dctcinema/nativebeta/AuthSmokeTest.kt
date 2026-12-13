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
    @Test fun startupAndAuthNavigation(){
        rule.waitUntil(15000){rule.onAllNodesWithText("Welcome back").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithText("Email").assertIsDisplayed()
        rule.onNodeWithText("Password").assertIsDisplayed()
        rule.onNodeWithText("New here? Create an account").performClick()
        rule.onNodeWithText("Create your account").assertIsDisplayed()
        rule.onNodeWithText("Your name").assertIsDisplayed()
        rule.onNodeWithText("Back to sign in").performClick()
        rule.onNodeWithText("Forgot password?").performClick()
        rule.onNodeWithText("Reset your password").assertIsDisplayed()
        rule.onNodeWithText("Send reset link").assertIsDisplayed().assertIsNotEnabled()
        rule.onNodeWithText("Back to sign in").performClick()
        rule.onNodeWithText("Welcome back").assertIsDisplayed()
    }
}

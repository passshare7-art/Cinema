package com.dctcinema.nativebeta

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
        rule.onNodeWithText("Create your account").assertIsDisplayed()
        rule.onNodeWithTag("auth-field-your name").assertIsDisplayed()
        rule.onNodeWithTag("auth-submit").assertIsDisplayed().assertIsNotEnabled()
        val footer = rule.onNodeWithTag("auth-privacy")
        footer.assertIsDisplayed()
        val bottomInsetPx = rule.runOnIdle {
            checkNotNull(ViewCompat.getRootWindowInsets(rule.activity.window.decorView))
                .getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                .bottom
        }
        val safeBottom = rule.onRoot().getUnclippedBoundsInRoot().bottom -
            with(rule.density) { bottomInsetPx.toDp() }
        check(footer.getUnclippedBoundsInRoot().bottom <= safeBottom - 8.dp) {
            "The full registration privacy footer must fit above the bottom system inset."
        }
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


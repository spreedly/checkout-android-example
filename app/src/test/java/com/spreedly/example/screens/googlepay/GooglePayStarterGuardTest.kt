package com.spreedly.example.screens.googlepay

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.spreedly.googlepay.GooglePayCheckoutListener
import com.spreedly.googlepay.GooglePayEnvironment
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** An invalid form must keep both ways to start a checkout off the screen. */
@RunWith(RobolectricTestRunner::class)
class GooglePayStarterGuardTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `should show neither launch control for a PRODUCTION form that has issues`() {
        // Given PRODUCTION without a test card: invalid in a debug build for the missing card, and in a release
        // build for the environment itself, so a real card never reaches the sandbox gateway either way
        val production = GooglePayForm.SAMPLE.copy(environment = GooglePayEnvironment.PRODUCTION)

        // When the starter is drawn with the SDK ready
        composeRule.setContent {
            GooglePayStarter(
                form = production,
                sdkReady = true,
                checkoutListener = object : GooglePayCheckoutListener() {},
                checkoutNote = null,
                onButtonForm = {},
                onCheckoutTapped = {},
                onCheckoutNotStarted = {},
                sheetOpen = false,
                onOpenSheet = {},
            )
        }

        // Then the note replaces the controls: no Express sheet launcher is drawn
        composeRule.onNodeWithText("Fix the fields above to show the button.").assertIsDisplayed()
        composeRule.onAllNodesWithText(EXPRESS_SHEET_BUTTON_LABEL).assertCountEquals(0)
    }
}

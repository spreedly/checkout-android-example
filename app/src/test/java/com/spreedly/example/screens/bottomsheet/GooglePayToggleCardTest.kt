package com.spreedly.example.screens.bottomsheet

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The sample's "Wallet buttons" section: the Google Pay switch, its heading and the view model flag behind it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GooglePayToggleCardTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `should report the new value and read as a switch when the card is tapped`() {
        // Given
        val changes = mutableListOf<Boolean>()
        composeRule.setContent { GooglePayToggleCard(checked = true, onCheckedChange = changes::add) }

        // When
        composeRule.onNodeWithText("Google Pay button").performClick()

        // Then
        assertEquals(listOf(false), changes)
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertExists()
    }

    @Test
    fun `should offer the Google Pay button until the tester switches it off`() {
        // Given
        val viewModel = BottomSheetPaymentViewModel(ApplicationProvider.getApplicationContext())
        assertTrue(viewModel.googlePayEnabled.value)

        // When
        viewModel.setGooglePayEnabled(false)

        // Then
        assertFalse(viewModel.googlePayEnabled.value)

        // When
        viewModel.setGooglePayEnabled(true)

        // Then
        assertTrue(viewModel.googlePayEnabled.value)
    }

    @Test
    fun `should show a heading above the Google Pay switch and pass its changes on`() {
        // Given
        val changes = mutableListOf<Boolean>()
        composeRule.setContent {
            WalletButtonsConfigSection(googlePayEnabled = false, onGooglePayEnabledChange = changes::add)
        }

        // Then the section is announced as a heading
        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading) and hasText("Wallet buttons"))
            .assertExists()

        // When
        composeRule.onNodeWithText("Google Pay button").performClick()

        // Then
        assertEquals(listOf(true), changes)
    }
}

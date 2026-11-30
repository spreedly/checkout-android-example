package com.spreedly.example.screens.googlepay

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The button under the Google Pay button that opens the payment sheet. */
@RunWith(RobolectricTestRunner::class)
class ExpressSheetButtonTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `should report a tap when the sheet is closed`() {
        // Given
        var taps = 0
        composeRule.setContent { ExpressSheetButton(sheetOpen = false, onClick = { taps++ }) }

        // When
        composeRule.onNodeWithText(EXPRESS_SHEET_BUTTON_LABEL).assertIsEnabled().performClick()

        // Then
        assertEquals(1, taps)
    }

    @Test
    fun `should be disabled while the sheet is open`() {
        // Given
        composeRule.setContent { ExpressSheetButton(sheetOpen = true, onClick = {}) }

        // Then
        composeRule.onNodeWithText(EXPRESS_SHEET_BUTTON_LABEL).assertIsNotEnabled()
    }
}

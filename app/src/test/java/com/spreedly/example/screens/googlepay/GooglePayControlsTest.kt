package com.spreedly.example.screens.googlepay

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GooglePayControlsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val options = listOf("a" to "First", "b" to "Second", "c" to "Third")

    @Test
    fun `should report the chosen value when a choice chip is tapped`() {
        // Given
        var chosen = "a"
        composeRule.setContent {
            ChoiceRow(label = "Pick one", options = options, selected = chosen) { chosen = it }
        }

        // When
        composeRule.onNodeWithText("Second").performClick()

        // Then
        assertEquals("b", chosen)
        composeRule.onNodeWithText("Pick one").assertIsDisplayed()
    }

    @Test
    fun `should call onFocusLost only after the field had focus and lost it`() {
        // Given
        var lost = 0
        var text by mutableStateOf("")
        composeRule.setContent {
            Column {
                GooglePayTextField("Currency", text, null, onFocusLost = { lost++ }) { text = it }
                GooglePayTextField("Other", "", null) {}
            }
        }

        // When
        composeRule.onNodeWithText("Currency").performClick()
        composeRule.onNodeWithText("Other").performClick()

        // Then
        assertEquals(1, lost)
    }

    @Test
    fun `should show the local time under a valid date and the Pick button`() {
        // Given
        composeRule.setContent {
            GooglePayDateTimeField(
                label = "Charge date",
                value = "2026-11-13T15:30:00Z",
                error = null,
                hint = "Tap Pick",
            ) {}
        }

        // Then
        composeRule.onNodeWithText("Pick").assertIsDisplayed()
        composeRule.onNodeWithText("Local time:", substring = true).assertIsDisplayed()
    }

    @Test
    fun `should show the error instead of the local time when the date is rejected`() {
        // Given
        composeRule.setContent {
            GooglePayDateTimeField(
                label = "Charge date",
                value = "soon",
                error = "Date must be in the future",
                hint = "Tap Pick",
            ) {}
        }

        // Then
        composeRule.onNodeWithText("Date must be in the future").assertIsDisplayed()
        composeRule.onNodeWithText("Local time:", substring = true).assertDoesNotExist()
    }

    @Test
    fun `should open the date picker when Pick is tapped`() {
        // Given
        composeRule.setContent {
            GooglePayDateTimeField(label = "Charge date", value = "", error = null, hint = null) {}
        }

        // When
        composeRule.onNodeWithText("Pick").performClick()

        // Then
        composeRule.onNodeWithText("Next").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test
    fun `should announce a status line politely when it changes`() {
        // Given
        composeRule.setContent { PoliteNote(text = "Waiting for the SDK.") }

        // Then
        composeRule.onNodeWithText("Waiting for the SDK.")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test
    fun `should give a rejected field the message as its semantics error`() {
        // Given
        composeRule.setContent {
            GooglePayTextField(label = "Total price", value = "x", error = "Use digits and two decimals") {}
        }

        // Then
        composeRule.onNodeWithText("Total price")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Use digits and two decimals"))
    }

    @Test
    fun `should not mark a valid field as in error`() {
        // Given
        composeRule.setContent { GooglePayTextField(label = "Total price", value = "10.00", error = null) {} }

        // Then
        composeRule.onNodeWithText("Total price").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
    }

    @Test
    fun `should toggle a switch when its label is tapped and describe it as a switch`() {
        // Given
        var checked = false
        composeRule.setContent {
            SwitchRow(
                label = "Request the billing address",
                checked = checked,
                description = "Asks Google",
            ) { checked = it }
        }

        // When
        composeRule.onNodeWithText("Request the billing address").performClick()

        // Then
        assertEquals(true, checked)
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertExists()
    }

    @Test
    fun `should describe a foldable header as a button`() {
        // Given
        composeRule.setContent {
            SectionCard(title = "Metadata", expansion = SectionExpansion.START_CLOSED) { Text("Key rows") }
        }

        // Then
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).assertExists()
    }

    @Test
    fun `should add and remove a value when a multi-select chip is tapped`() {
        // Given
        val toggles = mutableListOf<Pair<String, Boolean>>()
        composeRule.setContent {
            ChipGroup(label = "Pick many", options = options, selected = setOf("a")) { value, checked ->
                toggles += value to checked
            }
        }

        // When
        composeRule.onNodeWithText("First").performClick()
        composeRule.onNodeWithText("Third").performClick()

        // Then
        assertEquals(listOf("a" to false, "c" to true), toggles)
    }

    @Test
    fun `should show the current value in the dropdown and report the picked option`() {
        // Given
        var picked: String? = null
        composeRule.setContent {
            GooglePayDropdown(label = "Type", selected = "First", options = options) { picked = it }
        }
        composeRule.onNodeWithText("First").assertIsDisplayed()

        // When
        composeRule.onNodeWithText("First").performClick()
        composeRule.onNodeWithText("Third").performClick()

        // Then
        assertEquals("c", picked)
    }

    @Test
    fun `should put the section title and hint on the card`() {
        // Given
        composeRule.setContent {
            SectionCard(title = "Merchant", hint = "Shown in the sheet") {}
        }

        // Then
        composeRule.onNodeWithText("Merchant").assertIsDisplayed()
        composeRule.onNodeWithText("Shown in the sheet").assertIsDisplayed()
    }

    @Test
    fun `should hide a closed group until its header is tapped and fold it again`() {
        // Given
        composeRule.setContent {
            SectionCard(title = "Metadata", expansion = SectionExpansion.START_CLOSED) { Text("Key rows") }
        }
        composeRule.onNodeWithText("Key rows").assertDoesNotExist()

        // When
        composeRule.onNodeWithText("Metadata").performClick()

        // Then
        composeRule.onNodeWithText("Key rows").assertIsDisplayed()
        composeRule.onNodeWithText("Metadata").performClick()
        composeRule.onNodeWithText("Key rows").assertDoesNotExist()
    }

    @Test
    fun `should show an open group first and let the header fold it`() {
        // Given
        composeRule.setContent {
            SectionCard(title = "Environment", expansion = SectionExpansion.START_OPEN) { Text("TEST or PRODUCTION") }
        }
        composeRule.onNodeWithText("TEST or PRODUCTION").assertIsDisplayed()

        // When
        composeRule.onNodeWithText("Environment").performClick()

        // Then
        composeRule.onNodeWithText("TEST or PRODUCTION").assertDoesNotExist()
    }

    @Test
    fun `should keep a group with required fields open and ignore taps on its header`() {
        // Given
        composeRule.setContent {
            SectionCard(title = "Merchant", expansion = SectionExpansion.ALWAYS_OPEN) { Text("Merchant name") }
        }

        // When
        composeRule.onNodeWithText("Merchant").performClick()

        // Then
        composeRule.onNodeWithText("Merchant name").assertIsDisplayed()
    }

    @Test
    fun `should open a closed group and keep it open while it has an error`() {
        // Given
        composeRule.setContent {
            SectionCard(title = "Cards", expansion = SectionExpansion.START_CLOSED, hasError = true) {
                Text("Choose at least one")
            }
        }

        // When
        composeRule.onNodeWithText("Cards").performClick()

        // Then
        composeRule.onNodeWithText("Choose at least one").assertIsDisplayed()
    }

    @Test
    fun `should show every choice in full even when they do not fit on one line`() {
        // Given
        val many = listOf("a" to "One-time", "b" to "Recurring", "c" to "A longer third choice", "d" to "Fourth")
        composeRule.setContent {
            Box(Modifier.width(220.dp)) {
                ChoiceRow(label = "How the shopper pays", options = many, selected = "a") { }
            }
        }

        // Then
        many.forEach { composeRule.onNodeWithText(it.second).assertIsDisplayed() }
    }

    @Test
    fun `should expose the chosen chip as selected and the others as not selected`() {
        // Given
        composeRule.setContent { ChoiceRow(label = "Pick one", options = options, selected = "b") { } }

        // Then
        composeRule.onNodeWithText("First").assertIsNotSelected()
        composeRule.onNodeWithText("Second").assertIsSelected()
        composeRule.onNodeWithText("Third").assertIsNotSelected()
    }

    @Test
    fun `should give a text field its label as part of the field`() {
        // Given
        composeRule.setContent { GooglePayTextField("Transaction id (optional)", "", null) { } }

        // Then the field node itself carries the label, so a screen reader names it
        composeRule.onNode(hasSetTextAction() and hasText("Transaction id (optional)")).assertIsDisplayed()
    }

    @Test
    fun `should keep both form actions readable at the largest font on a narrow screen`() {
        // Given a narrow screen at font scale 2
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                Box(Modifier.width(120.dp)) { GooglePayFormActions(onFillSampleValues = { }, onReset = { }) }
            }
        }

        // Then each button stays inside the 120 dp column and is wide enough to read: they wrap, not squeeze
        listOf("Fill sample values", "Reset").forEach { label ->
            val bounds = composeRule.onNodeWithText(label).getUnclippedBoundsInRoot()
            assertTrue("$label ends at ${bounds.right}", bounds.right <= 120.dp)
            assertTrue("$label is only ${bounds.width} wide", bounds.width >= 48.dp)
        }
    }
}

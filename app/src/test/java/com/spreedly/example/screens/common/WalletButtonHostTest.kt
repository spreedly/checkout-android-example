package com.spreedly.example.screens.common

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.spreedly.example.viewmodel.findActivityOrNull
import com.spreedly.sdk.ui.wallet.SpreedlyWalletButton
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WalletButtonHostTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class FakeWallet(
        override val id: String,
        private val available: Boolean,
        private val tag: String = "wallet_button",
        private val gate: CompletableDeferred<Unit>? = null,
        override val availabilityKey: Any = id,
    ) : SpreedlyWalletButton {
        var availabilityChecks = 0
        var hold: CompletableDeferred<Unit>? = null
        val clickedWith = mutableListOf<Activity>()

        override suspend fun isAvailable(activity: Activity): Boolean {
            availabilityChecks++
            gate?.await()
            hold?.await()
            return available
        }

        override fun onClick(activity: Activity) {
            clickedWith += activity
        }

        @Composable
        override fun Content(onClick: () -> Unit, modifier: Modifier) {
            Box(modifier = modifier.size(48.dp).testTag(tag).clickable(onClick = onClick))
        }
    }

    @Test
    fun `should draw the button only when it reports available`() {
        // Given
        val available = FakeWallet("a", available = true, tag = "available")
        val unavailable = FakeWallet("b", available = false, tag = "unavailable")

        // When
        composeRule.setContent {
            WalletButtonHost(button = available)
            WalletButtonHost(button = unavailable)
        }
        composeRule.waitForIdle()

        // Then
        composeRule.onNodeWithTag("available").assertExists()
        composeRule.onNodeWithTag("unavailable").assertDoesNotExist()
    }

    @Test
    fun `should show the unavailable content only after the check answered no`() {
        // Given
        val unavailable = FakeWallet("b", available = false, tag = "unavailable")
        val available = FakeWallet("a", available = true, tag = "available")

        // When
        composeRule.setContent {
            WalletButtonHost(button = unavailable) {
                Box(modifier = Modifier.size(10.dp).testTag("reason_for_unavailable"))
            }
            WalletButtonHost(button = available) {
                Box(modifier = Modifier.size(10.dp).testTag("reason_for_available"))
            }
        }
        composeRule.waitForIdle()

        // Then
        composeRule.onNodeWithTag("reason_for_unavailable").assertExists()
        composeRule.onNodeWithTag("reason_for_available").assertDoesNotExist()
    }

    @Test
    fun `should start the wallet flow with the host activity when the button is tapped`() {
        // Given
        val wallet = FakeWallet("a", available = true)
        composeRule.setContent { WalletButtonHost(button = wallet) }
        composeRule.waitForIdle()

        // When
        composeRule.onNodeWithTag("wallet_button").performClick()

        // Then
        assertEquals(listOf<Activity>(composeRule.activity), wallet.clickedWith)
    }

    @Test
    fun `should check availability again when the availability key of the button changes`() {
        // Given
        var wallet by mutableStateOf(FakeWallet("a", available = false, tag = "first", availabilityKey = "invalid"))
        composeRule.setContent { WalletButtonHost(button = wallet) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("first").assertDoesNotExist()

        // When
        val replacement = FakeWallet("a", available = true, tag = "second", availabilityKey = "valid")
        wallet = replacement
        composeRule.waitForIdle()

        // Then
        composeRule.onNodeWithTag("second").assertExists()
        assertEquals(1, replacement.availabilityChecks)
    }

    @Test
    fun `should not check again when only the instance changes`() {
        // Given a button built again on every recomposition with the same key
        val first = FakeWallet("a", available = true, tag = "first")
        var wallet by mutableStateOf(first)
        composeRule.setContent { WalletButtonHost(button = wallet) }
        composeRule.waitForIdle()

        // When
        val second = FakeWallet("a", available = true, tag = "second")
        wallet = second
        composeRule.waitForIdle()

        // Then the new instance is drawn, and only the first was asked
        composeRule.onNodeWithTag("second").assertExists()
        assertEquals(1, first.availabilityChecks)
        assertEquals(0, second.availabilityChecks)
    }

    @Test
    fun `should keep the button for the same wallet id while the new check runs`() {
        // Given
        var wallet by mutableStateOf(FakeWallet("a", available = true, tag = "first"))
        composeRule.setContent { WalletButtonHost(button = wallet) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("first").assertExists()

        // When
        val gate = CompletableDeferred<Unit>()
        wallet = FakeWallet("a", available = true, tag = "second", gate = gate, availabilityKey = "changed")
        composeRule.waitForIdle()

        // Then
        composeRule.onNodeWithTag("second").assertExists()
        gate.complete(Unit)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("second").assertExists()
    }

    @Test
    fun `should ignore a tap while the new check for the same wallet id is still running`() {
        // Given
        var wallet by mutableStateOf(FakeWallet("a", available = true, tag = "button"))
        composeRule.setContent { WalletButtonHost(button = wallet) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("button").performClick()
        assertEquals(1, wallet.clickedWith.size)

        // When the config changes and the new check has not finished
        val gate = CompletableDeferred<Unit>()
        val replacement = FakeWallet("a", available = true, tag = "button", gate = gate, availabilityKey = "changed")
        wallet = replacement
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("button").performClick()

        // Then the button stays up, and the tap is ignored
        composeRule.onNodeWithTag("button").assertExists()
        assertEquals(0, replacement.clickedWith.size)

        // When the new check answers
        gate.complete(Unit)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("button").performClick()

        // Then a tap is accepted again
        assertEquals(1, replacement.clickedWith.size)
    }

    @Test
    fun `should ignore a tap while the same wallet is rechecked for a new activity`() {
        // Given a ready answer for the host activity
        val wallet = FakeWallet("a", available = true, tag = "button")
        var context by mutableStateOf<Context>(composeRule.activity)
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides context) {
                WalletButtonHost(button = wallet)
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("button").performClick()
        assertEquals(1, wallet.clickedWith.size)

        // When the Activity changes and its check has not finished
        val second = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        wallet.hold = CompletableDeferred()
        context = second
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("button").performClick()

        // Then the button stays up, and the tap is ignored
        composeRule.onNodeWithTag("button").assertExists()
        assertEquals(1, wallet.clickedWith.size)

        // When the new Activity's check answers
        wallet.hold?.complete(Unit)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("button").performClick()

        // Then the tap uses that Activity
        assertEquals(listOf(composeRule.activity, second), wallet.clickedWith)
    }

    @Test
    fun `should hide the button when the new check for the same wallet id answers no`() {
        // Given
        var wallet by mutableStateOf(FakeWallet("a", available = true, tag = "first"))
        composeRule.setContent { WalletButtonHost(button = wallet) }
        composeRule.waitForIdle()

        // When
        wallet = FakeWallet("a", available = false, tag = "second", availabilityKey = "changed")
        composeRule.waitForIdle()

        // Then
        composeRule.onNodeWithTag("second").assertDoesNotExist()
    }

    @Test
    fun `should start hidden when the wallet id changes while the new check runs`() {
        // Given
        var wallet by mutableStateOf(FakeWallet("a", available = true, tag = "first"))
        composeRule.setContent { WalletButtonHost(button = wallet) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("first").assertExists()

        // When
        val gate = CompletableDeferred<Unit>()
        wallet = FakeWallet("b", available = true, tag = "other", gate = gate)
        composeRule.waitForIdle()

        // Then
        composeRule.onNodeWithTag("other").assertDoesNotExist()
        gate.complete(Unit)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("other").assertExists()
    }

    @Test
    fun `should give a short button a slot at least 48 dp tall`() {
        // Given
        val short = object : SpreedlyWalletButton {
            override val id = "short"

            override fun onClick(activity: Activity) = Unit

            @Composable
            override fun Content(onClick: () -> Unit, modifier: Modifier) {
                Box(modifier = modifier.size(width = 120.dp, height = 24.dp).testTag("short").clickable(onClick = onClick))
            }
        }

        // When
        composeRule.setContent { WalletButtonHost(button = short) }
        composeRule.waitForIdle()

        // Then
        composeRule.onNodeWithTag("short").onParent().assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `should find the activity behind wrapped contexts and none for an application context`() {
        // Given
        val activity = composeRule.activity
        val wrapped = ContextWrapper(ContextWrapper(activity))

        // Then
        assertEquals(activity, wrapped.findActivityOrNull())
        assertEquals(null, activity.applicationContext.findActivityOrNull())
    }
}

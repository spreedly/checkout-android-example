package com.spreedly.example.screens.common

import android.app.Activity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.spreedly.example.viewmodel.findActivityOrNull
import com.spreedly.sdk.ui.wallet.SpreedlyWalletButton

/**
 * Shows any [SpreedlyWalletButton] without knowing which wallet it is: asks `isAvailable`, draws
 * `Content` only when the answer is yes, and calls `onClick` when the button reports a tap. The
 * check runs again whenever [button] is replaced, for example when its config changes, and again when the
 * host Activity changes. While that check runs, the last answer for the same wallet id stays on screen so
 * the button does not blink, and a tap is ignored until the check for the key and Activity now on screen
 * finishes. A button with a different id starts hidden, and a new "no" hides the button again.
 * [unavailableContent] is shown once the check has answered "no", so a screen can say why there is no button.
 */
@Composable
fun WalletButtonHost(
    button: SpreedlyWalletButton,
    modifier: Modifier = Modifier,
    unavailableContent: @Composable () -> Unit = {},
) {
    val activity = LocalContext.current.findActivityOrNull()
    var available by remember(button.id) { mutableStateOf(false) }
    var checked by remember(button.id) { mutableStateOf(false) }
    // The key and Activity the current `available` answer belongs to. A new key or Activity keeps the old
    // answer on screen, but a tap waits until both match again.
    var answeredFor by remember(button.id) { mutableStateOf<Pair<Any?, Activity?>?>(null) }
    // Keyed on what decides the answer, not on the instance: a button built again with the same key is not asked again.
    val latestButton by rememberUpdatedState(button)
    LaunchedEffect(button.id to button.availabilityKey, activity) {
        val key = latestButton.availabilityKey
        val ready = activity != null && latestButton.isAvailable(activity)
        if (key != latestButton.availabilityKey) return@LaunchedEffect
        available = ready
        checked = true
        answeredFor = key to activity
    }
    val tapReady = answeredFor == (button.availabilityKey to activity)
    when {
        // The slot is at least 48 dp tall around Google's button, which is never resized or relabeled itself.
        available && activity != null ->
            Box(modifier = Modifier.heightIn(min = WALLET_SLOT_MIN_HEIGHT), contentAlignment = Alignment.Center) {
                button.Content(onClick = { if (tapReady) button.onClick(activity) }, modifier = modifier)
            }
        // Shown only after the check has answered, so nothing flashes while it runs.
        checked -> unavailableContent()
    }
}

private val WALLET_SLOT_MIN_HEIGHT = 48.dp

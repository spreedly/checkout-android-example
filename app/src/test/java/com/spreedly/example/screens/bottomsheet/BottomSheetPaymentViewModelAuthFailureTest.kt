package com.spreedly.example.screens.bottomsheet

import androidx.test.core.app.ApplicationProvider
import com.spreedly.example.utils.DemoSdkAuthSession
import com.spreedly.googlepay.GooglePayAttemptFailure
import com.spreedly.googlepay.GooglePayErrorCode
import com.spreedly.sdk.SpreedlySDKInitOptions
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class BottomSheetPaymentViewModelAuthFailureTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    /** A session whose refresh fails after calling the failure handler, which shows a snackbar nobody dismisses. */
    private fun session(refreshed: Boolean): DemoSdkAuthSession =
        mockk<DemoSdkAuthSession>(relaxed = true).also { session ->
            coEvery { session.ensureFreshAuth(any(), any(), any(), any(), any(), any()) } coAnswers {
                if (!refreshed) arg<suspend (Throwable) -> Unit>(5).invoke(IllegalStateException("auth backend down"))
                refreshed
            }
        }

    private fun viewModel(refreshed: Boolean, sheetOpen: Boolean): BottomSheetPaymentViewModel {
        val viewModel = BottomSheetPaymentViewModel(ApplicationProvider.getApplicationContext(), session(refreshed))
        if (sheetOpen) {
            viewModel.sdk.init(
                SpreedlySDKInitOptions(
                    environmentKey = "test_env_key",
                    nonce = "test_nonce",
                    timestamp = "1234567890",
                    signature = "test_signature",
                    certificateToken = "test_cert_token",
                ),
            )
            viewModel.sdk.expressCheckout()
            assertTrue(viewModel.sdk.showBottomSheet.value)
        }
        return viewModel
    }

    private fun failedAttempt() = GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422)

    @Test
    fun `should close the open sheet at once when the new signed set cannot be fetched`() {
        // Given an open sheet and a refresh that fails, with the failure snackbar still on screen
        val viewModel = viewModel(refreshed = false, sheetOpen = true)

        // When a Google Pay attempt in the sheet fails
        viewModel.googlePayCheckoutListener.onAttemptFailed(failedAttempt())

        // Then the sheet closes without waiting for the snackbar to go away
        assertFalse(viewModel.sdk.showBottomSheet.value)
    }

    @Test
    fun `should close the open sheet even when an earlier snackbar is still queued`() {
        // Given an open sheet and an earlier snackbar that nobody dismisses
        val viewModel = viewModel(refreshed = false, sheetOpen = true)
        CoroutineScope(Dispatchers.Main).launch { viewModel.snackbarHostState.showSnackbar("earlier message") }

        // When a Google Pay attempt in the sheet fails and the refresh fails too
        viewModel.googlePayCheckoutListener.onAttemptFailed(failedAttempt())

        // Then the queued snackbar does not hold the sheet open
        assertFalse(viewModel.sdk.showBottomSheet.value)
    }

    @Test
    fun `should leave the open sheet alone when the new signed set is fetched`() {
        // Given an open sheet and a refresh that succeeds
        val viewModel = viewModel(refreshed = true, sheetOpen = true)

        // When a Google Pay attempt in the sheet fails
        viewModel.googlePayCheckoutListener.onAttemptFailed(failedAttempt())

        // Then the sheet stays open, with its card form locked by the sheet until the set is in place
        assertTrue(viewModel.sdk.showBottomSheet.value)
    }

    @Test
    fun `should not open or close anything when the sheet is closed and the refresh fails`() {
        // Given a closed sheet and a refresh that fails
        val viewModel = viewModel(refreshed = false, sheetOpen = false)

        // When a Google Pay attempt fails
        viewModel.googlePayCheckoutListener.onAttemptFailed(failedAttempt())

        // Then it stays closed
        assertFalse(viewModel.sdk.showBottomSheet.value)
    }
}

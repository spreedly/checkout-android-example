package com.spreedly.example.screens.googlepay

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.spreedly.example.api.PurchaseAPIClient
import com.spreedly.example.api.PurchaseException
import com.spreedly.example.api.PurchaseResponse
import com.spreedly.example.api.PurchaseTransaction
import com.spreedly.example.repository.PaymentMethodRepository
import com.spreedly.example.utils.SdkSessionManager
import com.spreedly.googlepay.GooglePayAttemptFailure
import com.spreedly.googlepay.GooglePayCheckoutException
import com.spreedly.googlepay.GooglePayErrorCode
import com.spreedly.googlepay.GooglePayPaymentSummary
import com.spreedly.sdk.Spreedly
import com.spreedly.sdk.ui.PaymentResult
import com.spreedly.sdk.ui.ThreeDSChallengeResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GooglePayPaymentViewModelTest {
    private val resultFlow = MutableStateFlow<PaymentResult>(PaymentResult.Initial)
    private val challengeFlow = MutableStateFlow<ThreeDSChallengeResult>(ThreeDSChallengeResult.Initial)
    private val sdk = mockk<Spreedly>(relaxed = true)
    private val context = mockk<Context>(relaxed = true)
    private val purchaseClient = mockk<PurchaseAPIClient>()
    private val repository = mockk<PaymentMethodRepository>()
    private val sessionManager = mockk<SdkSessionManager>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { sdk.paymentResultFlow } returns resultFlow
        every { sdk.threeDSChallengeResultFlow } returns challengeFlow
        // A relaxed mock would hand back a State whose value is not a Boolean; the sheet is closed unless a test opens it
        every { sdk.showBottomSheet } returns mutableStateOf(false)
        coEvery { repository.retainPaymentMethod(any()) } returns Result.success(true)
        every { context.applicationContext } returns context
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.failure(
            IllegalStateException("offline"),
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun viewModel(form: GooglePayForm = GooglePayForm.SAMPLE) =
        GooglePayPaymentViewModel(context, sdk, purchaseClient, sessionManager, repository).also {
            it.update { _ -> form }
            it.observeResults()
        }

    private fun completed(token: String = "pm-token") =
        PaymentResult.Completed(token = token, paymentMethodType = "google_pay")

    private fun succeeded() = PurchaseResponse(
        PurchaseTransaction(succeeded = true, state = "succeeded", token = "tx-token", message = null),
    )

    @Test
    fun `should run the purchase with the token, amount and currency when a result completes`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()

        // When
        resultFlow.value = completed()

        // Then
        coVerify(exactly = 1) { purchaseClient.purchase("pm-token", 1000, "USD", any(), any()) }
        assertTrue(viewModel.result.value is GooglePayResult.Completed)
        assertEquals(GooglePayPurchaseState.Succeeded("tx-token", "succeeded"), viewModel.purchase.value)
    }

    @Test
    fun `should fail the purchase without calling the API when the total price is not a valid amount`() {
        // Given
        val viewModel = viewModel(GooglePayForm.SAMPLE.copy(totalPrice = "10,5"))

        // When
        resultFlow.value = completed()

        // Then
        coVerify(exactly = 0) { purchaseClient.purchase(any(), any(), any(), any(), any()) }
        assertTrue(viewModel.purchase.value is GooglePayPurchaseState.Failed)
    }

    @Test
    fun `should show the server status when the purchase API answers with an error`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } throws
            PurchaseException.ServerError(statusCode = 422, message = "Unprocessable", rawResponse = "")
        val viewModel = viewModel()

        // When
        resultFlow.value = completed()

        // Then
        val failed = viewModel.purchase.value as GooglePayPurchaseState.Failed
        assertTrue(failed.message.contains("422"))
    }

    @Test
    fun `should clear the purchase and report UNKNOWN for a failure that has no Google Pay code`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        resultFlow.value = completed()

        // When
        resultFlow.value = PaymentResult.Failed(
            PaymentResult.Failed.ErrorType.UNKNOWN_ERROR, "x", null, null, null, null, emptyList(), null,
        )

        // Then
        assertNull(viewModel.purchase.value)
        assertEquals("UNKNOWN", (viewModel.result.value as GooglePayResult.Failed).code)
    }

    @Test
    fun `should clear the purchase when the checkout is canceled`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        resultFlow.value = completed()

        // When
        resultFlow.value = PaymentResult.Canceled(paymentMethodType = "google_pay")

        // Then
        assertNull(viewModel.purchase.value)
        assertEquals(GooglePayResult.Canceled, viewModel.result.value)
    }

    @Test
    fun `should return to an empty form and result on reset`() {
        // Given
        val viewModel = viewModel()
        viewModel.fillSampleValues()

        // When
        viewModel.reset()

        // Then
        assertEquals(GooglePayForm(), viewModel.form.value)
        assertNull(viewModel.result.value)
    }

    private fun pending() =
        PurchaseResponse(
            PurchaseTransaction(succeeded = false, state = "pending", token = "tx-pending", message = null),
        )

    @Test
    fun `should make no purchase when nothing is due now and still retain the payment method`() {
        // Given
        viewModel(GooglePayForm.SAMPLE.copy(totalPrice = "0.00")).setRetain(true)

        // When
        resultFlow.value = completed()

        // Then
        coVerify(exactly = 0) { purchaseClient.purchase(any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { repository.retainPaymentMethod("pm-token") }
    }

    @Test
    fun `should retain the payment method after a succeeded purchase and say so`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        viewModel.setRetain(true)

        // When
        resultFlow.value = completed()

        // Then
        coVerify(exactly = 1) { repository.retainPaymentMethod("pm-token") }
        assertEquals("Payment method retained", viewModel.retainMessage.value)
    }

    @Test
    fun `should not retain a one-time payment by default`() {
        // Given a one-time payment and no change to the retain switch
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()

        // When the payment completes
        resultFlow.value = completed()

        // Then the payment method is not retained: the shopper did not agree to it
        assertEquals(false, viewModel.retain.value)
        coVerify(exactly = 0) { repository.retainPaymentMethod(any()) }
        assertNull(viewModel.retainMessage.value)
    }

    @Test
    fun `should retain by the choice made when the result arrived and not by a later change to the form`() {
        // Given a one-time payment whose purchase is still running
        val purchase = kotlinx.coroutines.CompletableDeferred<PurchaseResponse>()
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } coAnswers { purchase.await() }
        val viewModel = viewModel()
        resultFlow.value = completed()

        // When the shopper switches the next checkout to recurring, which turns the retain switch on
        viewModel.update { GooglePayForm.sampleFor(GooglePayPaymentType.RECURRING, java.time.Instant.now()) }
        assertEquals(true, viewModel.retain.value)
        purchase.complete(succeeded())

        // Then the one-time payment is still not retained: its shopper did not agree to it
        coVerify(exactly = 0) { repository.retainPaymentMethod(any()) }
    }

    @Test
    fun `should switch retention off when the form is reset to one-time`() {
        // Given a recurring form with the retain switch on
        val viewModel = viewModel()
        viewModel.update { GooglePayForm.sampleFor(GooglePayPaymentType.RECURRING, java.time.Instant.now()) }
        assertEquals(true, viewModel.retain.value)

        // When the screen is reset
        viewModel.reset()

        // Then the form is one-time again and so is the retain default
        assertEquals(false, viewModel.retain.value)
    }

    @Test
    fun `should start the retain switch on for a merchant-initiated type and off for one-time`() {
        // Given a one-time payment
        val viewModel = viewModel()
        assertEquals(false, viewModel.retain.value)

        // When the type changes to recurring, then back to one-time
        viewModel.update { GooglePayForm.sampleFor(GooglePayPaymentType.RECURRING, java.time.Instant.now()) }
        val recurring = viewModel.retain.value
        viewModel.update { GooglePayForm.sampleFor(GooglePayPaymentType.ONE_TIME, java.time.Instant.now()) }

        // Then its later charges need the retained payment method, and one-time payments do not
        assertEquals(true, recurring)
        assertEquals(false, viewModel.retain.value)
    }

    @Test
    fun `should not retain when the retain switch is off`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        viewModel.setRetain(false)

        // When
        resultFlow.value = completed()

        // Then
        coVerify(exactly = 0) { repository.retainPaymentMethod(any()) }
    }

    @Test
    fun `should show the retain failure and keep the purchase result`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        coEvery { repository.retainPaymentMethod(any()) } returns
            Result.failure(IllegalStateException("PUT https://backend.example.com/api/v1/payment_methods/pm-token/retain"))
        val viewModel = viewModel()
        viewModel.setRetain(true)

        // When
        resultFlow.value = completed()

        // Then
        // The error's own text carries the request URL, so the screen shows a fixed message
        assertEquals("Retain failed", viewModel.retainMessage.value)
        assertTrue(viewModel.purchase.value is GooglePayPurchaseState.Succeeded)
    }

    @Test
    fun `should not retain when the purchase failed`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } throws
            PurchaseException.ServerError(statusCode = 422, message = "declined", rawResponse = "")
        viewModel()

        // When
        resultFlow.value = completed()

        // Then
        coVerify(exactly = 0) { repository.retainPaymentMethod(any()) }
    }

    @Test
    fun `should run the 3DS challenge for a pending purchase and retain after it succeeds`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns pending()
        val viewModel = viewModel()
        viewModel.setRetain(true)

        // When
        resultFlow.value = completed()
        challengeFlow.value = ThreeDSChallengeResult.Success("managed-token")

        // Then
        coVerify(exactly = 1) { sdk.showThreeDSChallenge("tx-pending") }
        assertEquals(GooglePayPurchaseState.Succeeded("tx-pending", "authenticated with 3DS"), viewModel.purchase.value)
        coVerify(exactly = 1) { repository.retainPaymentMethod("pm-token") }
    }

    @Test
    fun `should report a failed or canceled challenge and not retain`() {
        listOf<ThreeDSChallengeResult>(
            ThreeDSChallengeResult.Failed.fromThrowable(IllegalStateException("x")),
            ThreeDSChallengeResult.Canceled,
        ).forEach { challenge ->
            // Given
            coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns pending()
            val viewModel = viewModel()
            resultFlow.value = completed()

            // When
            challengeFlow.value = challenge

            // Then
            assertTrue(viewModel.purchase.value is GooglePayPurchaseState.Failed)
            assertEquals("tx-pending", (viewModel.purchase.value as GooglePayPurchaseState.Failed).transactionToken)
        }
        coVerify(exactly = 0) { repository.retainPaymentMethod(any()) }
    }

    @Test
    fun `should ignore a challenge result when no challenge was started`() {
        // Given
        val viewModel = viewModel()

        // When
        challengeFlow.value = ThreeDSChallengeResult.Success("stray")

        // Then
        assertNull(viewModel.purchase.value)
    }

    @Test
    fun `should ignore a challenge result that arrives after a new checkout completed`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns pending()
        val viewModel = viewModel()
        resultFlow.value = completed("first")
        resultFlow.value = PaymentResult.Canceled(paymentMethodType = "google_pay")

        // When
        challengeFlow.value = ThreeDSChallengeResult.Success("late")

        // Then
        assertNull(viewModel.purchase.value)
        coVerify(exactly = 0) { repository.retainPaymentMethod("first") }
    }

    @Test
    fun `should ignore a challenge result that arrives after reset`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns pending()
        val viewModel = viewModel()
        resultFlow.value = completed()
        viewModel.reset()

        // When
        challengeFlow.value = ThreeDSChallengeResult.Success("late")

        // Then
        assertNull(viewModel.purchase.value)
    }

    @Test
    fun `should expose the initialization failure and not report the SDK as ready`() {
        // When
        val viewModel = viewModel()

        // Then
        assertEquals(false, viewModel.sdkReady.value)
        assertEquals("Initialization failed (IllegalStateException)", viewModel.sdkError.value)
    }

    @Test
    fun `should become ready and clear the error when a retry succeeds`() {
        // Given
        val viewModel = viewModel()
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.success(Unit)

        // When
        viewModel.retryInitialization()

        // Then
        assertEquals(true, viewModel.sdkReady.value)
        assertNull(viewModel.sdkError.value)
    }

    private fun googlePayFailure(code: GooglePayErrorCode) =
        PaymentResult.Failed(
            errorType = PaymentResult.Failed.ErrorType.UNKNOWN_ERROR,
            message = "failed",
            originalError = GooglePayCheckoutException(code, "failed"),
        )

    private fun readySdkViewModel(): GooglePayPaymentViewModel {
        every { sdk.isInitialized } returns true
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.success(Unit)
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        return viewModel()
    }

    @Test
    fun `should fetch fresh auth parameters after a completed checkout so the next one can tokenize`() {
        // Given: one init when the screen opens
        val viewModel = readySdkViewModel()

        // When
        resultFlow.value = completed()

        // Then: the init and the refresh after the result each initialize once; the helper's own observer call is a no-op
        coVerify(exactly = 2) { sessionManager.initializeSdk(any(), any(), any(), any()) }
        assertTrue(viewModel.result.value is GooglePayResult.Completed)
    }

    @Test
    fun `should fetch fresh auth parameters after a checkout that failed while tokenizing`() {
        // Given
        readySdkViewModel()

        // When
        resultFlow.value = googlePayFailure(GooglePayErrorCode.TOKENIZE_FAILED)

        // Then
        coVerify(atLeast = 2) { sessionManager.initializeSdk(any(), any(), any(), any()) }
    }

    @Test
    fun `should stop offering checkout and show the reason when the fresh auth parameters cannot be fetched`() {
        // Given a ready screen
        val viewModel = readySdkViewModel()
        assertTrue(viewModel.sdkReady.value)

        // When an attempt fails and the new signed set cannot be fetched
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.failure(
            IllegalStateException("auth backend down"),
        )
        viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))

        // Then the screen is not ready, so the next checkout is not offered with a spent set, and it says why
        assertEquals(false, viewModel.sdkReady.value)
        assertEquals("Could not fetch new auth parameters (IllegalStateException)", viewModel.sdkError.value)
    }

    @Test
    fun `should show only the status when the backend rejects the request for a new signed set`() {
        // Given a ready screen
        val viewModel = readySdkViewModel()

        // When the backend rejects the refresh: the exception's own text carries the request URL and the response text
        val rejected = runBlocking {
            val client = HttpClient(MockEngine) {
                engine { addHandler { respond(content = "secret server text", status = HttpStatusCode.BadGateway) } }
                expectSuccess = true
            }
            runCatching { client.get("https://backend.example.test/api/v1/auth/params") }.exceptionOrNull()!!
        }
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.failure(rejected)
        viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))

        // Then the screen shows the status, not the URL or the server text
        assertEquals("Request failed with status 502", viewModel.sdkError.value)
    }

    @Test
    fun `should offer checkout again when the retry after a failed refresh succeeds`() {
        // Given a screen that lost its readiness because the refresh failed
        val viewModel = readySdkViewModel()
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.failure(
            IllegalStateException("auth backend down"),
        )
        viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))
        assertEquals(false, viewModel.sdkReady.value)

        // When the backend is back and the shopper retries
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.success(Unit)
        viewModel.retryInitialization()

        // Then checkout is offered again and the error is gone
        assertTrue(viewModel.sdkReady.value)
        assertEquals(null, viewModel.sdkError.value)
    }

    @Test
    fun `should run one purchase for one result however often the screen recovered from a failed refresh`() {
        // Given a ready screen: its init registers the result observer, so only a retry could register another
        every { sdk.isInitialized } returns true
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.success(Unit)
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = GooglePayPaymentViewModel(context, sdk, purchaseClient, sessionManager, repository)
        viewModel.update { GooglePayForm.SAMPLE }

        // And the screen recovered twice: a failed refresh turned it off and a retry turned it on again
        repeat(2) {
            coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.failure(
                IllegalStateException("auth backend down"),
            )
            viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))
            assertEquals(false, viewModel.sdkReady.value)
            coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.success(Unit)
            viewModel.retryInitialization()
            assertTrue(viewModel.sdkReady.value)
        }

        // When one payment completes
        resultFlow.value = completed()

        // Then the purchase runs once, not once per recovery
        coVerify(exactly = 1) { purchaseClient.purchase("pm-token", 1000, "USD", any(), any()) }
    }

    @Test
    fun `should buy with the form the sheet was opened with when it was closed after a failed refresh`() {
        // Given a sheet opened from the sample form, and a form that changed after it opened
        val viewModel = readySdkViewModel()
        val opened = GooglePayForm.SAMPLE
        assertTrue(viewModel.openSheet(opened))
        viewModel.update { opened.copy(totalPrice = "25.00") }

        // When the new signed set cannot be fetched, the screen closes the sheet, and Google Pay completes afterwards
        every { sdk.showBottomSheet } returns mutableStateOf(true)
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.failure(
            IllegalStateException("auth backend down"),
        )
        viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))
        viewModel.onSheetClosed()
        resultFlow.value = completed()

        // Then the purchase uses the amount the sheet was opened with, not the later form
        coVerify(exactly = 1) { purchaseClient.purchase("pm-token", 1000, "USD", any(), any()) }
        assertEquals(opened, viewModel.purchaseForm.value)
    }

    @Test
    fun `should not carry the opened form over to a later checkout`() {
        // Given a sheet closed after a failed refresh whose Google Pay result never came
        val viewModel = readySdkViewModel()
        val opened = GooglePayForm.SAMPLE
        assertTrue(viewModel.openSheet(opened))
        every { sdk.showBottomSheet } returns mutableStateOf(true)
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.failure(
            IllegalStateException("auth backend down"),
        )
        viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))
        viewModel.onSheetClosed()
        every { sdk.showBottomSheet } returns mutableStateOf(false)

        // When a new checkout starts from another form and completes
        val later = opened.copy(totalPrice = "25.00")
        viewModel.onCheckoutTapped(later)
        resultFlow.value = completed()

        // Then it buys with its own form
        coVerify(exactly = 1) { purchaseClient.purchase("pm-token", 2500, "USD", any(), any()) }
    }

    @Test
    fun `should close the open payment sheet when the fresh auth parameters cannot be fetched`() {
        // Given a ready screen with the payment sheet open
        every { sdk.showBottomSheet } returns mutableStateOf(true)
        val viewModel = readySdkViewModel()

        // When an attempt fails and the new signed set cannot be fetched
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.failure(
            IllegalStateException("auth backend down"),
        )
        viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))

        // Then the sheet is closed, so its wallet row cannot offer Google Pay with a spent set and Retry is reachable
        verify(exactly = 1) { sdk.hideBottomSheet() }
        assertEquals(false, viewModel.sdkReady.value)
    }

    @Test
    fun `should not touch the payment sheet when the refresh fails and the sheet is closed`() {
        // Given a ready screen with no sheet open
        val viewModel = readySdkViewModel()

        // When the new signed set cannot be fetched
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.failure(
            IllegalStateException("auth backend down"),
        )
        viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))

        // Then there is nothing to close
        verify(exactly = 0) { sdk.hideBottomSheet() }
    }

    @Test
    fun `should offer checkout again when a later refresh succeeds after one that failed`() {
        // Given a ready screen that lost its readiness because a refresh failed
        val viewModel = readySdkViewModel()
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.failure(
            IllegalStateException("auth backend down"),
        )
        viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))
        assertEquals(false, viewModel.sdkReady.value)

        // When an attempt in the sheet that is still open fails again and this time the new set arrives
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.success(Unit)
        viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))

        // Then the screen is ready again and no longer shows Retry over a valid set
        assertTrue(viewModel.sdkReady.value)
        assertEquals(null, viewModel.sdkError.value)
    }

    @Test
    fun `should fetch one fresh set for a failed attempt and the failure that ends the checkout`() {
        // Given one init when the screen opens
        val viewModel = readySdkViewModel()

        // When an attempt fails inside Google's sheet and the checkout then ends with that failure
        viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))
        resultFlow.value = googlePayFailure(GooglePayErrorCode.TOKENIZE_FAILED)

        // Then one refresh covers both: a second one would add a backend call and could leave Retry on over a valid set
        coVerify(exactly = 2) { sessionManager.initializeSdk(any(), any(), any(), any()) }
    }

    @Test
    fun `should fetch a set for a failure of a new checkout when the earlier checkout ended without a result`() {
        // Given a failed attempt whose checkout never published a result, for example a result lost during a rotation
        val viewModel = readySdkViewModel()
        viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))
        coVerify(exactly = 2) { sessionManager.initializeSdk(any(), any(), any(), any()) }

        // When a new checkout starts and ends with a failure
        viewModel.onCheckoutTapped(GooglePayForm.SAMPLE)
        resultFlow.value = googlePayFailure(GooglePayErrorCode.TOKENIZE_FAILED)

        // Then the failure fetches its own set: the earlier attempt's fetch does not cover it
        coVerify(exactly = 3) { sessionManager.initializeSdk(any(), any(), any(), any()) }
    }

    @Test
    fun `should fetch fresh auth parameters as soon as an attempt fails inside the open sheet`() {
        // Given: one init when the screen opens
        val viewModel = readySdkViewModel()
        coVerify(exactly = 1) { sessionManager.initializeSdk(any(), any(), any(), any()) }

        // When an attempt fails while Google's sheet is still open: it may have spent the signed set the card form shares
        viewModel.checkoutListener.onAttemptFailed(GooglePayAttemptFailure(GooglePayErrorCode.TOKENIZE_FAILED, 422))

        // Then a fresh set is fetched at once, so the next attempt and the card form do not run into a 401
        coVerify(exactly = 2) { sessionManager.initializeSdk(any(), any(), any(), any()) }
    }

    @Test
    fun `should fetch fresh auth parameters after any failure while the payment sheet is open`() {
        // Given the payment sheet is open: a failure before tokenizing still locks its card form until the app re-inits
        every { sdk.showBottomSheet } returns mutableStateOf(true)
        readySdkViewModel()

        // When Google Pay fails before it reached Spreedly
        resultFlow.value = googlePayFailure(GooglePayErrorCode.SHEET_ERROR)

        // Then a fresh set is fetched, so the card form is not left locked
        coVerify(atLeast = 2) { sessionManager.initializeSdk(any(), any(), any(), any()) }
    }

    @Test
    fun `should keep the auth parameters after a canceled checkout or a failure before tokenizing`() {
        // Given
        readySdkViewModel()

        // When
        resultFlow.value = PaymentResult.Canceled(paymentMethodType = "google_pay")
        resultFlow.value = googlePayFailure(GooglePayErrorCode.INVALID_CONFIG)

        // Then
        coVerify(exactly = 1) { sessionManager.initializeSdk(any(), any(), any(), any()) }
    }

    @Test
    fun `should not initialize again once the SDK is ready`() {
        // Given
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.success(Unit)
        val viewModel = viewModel()

        // When
        viewModel.retryInitialization()

        // Then
        coVerify(exactly = 1) { sessionManager.initializeSdk(any(), any(), any(), any()) }
        assertEquals(true, viewModel.sdkReady.value)
    }

    @Test
    fun `should show the approved card and a failed attempt until the result arrives`() {
        // Given
        val viewModel = viewModel()

        // When the shopper approves a card
        viewModel.checkoutListener.onPaymentAuthorized(GooglePayPaymentSummary("VISA", "1234"))

        // Then
        assertEquals(
            "Approved in the sheet: VISA ending 1234. Creating the payment method...",
            viewModel.checkoutNote.value,
        )

        // When the attempt fails
        viewModel.checkoutListener.onAttemptFailed(
            GooglePayAttemptFailure(
                GooglePayErrorCode.TOKENIZE_FAILED,
                422,
            ),
        )
        assertTrue(viewModel.checkoutNote.value!!.contains("HTTP 422"))

        // When the final result arrives
        resultFlow.value = PaymentResult.Canceled(paymentMethodType = "google_pay")

        // Then
        assertNull(viewModel.checkoutNote.value)
    }

    @Test
    fun `should word the notes without a network, digits or status`() {
        assertEquals(
            "Approved in the sheet: card. Creating the payment method...",
            authorizedNote(GooglePayPaymentSummary(null, null)),
        )
        assertEquals(
            "Attempt failed (TOKENIZE_TIMEOUT). Follow the message in Google's sheet.",
            attemptFailedNote(
                GooglePayAttemptFailure(
                    GooglePayErrorCode.TOKENIZE_TIMEOUT,
                ),
            ),
        )
        assertEquals(
            "Attempt failed (TOKENIZE_FAILED, HTTP 402). Follow the message in Google's sheet.",
            attemptFailedNote(
                GooglePayAttemptFailure(
                    code = GooglePayErrorCode.TOKENIZE_FAILED,
                    httpStatus = 402,
                ),
            ),
        )
        assertEquals(
            "Attempt failed (TOKENIZE_FAILED, HTTP 401, errors.nonce_already_used). Follow the message in Google's sheet.",
            attemptFailedNote(
                GooglePayAttemptFailure(
                    code = GooglePayErrorCode.TOKENIZE_FAILED,
                    httpStatus = 401,
                    spreedlyErrorKey = "errors.nonce_already_used",
                ),
            ),
        )
    }

    @Test
    fun `should purchase with the form from the tap when the form changes after the card is approved`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        viewModel.onCheckoutTapped(GooglePayForm.SAMPLE)
        viewModel.checkoutListener.onPaymentAuthorized(GooglePayPaymentSummary("VISA", "1111"))

        // When the shopper edits the form and the sheet's result arrives
        viewModel.update { it.copy(totalPrice = "99.00") }
        viewModel.bindLaunchedForm(viewModel.form.value)
        resultFlow.value = completed()

        // Then
        coVerify(exactly = 1) { purchaseClient.purchase("pm-token", 1000, "USD", any(), any()) }
        assertEquals(GooglePayForm.SAMPLE.totalPrice, viewModel.purchaseForm.value?.totalPrice)
    }

    @Test
    fun `should purchase with the form from the tap when the form changes before the card is approved`() {
        // Given a sheet already launched with the sample total
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        viewModel.onCheckoutTapped(GooglePayForm.SAMPLE)

        // When the form changes, and only then does the sheet report the approved card
        viewModel.update { it.copy(totalPrice = "20.00") }
        viewModel.bindLaunchedForm(viewModel.form.value)
        viewModel.checkoutListener.onPaymentAuthorized(GooglePayPaymentSummary("VISA", "1111"))
        resultFlow.value = completed()

        // Then the purchase still uses the total the sheet was started with
        coVerify(exactly = 1) { purchaseClient.purchase("pm-token", 1000, "USD", any(), any()) }
        assertEquals(GooglePayForm.SAMPLE.totalPrice, viewModel.purchaseForm.value?.totalPrice)
    }

    @Test
    fun `should follow the latest bound form before the button is tapped`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        viewModel.bindLaunchedForm(GooglePayForm.SAMPLE)

        // When
        viewModel.bindLaunchedForm(GooglePayForm.SAMPLE.copy(totalPrice = "20.00"))
        resultFlow.value = completed()

        // Then
        coVerify(exactly = 1) { purchaseClient.purchase("pm-token", 2000, "USD", any(), any()) }
    }

    @Test
    fun `should follow the form again when the tap does not open a sheet`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        viewModel.onCheckoutTapped(GooglePayForm.SAMPLE)

        // When the launch is refused and the shopper edits the form
        viewModel.onCheckoutNotStarted()
        viewModel.update { it.copy(totalPrice = "20.00") }
        viewModel.bindLaunchedForm(viewModel.form.value)
        resultFlow.value = completed()

        // Then
        coVerify(exactly = 1) { purchaseClient.purchase("pm-token", 2000, "USD", any(), any()) }
    }

    @Test
    fun `should keep the open sheet's form when another tap does not start a checkout`() {
        // Given a sheet already open
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        viewModel.onCheckoutTapped(GooglePayForm.SAMPLE)
        viewModel.update { it.copy(totalPrice = "20.00") }

        // When a second tap is refused because a checkout is already running
        viewModel.onCheckoutTapped(viewModel.form.value)
        viewModel.onCheckoutNotStarted()
        resultFlow.value = completed()

        // Then
        coVerify(exactly = 1) { purchaseClient.purchase("pm-token", 1000, "USD", any(), any()) }
    }

    @Test
    fun `should keep the tapped form when reset runs during the checkout`() {
        // Given a sheet already launched with the sample total
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        viewModel.onCheckoutTapped(GooglePayForm.SAMPLE)
        viewModel.update { it.copy(totalPrice = "20.00") }

        // When reset is pressed before the result arrives
        viewModel.reset()
        resultFlow.value = completed()

        // Then the purchase still uses the total the sheet was started with
        coVerify(exactly = 1) { purchaseClient.purchase("pm-token", 1000, "USD", any(), any()) }
        assertEquals(GooglePayForm.SAMPLE.totalPrice, viewModel.purchaseForm.value?.totalPrice)
        assertEquals("20.00", viewModel.form.value.totalPrice)
    }

    @Test
    fun `should unlock the bound form after a result so the next checkout follows the form again`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        viewModel.onCheckoutTapped(GooglePayForm.SAMPLE)
        resultFlow.value = completed()

        // When
        viewModel.update { it.copy(totalPrice = "30.00") }
        viewModel.bindLaunchedForm(viewModel.form.value)
        resultFlow.value = completed("pm-token-2")

        // Then
        coVerify(exactly = 1) { purchaseClient.purchase("pm-token-2", 3000, "USD", any(), any()) }
    }

    // The express sheet: the SDK owns whether it is open, and the view model freezes the form it was opened with.
    private fun readyViewModel(sheetOpen: Boolean = false): GooglePayPaymentViewModel {
        every { sdk.showBottomSheet } returns mutableStateOf(sheetOpen)
        // A successful init starts the result observer itself, so it must not be started a second time here.
        coEvery { sessionManager.initializeSdk(any(), any(), any(), any()) } returns Result.success(Unit)
        return GooglePayPaymentViewModel(context, sdk, purchaseClient, sessionManager, repository).also {
            it.update { _ -> GooglePayForm.SAMPLE }
        }
    }

    @Test
    fun `should open the payment sheet once the SDK is ready`() {
        // Given
        val viewModel = readyViewModel()

        // When
        val opened = viewModel.openSheet(GooglePayForm.SAMPLE)

        // Then
        assertTrue(opened)
        verify(exactly = 1) { sdk.expressCheckout() }
    }

    @Test
    fun `should not open the payment sheet before the SDK is ready`() {
        // Given
        every { sdk.showBottomSheet } returns mutableStateOf(false)
        val viewModel = viewModel()

        // When
        val opened = viewModel.openSheet(GooglePayForm.SAMPLE)

        // Then
        assertEquals(false, opened)
        verify(exactly = 0) { sdk.expressCheckout() }
    }

    @Test
    fun `should not open a second sheet while one is already open`() {
        // Given
        val viewModel = readyViewModel(sheetOpen = true)

        // When
        val opened = viewModel.openSheet(GooglePayForm.SAMPLE)

        // Then
        assertEquals(false, opened)
        verify(exactly = 0) { sdk.expressCheckout() }
    }

    @Test
    fun `should not open the sheet while a Google Pay checkout holds the form`() {
        // Given a tap on the Google Pay button that is still waiting for its result
        val viewModel = readyViewModel()
        viewModel.onCheckoutTapped(GooglePayForm.SAMPLE)

        // When
        val opened = viewModel.openSheet(GooglePayForm.SAMPLE)

        // Then
        assertEquals(false, opened)
        verify(exactly = 0) { sdk.expressCheckout() }
    }

    @Test
    fun `should report the sheet state of the SDK`() {
        // Given
        val state = mutableStateOf(false)
        every { sdk.showBottomSheet } returns state
        val viewModel = viewModel()
        assertEquals(false, viewModel.sheetVisible.value)

        // When the SDK shows the sheet and later hides it after a payment
        state.value = true
        assertEquals(true, viewModel.sheetVisible.value)
        state.value = false

        // Then
        assertEquals(false, viewModel.sheetVisible.value)
    }

    @Test
    fun `should purchase with the form the sheet was opened with when the form changes while it is open`() {
        // Given
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = readyViewModel()
        viewModel.openSheet(GooglePayForm.SAMPLE)

        // When the form changes and a card payment in the sheet completes
        viewModel.update { it.copy(totalPrice = "99.00") }
        viewModel.bindLaunchedForm(viewModel.form.value)
        resultFlow.value = completed()

        // Then
        coVerify(exactly = 1) { purchaseClient.purchase("pm-token", 1000, "USD", any(), any()) }
        assertEquals(GooglePayForm.SAMPLE.totalPrice, viewModel.purchaseForm.value?.totalPrice)
    }

    @Test
    fun `should let the sheet open again after its Close button reports a cancel`() {
        // Given
        val viewModel = readyViewModel()
        viewModel.openSheet(GooglePayForm.SAMPLE)

        // When
        resultFlow.value = PaymentResult.Canceled(paymentMethodType = "card")

        // Then
        assertEquals(GooglePayResult.Canceled, viewModel.result.value)
        assertTrue(viewModel.openSheet(GooglePayForm.SAMPLE))
    }

    @Test
    fun `should keep the form frozen when a Google Pay tap in the open sheet is refused`() {
        // Given
        val viewModel = readyViewModel()
        viewModel.openSheet(GooglePayForm.SAMPLE)

        // When the Google Pay button in the sheet reports that its tap did not start a checkout
        viewModel.onCheckoutNotStarted()

        // Then the sheet's form is still held, so another open is refused
        assertEquals(false, viewModel.openSheet(GooglePayForm.SAMPLE))
    }

    @Test
    fun `should give the sheet the form the tap froze even when the form changes right after`() {
        // Given
        val viewModel = readyViewModel()
        viewModel.openSheet(GooglePayForm.SAMPLE)

        // When the form changes before the sheet recomposes
        viewModel.update { it.copy(totalPrice = "99.00", currencyCode = "EUR") }

        // Then the sheet still reads the tap-time form, and it is dropped when the sheet closes
        assertEquals(GooglePayForm.SAMPLE, viewModel.sheetForm.value)
        viewModel.onSheetClosed()
        assertNull(viewModel.sheetForm.value)
    }

    @Test
    fun `should release the form when the sheet closes without a result`() {
        // Given
        val viewModel = readyViewModel()
        viewModel.openSheet(GooglePayForm.SAMPLE)

        // When
        viewModel.onSheetClosed()

        // Then
        assertTrue(viewModel.openSheet(GooglePayForm.SAMPLE))
    }

    @Test
    fun `should keep a Google Pay freeze when the sheet closes after a result`() {
        // Given a sheet whose payment completed, then a Google Pay tap that froze the form
        val viewModel = readyViewModel()
        viewModel.openSheet(GooglePayForm.SAMPLE)
        resultFlow.value = PaymentResult.Canceled(paymentMethodType = "card")
        viewModel.onCheckoutTapped(GooglePayForm.SAMPLE)

        // When the sheet's close callback arrives late
        viewModel.onSheetClosed()

        // Then the Google Pay freeze is untouched
        assertEquals(false, viewModel.openSheet(GooglePayForm.SAMPLE))
    }

    @Test
    fun `should not release a Google Pay button freeze when the sheet was never opened`() {
        // Given
        val viewModel = readyViewModel()
        viewModel.onCheckoutTapped(GooglePayForm.SAMPLE)

        // When
        viewModel.onSheetClosed()

        // Then
        assertEquals(false, viewModel.openSheet(GooglePayForm.SAMPLE))
    }

    @Test
    fun `should drop a late purchase of an earlier checkout and retain only the current payment method`() {
        // Given a purchase for the first token that is still waiting for the server
        val firstAnswer = CompletableDeferred<PurchaseResponse>()
        coEvery { purchaseClient.purchase("first", any(), any(), any(), any()) } coAnswers { firstAnswer.await() }
        coEvery { purchaseClient.purchase("second", any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        viewModel.setRetain(true)
        resultFlow.value = completed("first")

        // When a second checkout completes and its purchase succeeds, then the first answer arrives
        resultFlow.value = completed("second")
        firstAnswer.complete(
            PurchaseResponse(
                PurchaseTransaction(succeeded = false, state = "gateway_processing_failed", token = "tx-first", message = null),
            ),
        )

        // Then the screen still shows the second purchase and only the second token was retained, once
        assertEquals(GooglePayPurchaseState.Succeeded("tx-token", "succeeded"), viewModel.purchase.value)
        coVerify(exactly = 1) { repository.retainPaymentMethod("second") }
        coVerify(exactly = 0) { repository.retainPaymentMethod("first") }
    }

    @Test
    fun `should not retain the second payment method when the first purchase succeeds late`() {
        // Given
        val firstAnswer = CompletableDeferred<PurchaseResponse>()
        coEvery { purchaseClient.purchase("first", any(), any(), any(), any()) } coAnswers { firstAnswer.await() }
        coEvery { purchaseClient.purchase("second", any(), any(), any(), any()) } returns
            PurchaseResponse(PurchaseTransaction(succeeded = false, state = "declined", token = "tx-2", message = null))
        val viewModel = viewModel()
        resultFlow.value = completed("first")
        resultFlow.value = completed("second")

        // When the first purchase succeeds after the second one failed
        firstAnswer.complete(succeeded())

        // Then the second payment method is not retained because of the first purchase
        coVerify(exactly = 0) { repository.retainPaymentMethod(any()) }
        assertTrue(viewModel.purchase.value is GooglePayPurchaseState.Failed)
    }

    @Test
    fun `should not repopulate the purchase when an earlier purchase answers after reset`() {
        // Given
        val answer = CompletableDeferred<PurchaseResponse>()
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } coAnswers { answer.await() }
        val viewModel = viewModel()
        resultFlow.value = completed("first")

        // When
        viewModel.reset()
        answer.complete(succeeded())

        // Then
        assertNull(viewModel.purchase.value)
        coVerify(exactly = 0) { repository.retainPaymentMethod(any()) }
    }

    // The real PurchaseAPIClient catches Exception, cancellation included, and throws NetworkError, so the
    // caller of a cancelled request sees an ordinary error and has to check that it is still current.
    private fun <T> CompletableDeferred<T>.awaitLikeTheRealClient(): suspend () -> T = {
        try {
            await()
        } catch (cancelled: CancellationException) {
            throw PurchaseException.NetworkError(cancelled)
        }
    }

    // On the main thread a cancelled coroutine resumes after the code that cancelled it has run, so the tests
    // below queue coroutines and run them on request instead of running them inside cancel().
    private fun queuedScheduler(): TestCoroutineScheduler =
        TestCoroutineScheduler().also { Dispatchers.setMain(StandardTestDispatcher(it)) }

    @Test
    fun `should not show the error of a cancelled purchase after reset`() {
        // Given a purchase that is waiting for the server
        val scheduler = queuedScheduler()
        val wait = CompletableDeferred<PurchaseResponse>().awaitLikeTheRealClient()
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } coAnswers { wait() }
        val viewModel = viewModel()
        scheduler.runCurrent()
        resultFlow.value = completed("first")
        scheduler.runCurrent()

        // When the form is reset, which cancels the request, and the client reports a network error
        viewModel.reset()
        scheduler.runCurrent()

        // Then the screen stays empty
        assertNull(viewModel.purchase.value)
    }

    @Test
    fun `should not let the cancelled purchase of an earlier checkout overwrite the current one`() {
        // Given
        val scheduler = queuedScheduler()
        val wait = CompletableDeferred<PurchaseResponse>().awaitLikeTheRealClient()
        val secondAnswer = CompletableDeferred<PurchaseResponse>()
        coEvery { purchaseClient.purchase("first", any(), any(), any(), any()) } coAnswers { wait() }
        coEvery { purchaseClient.purchase("second", any(), any(), any(), any()) } coAnswers { secondAnswer.await() }
        val viewModel = viewModel()
        scheduler.runCurrent()
        resultFlow.value = completed("first")
        scheduler.runCurrent()

        // When a second checkout completes, which cancels the first request, and its purchase is still running
        resultFlow.value = completed("second")
        scheduler.runCurrent()

        // Then the screen shows the second purchase as in progress, not the first one's network error
        assertEquals(GooglePayPurchaseState.InProgress, viewModel.purchase.value)
    }

    @Test
    fun `should not show the retain error of a cancelled retain after reset`() {
        // Given a retain call that is waiting for the server
        val scheduler = queuedScheduler()
        val wait = CompletableDeferred<Unit>()
        // The real service wraps the call in runCatching, which turns a cancellation into a failed Result
        coEvery { repository.retainPaymentMethod(any()) } coAnswers { runCatching { wait.await() }.map { true } }
        coEvery { purchaseClient.purchase(any(), any(), any(), any(), any()) } returns succeeded()
        val viewModel = viewModel()
        viewModel.setRetain(true)
        scheduler.runCurrent()
        resultFlow.value = completed("first")
        scheduler.runCurrent()

        // When the form is reset, which cancels the retain call, and the service reports the cancellation as a failure
        viewModel.reset()
        scheduler.runCurrent()

        // Then no retain message is shown
        assertNull(viewModel.retainMessage.value)
    }
}

package com.spreedly.example.utils

import com.spreedly.googlepay.GooglePayCheckoutException
import com.spreedly.googlepay.GooglePayErrorCode
import com.spreedly.sdk.ui.PaymentProcessingResult
import com.spreedly.sdk.ui.PaymentResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoAuthRefreshPolicyTest {

    @Test
    fun `should close the open sheet only when the fresh auth could not be fetched`() {
        // A sheet that stays open after a failed fetch keeps a wallet row that offers Google Pay with a spent set
        assertTrue(shouldCloseSheetAfterAuthRefresh(refreshed = false, sheetOpen = true))
        assertFalse(shouldCloseSheetAfterAuthRefresh(refreshed = false, sheetOpen = false))
        assertFalse(shouldCloseSheetAfterAuthRefresh(refreshed = true, sheetOpen = true))
        assertFalse(shouldCloseSheetAfterAuthRefresh(refreshed = true, sheetOpen = false))
    }

    @Test
    fun `should refresh when SDK is not initialized`() {
        assertTrue(shouldRefreshAuthBeforePayment(isInitialized = false, authConsumed = false))
    }

    @Test
    fun `should not refresh on first payment when auth is unused`() {
        assertFalse(shouldRefreshAuthBeforePayment(isInitialized = true, authConsumed = false))
    }

    @Test
    fun `should refresh after auth was consumed`() {
        assertTrue(shouldRefreshAuthBeforePayment(isInitialized = true, authConsumed = true))
    }

    @Test
    fun `Processing submit result consumes auth`() {
        assertTrue(shouldMarkAuthConsumedAfterSubmit(PaymentProcessingResult.Processing))
    }

    @Test
    fun `ValidationFailed submit result does not consume auth`() {
        assertFalse(
            shouldMarkAuthConsumedAfterSubmit(
                PaymentProcessingResult.ValidationFailed(invalidFields = emptyList()),
            ),
        )
    }

    @Test
    fun `Completed payment result consumes auth`() {
        assertTrue(shouldMarkAuthConsumedAfterPaymentResult(PaymentResult.Completed(token = "tok")))
    }

    @Test
    fun `API failed payment result consumes auth`() {
        assertTrue(
            shouldMarkAuthConsumedAfterPaymentResult(
                PaymentResult.Failed(
                    message = "error",
                    errorType = PaymentResult.Failed.ErrorType.API_ERROR,
                ),
            ),
        )
    }

    @Test
    fun `validation failed payment result does not consume auth`() {
        assertFalse(
            shouldMarkAuthConsumedAfterPaymentResult(
                PaymentResult.Failed(
                    message = "bad zip",
                    errorType = PaymentResult.Failed.ErrorType.UNKNOWN_ERROR,
                ),
            ),
        )
    }

    @Test
    fun `Google Pay failure consumes auth because its attempt may have spent the shared signed set`() {
        // Given a Google Pay failure: its error type is UNKNOWN_ERROR, but the attempt may have reached Spreedly
        val failure = PaymentResult.Failed(
            message = "failed",
            errorType = PaymentResult.Failed.ErrorType.UNKNOWN_ERROR,
            originalError = GooglePayCheckoutException(GooglePayErrorCode.SHEET_ERROR, "failed"),
        )

        // Then the next checkout fetches a fresh set, which also releases the card form the sheet locked
        assertTrue(shouldMarkAuthConsumedAfterPaymentResult(failure))
    }

    @Test
    fun `Canceled payment result does not consume auth`() {
        assertFalse(shouldMarkAuthConsumedAfterPaymentResult(PaymentResult.Canceled()))
    }
}

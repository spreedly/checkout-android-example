package com.spreedly.example.utils

import com.spreedly.googlepay.googlePayErrorCode
import com.spreedly.sdk.ui.PaymentProcessingResult
import com.spreedly.sdk.ui.PaymentResult

/**
 * When the demo should fetch fresh signed auth before starting another tokenization attempt.
 *
 * Spreedly auth params are single-use per tokenization attempt. Skip refresh while auth is still
 * unused so screen-load init is not duplicated on the first Pay click.
 */
internal fun shouldRefreshAuthBeforePayment(
    isInitialized: Boolean,
    authConsumed: Boolean,
): Boolean = !isInitialized || authConsumed

/**
 * Whether the payment sheet should close because the new signed set could not be fetched. An open sheet keeps its
 * wallet row, which would offer Google Pay with the spent set, and hides the screen's Retry behind it.
 */
internal fun shouldCloseSheetAfterAuthRefresh(refreshed: Boolean, sheetOpen: Boolean): Boolean =
    !refreshed && sheetOpen

/** Auth is consumed once tokenization reaches the API ([PaymentProcessingResult.Processing]). */
internal fun shouldMarkAuthConsumedAfterSubmit(result: PaymentProcessingResult): Boolean =
    result is PaymentProcessingResult.Processing

/**
 * Auth is consumed after terminal payment results from [com.spreedly.sdk.Spreedly.paymentResultFlow]. A Google Pay
 * failure counts although its error type is `UNKNOWN_ERROR`: its attempt may have reached Spreedly, and the payment
 * sheet keeps its card form locked until the app initializes again.
 */
internal fun shouldMarkAuthConsumedAfterPaymentResult(result: PaymentResult): Boolean =
    when (result) {
        is PaymentResult.Completed -> true
        is PaymentResult.Failed ->
            result.errorType == PaymentResult.Failed.ErrorType.API_ERROR ||
                result.errorType == PaymentResult.Failed.ErrorType.NETWORK_ERROR ||
                result.googlePayErrorCode != null
        else -> false
    }

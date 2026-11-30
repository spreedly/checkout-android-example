package com.spreedly.example.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Response from PUT `/api/v1/payment_methods/{token}/retain` on the Spreedly sample backend (Core passthrough).
 *
 * [com.spreedly.example.repository.PaymentMethodRepository] accepts a retain only when
 * [RetainTransaction.succeeded] is explicitly `true`.
 */
@Serializable
data class SpreedlyRetainTransactionResponse(
    @SerialName("transaction")
    val transaction: RetainTransaction? = null,
) {
    @Serializable
    data class RetainTransaction(
        @SerialName("succeeded")
        val succeeded: Boolean? = null,
        @SerialName("payment_method")
        val paymentMethod: BackendPaymentMethod? = null,
    )
}
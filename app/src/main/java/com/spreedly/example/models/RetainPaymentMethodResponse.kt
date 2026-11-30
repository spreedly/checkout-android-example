package com.spreedly.example.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Legacy retain shape for **custom** merchant demo backends (`success` / `message` / `payment_method`).
 *
 * The Spreedly-hosted sample backend uses [SpreedlyRetainTransactionResponse] instead.
 */
@Serializable
data class RetainPaymentMethodResponse(
    @SerialName("success")
    val success: Boolean,
    @SerialName("message")
    val message: String? = null,
    @SerialName("payment_method")
    val paymentMethod: BackendPaymentMethod? = null,
)

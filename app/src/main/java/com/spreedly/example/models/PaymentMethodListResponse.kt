package com.spreedly.example.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Response from `GET /api/v1/payment_methods` on a **custom** merchant demo backend.
 *
 * The Spreedly-hosted sample backend does not expose this route; the Android sample keeps saved
 * cards in local storage instead. [com.spreedly.example.AuthService.getPaymentMethods] remains for
 * backends that still implement the list API.
 */
@Serializable
data class PaymentMethodListResponse(
    @SerialName("payment_methods")
    val paymentMethods: List<BackendPaymentMethod> = emptyList(),
    @SerialName("count")
    val count: Int? = null,
)

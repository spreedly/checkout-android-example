package com.spreedly.example.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Payment method structure from backend API.
 *
 * Represents a payment method from the sample backend (retain response or legacy list payloads).
 * Supports multiple payment method types (credit cards, bank accounts, etc.).
 */
@Serializable
data class BackendPaymentMethod(
    @SerialName("token")
    val token: String,
    @SerialName("payment_method_type")
    val paymentMethodType: String,
    @SerialName("last_four_digits")
    val lastFourDigits: String? = null,
    @SerialName("card_type")
    val cardType: String? = null,
    @SerialName("full_name")
    val fullName: String? = null,
    @SerialName("month")
    val month: Int? = null,
    @SerialName("year")
    val year: Int? = null,
    @SerialName("address1")
    val address1: String? = null,
    @SerialName("city")
    val city: String? = null,
    @SerialName("state")
    val state: String? = null,
    @SerialName("zip")
    val zip: String? = null,
    @SerialName("created_at")
    val createdAt: String? = null,
    @SerialName("updated_at")
    val updatedAt: String? = null,
    @SerialName("verification_value_length")
    val verificationValueLength: Int? = null,
) {
    /**
     * Check if this is a credit card payment method.
     */
    fun isCreditCard(): Boolean = paymentMethodType == "credit_card"

    /**
     * Convert backend payment method to SavedPaymentMethod model.
     * Only supports credit card payment methods.
     *
     * @throws IllegalStateException if called on a non-credit-card payment method
     */
    fun toSavedPaymentMethod(): SavedPaymentMethod {
        require(isCreditCard()) {
            "Cannot convert non-credit-card payment method (type: $paymentMethodType) to SavedPaymentMethod"
        }
        val displayLastFour = validatedDisplayLastFour()
            ?: throw IllegalArgumentException("lastFourDigits must be four ASCII digits for credit card payment methods")
        requireNotNull(cardType) { "cardType is required for credit card payment methods" }

        return SavedPaymentMethod(
            token = token,
            lastFourDigits = displayLastFour,
            cardType = cardType,
            cardholderName = fullName,
            expiryMonth = month,
            expiryYear = year,
            addressLine1 = address1,
            city = city,
            state = state,
            zip = zip,
            savedAt = System.currentTimeMillis(),
        )
    }

    /** Four ASCII digits for display storage; rejects malformed backend display fields. */
    fun validatedDisplayLastFour(): String? {
        val raw = lastFourDigits ?: return null
        return if (raw.length == 4 && raw.all { it in '0'..'9' }) raw else null
    }
}

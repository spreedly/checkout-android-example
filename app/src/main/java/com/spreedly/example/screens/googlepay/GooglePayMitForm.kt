package com.spreedly.example.screens.googlepay

import androidx.compose.runtime.Immutable
import com.spreedly.googlepay.GooglePayIntroductoryPeriod
import com.spreedly.googlepay.GooglePayMerchantInitiated
import com.spreedly.googlepay.GooglePayMitPriceStatus
import com.spreedly.googlepay.GooglePayRecurrenceItem
import com.spreedly.googlepay.GooglePayRecurrencePeriod
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Which kind of Google Pay payment the screen sets up. */
enum class GooglePayPaymentType(val label: String) {
    ONE_TIME("One-time"),
    RECURRING("Recurring"),
}

/**
 * The terms for the recurring type, as the strings a person types. Blank optional text becomes
 * unset; a blank recurrence price means the price is not known yet.
 */
@Immutable
data class GooglePayMitForm(
    val itemLabel: String = "",
    val itemPrice: String = "",
    val period: GooglePayRecurrencePeriod = GooglePayRecurrencePeriod.MONTH,
    val periodCount: String = "1",
    val startDateTime: String = "",
    val endDateTime: String = "",
    val billingAgreement: String = "",
    val managementUrl: String = "",
    val introLabel: String = "",
    val introPrice: String = "",
    val introEnd: String = "",
) {
    /** The SDK type for [type], or `null` for a one-time payment. */
    fun toMerchantInitiated(type: GooglePayPaymentType): GooglePayMerchantInitiated? =
        when (type) {
            GooglePayPaymentType.ONE_TIME -> null
            GooglePayPaymentType.RECURRING -> GooglePayMerchantInitiated.Recurring(
                recurrenceItems = listOf(
                    GooglePayRecurrenceItem(
                        label = itemLabel,
                        price = itemPrice.blankToNull(),
                        recurrencePeriod = period,
                        priceStatus = statusFor(itemPrice),
                        recurrencePeriodCount = periodCount.trim().toIntOrNull() ?: 0,
                        billingInitialDateTime = startDateTime.blankToNull(),
                        billingFinalDateTime = endDateTime.blankToNull(),
                    ),
                ),
                billingAgreement = billingAgreement.blankToNull(),
                managementUrl = managementUrl.blankToNull(),
                introductoryPeriod = introductoryPeriod(),
            )
        }

    /** Set when any of the three introductory fields is filled, so a half-filled one shows its error. */
    private fun introductoryPeriod(): GooglePayIntroductoryPeriod? =
        if (introLabel.isBlank() && introPrice.isBlank() && introEnd.isBlank()) {
            null
        } else {
            GooglePayIntroductoryPeriod(label = introLabel, totalPrice = introPrice, endDateTime = introEnd)
        }

    private fun statusFor(price: String) =
        if (price.isBlank()) GooglePayMitPriceStatus.NOT_CURRENTLY_KNOWN else GooglePayMitPriceStatus.FINAL

    companion object {
        /** Days from now to the sample first billing. */
        private const val SAMPLE_START_DAYS = 7L

        /** Google rejects a management URL whose domain has no public suffix, so reserved names like .example fail. */
        private const val SAMPLE_MANAGEMENT_URL = "https://example.com/account"

        /** Fake terms for "Fill sample values"; dates are computed from [now] so they are always in the future. */
        fun sample(now: Instant): GooglePayMitForm =
            GooglePayMitForm(
                itemLabel = "Sample plan, monthly",
                itemPrice = "25.00",
                startDateTime = now.plus(SAMPLE_START_DAYS, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString(),
                billingAgreement = "Sample terms: billed until canceled.",
                managementUrl = SAMPLE_MANAGEMENT_URL,
            )
    }
}

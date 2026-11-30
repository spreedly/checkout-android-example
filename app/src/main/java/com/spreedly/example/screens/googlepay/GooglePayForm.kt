package com.spreedly.example.screens.googlepay

import androidx.compose.runtime.Immutable
import com.spreedly.app.BuildConfig
import com.spreedly.example.screens.common.Product
import com.spreedly.googlepay.GooglePayAuthMethod
import com.spreedly.googlepay.GooglePayBillingAddressFormat
import com.spreedly.googlepay.GooglePayBillingOptions
import com.spreedly.googlepay.GooglePayCardNetwork
import com.spreedly.googlepay.GooglePayCardOptions
import com.spreedly.googlepay.GooglePayCheckoutConfig
import com.spreedly.googlepay.GooglePayCheckoutOption
import com.spreedly.googlepay.GooglePayConfigIssue
import com.spreedly.googlepay.GooglePayEnvironment
import com.spreedly.googlepay.GooglePayPriceStatus
import com.spreedly.googlepay.GooglePayShippingAddressFormat
import com.spreedly.googlepay.GooglePayShippingAddressOptions
import com.spreedly.googlepay.GooglePayTransactionInfo
import com.spreedly.googlepay.ui.GooglePayButtonStyle
import com.spreedly.googlepay.ui.GooglePayButtonTheme
import com.spreedly.googlepay.ui.GooglePayButtonType
import java.math.BigDecimal
import java.time.Instant
import java.util.Locale

/** A card-type restriction: leave Google's default, accept explicitly, or refuse. */
enum class GooglePayTriState(val label: String, val value: Boolean?) {
    DEFAULT("Default", null),
    ALLOW("Allow", true),
    REFUSE("Refuse", false),
}

enum class GooglePayIssuerMode(val label: String) { NONE("None"), ALLOW("Allow only"), BLOCK("Block") }

@Immutable
data class GooglePayMetadataRow(val key: String = "", val value: String = "")

/**
 * What the screen's controls hold, as the strings a person types. The required price and currency
 * start empty on purpose: nothing is filled in unless the person asks for the sample values. The
 * merchant name is not a control, see [MERCHANT_NAME]. Card options start at the SDK's own defaults.
 */
@Immutable
data class GooglePayForm(
    val environment: GooglePayEnvironment = GooglePayEnvironment.TEST,
    val totalPrice: String = "",
    val currencyCode: String = "",
    val countryCode: String = "",
    val priceStatus: GooglePayPriceStatus = GooglePayPriceStatus.FINAL,
    val checkoutOption: GooglePayCheckoutOption? = null,
    val transactionId: String = "",
    val authMethods: Set<GooglePayAuthMethod> = GooglePayCardOptions().allowedAuthMethods.toSet(),
    val networks: Set<GooglePayCardNetwork> = GooglePayCardOptions().allowedCardNetworks.toSet(),
    val prepaid: GooglePayTriState = GooglePayTriState.DEFAULT,
    val credit: GooglePayTriState = GooglePayTriState.DEFAULT,
    val issuerMode: GooglePayIssuerMode = GooglePayIssuerMode.NONE,
    val issuerCountryCodes: String = "",
    val metadata: List<GooglePayMetadataRow> = emptyList(),
    val testCardNumber: String = "",
    val buttonTheme: GooglePayButtonTheme = GooglePayButtonStyle().theme,
    val buttonType: GooglePayButtonType = GooglePayButtonStyle().type,
    val buttonRadiusDp: String = "",
    val paymentType: GooglePayPaymentType = GooglePayPaymentType.ONE_TIME,
    val mit: GooglePayMitForm = GooglePayMitForm(),
    val requestBillingAddress: Boolean = false,
    val billingFormat: GooglePayBillingAddressFormat = GooglePayBillingAddressFormat.MIN,
    val requestAssuranceDetails: Boolean = false,
    val requestEmail: Boolean = false,
    val requestShippingAddress: Boolean = false,
    val shippingFormat: GooglePayShippingAddressFormat = GooglePayShippingAddressFormat.FULL,
) {
    // The generated toString would print the test card number.
    override fun toString(): String = "GooglePayForm(<redacted>)"

    /** The config the SDK would receive. Blank optional text becomes unset, never an empty string. */
    fun toConfig(additionalMetadata: Map<String, String> = emptyMap()): GooglePayCheckoutConfig {
        val issuerCodes = issuerCountryCodes.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        val mergedMetadata =
            metadata.filter { it.key.isNotBlank() }.associate { it.key to it.value } + additionalMetadata
        return GooglePayCheckoutConfig(
            merchantName = MERCHANT_NAME,
            environment = environment,
            transaction = GooglePayTransactionInfo(
                totalPrice = totalPrice,
                currencyCode = currencyCode,
                countryCode = countryCode.blankToNull(),
                totalPriceStatus = priceStatus,
                checkoutOption = checkoutOption,
                transactionId = transactionId.blankToNull(),
            ),
            card = GooglePayCardOptions(
                allowedAuthMethods = GooglePayAuthMethod.entries.filter { it in authMethods },
                allowedCardNetworks = GooglePayCardNetwork.entries.filter { it in networks },
                allowPrepaidCards = prepaid.value,
                allowCreditCards = credit.value,
                allowedIssuerCountryCodes = issuerCodes.takeIf { issuerMode == GooglePayIssuerMode.ALLOW },
                blockedIssuerCountryCodes = issuerCodes.takeIf { issuerMode == GooglePayIssuerMode.BLOCK },
            ),
            metadata = mergedMetadata,
            testCardNumber = testCardNumber.blankToNull(),
            merchantInitiated = mit.toMerchantInitiated(paymentType),
            billingAddress = if (requestBillingAddress) GooglePayBillingOptions(billingFormat) else null,
            assuranceDetailsRequired = requestAssuranceDetails,
            emailRequired = requestEmail,
            shippingAddress = if (requestShippingAddress) {
                GooglePayShippingAddressOptions(format = shippingFormat)
            } else {
                null
            },
        )
    }

    /**
     * Switches the environment. The test card number is allowed only in PRODUCTION, so leaving PRODUCTION drops
     * it instead of keeping a hidden value that would make the config invalid.
     */
    fun withEnvironment(value: GooglePayEnvironment): GooglePayForm =
        copy(
            environment = value,
            testCardNumber = if (value == GooglePayEnvironment.PRODUCTION) testCardNumber else "",
        )

    /** The currency trimmed and upper-cased, since the SDK only accepts ISO 4217 codes in capitals. */
    fun withNormalizedCurrency(): GooglePayForm = copy(currencyCode = currencyCode.trim().uppercase(Locale.ROOT))

    /** Switches the payment type; recurring suggests Google's Subscribe button text. */
    fun withPaymentType(type: GooglePayPaymentType): GooglePayForm {
        val subscribe = type == GooglePayPaymentType.RECURRING
        val suggested = when {
            subscribe -> GooglePayButtonType.SUBSCRIBE
            buttonType == GooglePayButtonType.SUBSCRIBE -> GooglePayButtonStyle().type
            else -> buttonType
        }
        return copy(paymentType = type, buttonType = suggested)
    }

    /** This form with [product]'s price, the sample currency and the sample acquirer country set. */
    fun withProduct(product: Product): GooglePayForm =
        GooglePayAmount.fromCents(product.price).let { price ->
            copy(
                totalPrice = price,
                currencyCode = PRODUCT_CURRENCY,
                countryCode = PRODUCT_COUNTRY,
                mit = mit.copy(itemPrice = price),
            )
        }

    /** The product whose values the form holds, so a manual edit clears the highlight. */
    fun selectedProduct(products: List<Product>): Product? =
        products.firstOrNull {
            withProduct(it).let { picked ->
                picked.totalPrice == totalPrice &&
                    picked.currencyCode == currencyCode &&
                    picked.countryCode == countryCode
            }
        }

    /** The total in cents for the purchase call, or `null` when the price is not a valid amount. */
    fun amountInCents(): Int? =
        totalPrice.takeIf { GooglePayAmount.isValid(it) }?.let { GooglePayAmount.toCents(it) }

    /**
     * Shown under the corner-radius field. Blank is the only unset value; text that is not a whole number, or a
     * negative one, is reported so the button style is never built from a value the shopper did not mean.
     */
    fun buttonRadiusError(): String? {
        val text = buttonRadiusDp.trim()
        if (text.isEmpty()) return null
        val radius = text.toIntOrNull() ?: return "Corner radius must be a whole number"
        return if (radius < 0) "Corner radius must be 0 or more" else null
    }

    /** The button look the controls describe. An invalid radius is left unset; [buttonRadiusError] reports it. */
    fun buttonStyle(): GooglePayButtonStyle =
        GooglePayButtonStyle(buttonTheme, buttonType, parsedRadius()?.takeIf { it >= 0 })

    private fun parsedRadius(): Int? = buttonRadiusDp.trim().toIntOrNull()

    /**
     * Problems from the SDK's own validation, keyed by field, first message per field. The sample talks to a sandbox
     * gateway, so PRODUCTION is only safe in a debuggable build with a test card number: a release build cannot send a
     * test card (the SDK refuses it there), which would let a real card reach the gateway.
     */
    fun issues(debuggableBuild: Boolean = BuildConfig.DEBUG): GooglePayIssues {
        val issues = toConfig().validate().toIssueMap()
        val production = environment == GooglePayEnvironment.PRODUCTION
        val extra = when {
            production && !debuggableBuild -> "environment" to PRODUCTION_NEEDS_DEBUG_BUILD
            production && testCardNumber.isBlank() -> "testCardNumber" to TEST_CARD_REQUIRED
            else -> null
        }
        return GooglePayIssues(if (extra != null) issues + extra else issues)
    }

    companion object {
        /** The sample app is the merchant, so its name is fixed (the web sample app does the same). */
        const val MERCHANT_NAME = "Spreedly Demo"
        const val PRODUCT_CURRENCY = "USD"
        const val PRODUCT_COUNTRY = "US"

        /** In PRODUCTION the sample talks to a sandbox gateway, so a debug build must not send a real card to it. */
        const val TEST_CARD_REQUIRED =
            "Enter a test card number: in PRODUCTION a real card must not reach the sandbox gateway."

        /** A release build cannot send a test card, so PRODUCTION would send a real card to the sandbox gateway. */
        const val PRODUCTION_NEEDS_DEBUG_BUILD =
            "PRODUCTION needs a debuggable build with a test card number: a release build cannot send one, and a " +
                "real card must not reach the sandbox gateway."

        /** Fake values for "Fill sample values"; no control starts with them. */
        val SAMPLE = sampleFor(GooglePayPaymentType.ONE_TIME, Instant.EPOCH)

        /** Fake values for [type]; merchant-initiated dates are computed from [now]. */
        fun sampleFor(type: GooglePayPaymentType, now: Instant): GooglePayForm =
            GooglePayForm(
                totalPrice = when (type) {
                    GooglePayPaymentType.ONE_TIME -> "10.00"
                    GooglePayPaymentType.RECURRING -> "25.00"
                },
                currencyCode = PRODUCT_CURRENCY,
                countryCode = PRODUCT_COUNTRY,
                mit = if (type == GooglePayPaymentType.ONE_TIME) GooglePayMitForm() else GooglePayMitForm.sample(now),
            ).withPaymentType(type)
    }
}

/** `null` for a blank text field, so an empty control sends nothing. */
internal fun String.blankToNull(): String? = takeIf { it.isNotBlank() }

internal fun List<GooglePayConfigIssue>.toIssueMap(): Map<String, String> =
    groupBy { it.field }.mapValues { (_, issues) -> issues.first().message }

/** The SDK's validation messages, one per field, in a form Compose can treat as stable. */
@Immutable
class GooglePayIssues(private val byField: Map<String, String>) {
    val keys: Set<String> get() = byField.keys

    operator fun get(field: String): String? = byField[field]

    fun isEmpty(): Boolean = byField.isEmpty()

    fun isNotEmpty(): Boolean = byField.isNotEmpty()
}

/** Google's price format as whole cents; the purchase call takes cents. */
internal object GooglePayAmount {
    private val format = Regex("^[0-9]+(\\.[0-9][0-9])?$")

    fun isValid(price: String): Boolean = format.matches(price)

    /** Cents as Google's price format (two decimals), without floating point. */
    fun fromCents(cents: Int): String = String.format(Locale.US, "%d.%02d", cents / 100, cents % 100)

    fun toCents(price: String): Int? =
        runCatching { BigDecimal(price).movePointRight(2).intValueExact() }.getOrNull()
}

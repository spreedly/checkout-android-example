package com.spreedly.example.screens.googlepay

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.spreedly.app.BuildConfig
import com.spreedly.example.screens.common.PaymentProductGrid
import com.spreedly.example.screens.common.Product
import com.spreedly.example.ui.theme.Spacing
import com.spreedly.googlepay.GooglePayAuthMethod
import com.spreedly.googlepay.GooglePayBillingAddressFormat
import com.spreedly.googlepay.GooglePayCardNetwork
import com.spreedly.googlepay.GooglePayCheckoutOption
import com.spreedly.googlepay.GooglePayEnvironment
import com.spreedly.googlepay.GooglePayPriceStatus
import com.spreedly.googlepay.GooglePayRecurrencePeriod
import com.spreedly.googlepay.GooglePayShippingAddressFormat
import com.spreedly.googlepay.ui.GooglePayButtonTheme
import com.spreedly.googlepay.ui.GooglePayButtonType
import java.text.NumberFormat
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale

internal typealias FormChange = ((GooglePayForm) -> GooglePayForm) -> Unit

/** Every control group of the playground, top to bottom. */
@SuppressLint("ComposeUnstableCollections") // small static product list
@Composable
internal fun GooglePaySections(
    form: GooglePayForm,
    products: List<Product>,
    onChange: FormChange,
    newTransactionId: () -> String,
    modifier: Modifier = Modifier,
) {
    val issues = form.issues()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        ProductSection(form, products, onChange)
        PaymentTypeSection(form, issues, onChange)
        EnvironmentSection(form, issues, onChange)
        TransactionSection(form, issues, onChange, newTransactionId)
        CardsSection(form, issues, onChange)
        ExtraDataSection(form, onChange)
        MetadataSection(form, issues, onChange)
        // A release build cannot send a test card (the SDK refuses it), so the field would only mislead there.
        if (form.environment == GooglePayEnvironment.PRODUCTION && BuildConfig.DEBUG) {
            TestCardSection(form, issues, onChange)
        }
        ButtonSection(form, onChange)
    }
}

@SuppressLint("ComposeUnstableCollections") // small static product list
@Composable
private fun ProductSection(form: GooglePayForm, products: List<Product>, onChange: FormChange) {
    SectionCard(
        title = "Select product",
        expansion = SectionExpansion.START_OPEN,
        hint = "Sets the total price, the currency (USD) and the acquirer country (US). You can still edit them below.",
    ) {
        PaymentProductGrid(
            products = products,
            selectedProduct = form.selectedProduct(products),
            onProductSelected = { product -> onChange { it.withProduct(product) } },
            enabled = true,
            formatPrice = { cents -> NumberFormat.getCurrencyInstance(Locale.US).format(cents / 100.0) },
        )
    }
}

@Composable
private fun PaymentTypeSection(form: GooglePayForm, issues: GooglePayIssues, onChange: FormChange) {
    SectionCard(
        title = "Payment type",
        hint = "Recurring shows its terms in the Google Pay sheet. This is a merchant-billed " +
            "card setup, not a Google Play Billing subscription: Google Pay must not sell digital goods or " +
            "subscriptions inside an Android app.",
    ) {
        ChoiceRow(
            label = "How the shopper pays",
            options = GooglePayPaymentType.entries.map { it to it.label },
            selected = form.paymentType,
        ) { value -> onChange { it.withPaymentType(value) } }
        when (form.paymentType) {
            GooglePayPaymentType.ONE_TIME -> Unit
            GooglePayPaymentType.RECURRING -> RecurringFields(form.mit, issues, onChange)
        }
        if (form.paymentType != GooglePayPaymentType.ONE_TIME) {
            GooglePayTextField(
                "Billing agreement (optional, 300 characters)",
                form.mit.billingAgreement,
                issues[BILLING_AGREEMENT],
            ) {
                value -> onChange { it.copy(mit = it.mit.copy(billingAgreement = value)) }
            }
            GooglePayTextField(
                "Management URL (optional, https)",
                form.mit.managementUrl,
                issues[MANAGEMENT_URL],
            ) { value ->
                onChange { it.copy(mit = it.mit.copy(managementUrl = value)) }
            }
            Text(
                "The total price above is the amount due now; use 0.00 for a free trial. After the first charge your " +
                    "server makes the later charges with Spreedly's stored-credential fields (see the guide).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecurringFields(mit: GooglePayMitForm, issues: GooglePayIssues, onChange: FormChange) {
    fun update(change: (GooglePayMitForm) -> GooglePayMitForm) = onChange { it.copy(mit = change(it.mit)) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        GooglePayTextField(
            "Plan label",
            mit.itemLabel,
            issues[MIT_LABEL],
        ) { value -> update { it.copy(itemLabel = value) } }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            GooglePayTextField(
                "Price per period (blank = unknown)",
                mit.itemPrice,
                issues[MIT_PRICE],
                modifier = Modifier.weight(1f),
                keyboardType = KeyboardType.Decimal,
            ) { value -> update { it.copy(itemPrice = value) } }
            GooglePayTextField(
                "Every N periods",
                mit.periodCount,
                issues[PERIOD_COUNT],
                modifier = Modifier.weight(1f),
                keyboardType = KeyboardType.Number,
            ) { value -> update { it.copy(periodCount = value) } }
        }
        GooglePayDropdown(
            label = "Period",
            selected = mit.period.name,
            options = GooglePayRecurrencePeriod.entries.map { it to it.name },
        ) { value -> update { it.copy(period = value) } }
        val example = rememberDateExample()
        BillingDateFields(mit, issues, example, ::update)
        IntroductoryPeriodFields(mit, issues, example, ::update)
    }
}

@Composable
private fun BillingDateFields(
    mit: GooglePayMitForm,
    issues: GooglePayIssues,
    example: String,
    update: ((GooglePayMitForm) -> GooglePayMitForm) -> Unit,
) {
    GooglePayDateTimeField(
        "First billing (optional)",
        mit.startDateTime,
        issues[MIT_DATE],
        hint = dateHint(example, "Tap Pick, or leave empty to bill from the first charge."),
    ) { value -> update { it.copy(startDateTime = value) } }
    GooglePayDateTimeField(
        "Last billing (optional)",
        mit.endDateTime,
        issues[RECURRENCE_ITEMS],
        hint = dateHint(example, "Tap Pick, or leave empty for no end date."),
    ) { value -> update { it.copy(endDateTime = value) } }
}

@Composable
private fun IntroductoryPeriodFields(
    mit: GooglePayMitForm,
    issues: GooglePayIssues,
    example: String,
    update: ((GooglePayMitForm) -> GooglePayMitForm) -> Unit,
) {
    GooglePayTextField("Introductory period label (optional)", mit.introLabel, issues[MIT_INTRO]) { value ->
        update { it.copy(introLabel = value) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        GooglePayTextField(
            "Introductory price",
            mit.introPrice,
            issues[MIT_INTRO],
            modifier = Modifier.weight(1f),
            keyboardType = KeyboardType.Decimal,
        ) { value -> update { it.copy(introPrice = value) } }
    }
    GooglePayDateTimeField(
        "Introductory period ends",
        mit.introEnd,
        issues[MIT_INTRO],
        hint = dateHint(example, "With an introductory period, the first billing above must be at or after this."),
    ) { value -> update { it.copy(introEnd = value) } }
}

@Composable
private fun ExtraDataSection(form: GooglePayForm, onChange: FormChange) {
    SectionCard(
        title = "Extra data from Google",
        expansion = SectionExpansion.START_CLOSED,
        hint = "All are off by default. None is logged.",
    ) {
        SwitchRow(
            label = "Request the billing address",
            checked = form.requestBillingAddress,
            description = "Google asks the shopper for a billing address and the SDK sends it to Spreedly with the " +
                "payment method. Turn it on when your gateway checks the address (AVS). The result then shows it.",
        ) { value -> onChange { it.copy(requestBillingAddress = value) } }
        if (form.requestBillingAddress) {
            ChoiceRow(
                label = "Address format",
                options = GooglePayBillingAddressFormat.entries.map { it to it.name },
                selected = form.billingFormat,
            ) { value -> onChange { it.copy(billingFormat = value) } }
        }
        SwitchRow(
            label = "Request assurance details",
            checked = form.requestAssuranceDetails,
            description = "Google reports how it verified the card. The result then shows accountVerified and " +
                "cardHolderAuthenticated, which are Google's answers; your own risk checks decide whether to step up.",
        ) { value -> onChange { it.copy(requestAssuranceDetails = value) } }
        SwitchRow(
            label = "Request the email",
            checked = form.requestEmail,
            description = "Google asks the shopper for an email and the SDK sends it to Spreedly on the payment " +
                "method. The result then shows it.",
        ) { value -> onChange { it.copy(requestEmail = value) } }
        SwitchRow(
            label = "Request the delivery address",
            checked = form.requestShippingAddress,
            description = "Google asks the shopper for a delivery address and the SDK sends it to Spreedly with the " +
                "payment method. The result then shows it.",
        ) { value -> onChange { it.copy(requestShippingAddress = value) } }
        if (form.requestShippingAddress) {
            ChoiceRow(
                label = "Delivery address format",
                options = GooglePayShippingAddressFormat.entries.map { it to it.name },
                selected = form.shippingFormat,
            ) { value -> onChange { it.copy(shippingFormat = value) } }
        }
    }
}

@Composable
private fun EnvironmentSection(form: GooglePayForm, issues: GooglePayIssues, onChange: FormChange) {
    SectionCard(
        title = "Environment",
        expansion = SectionExpansion.START_OPEN,
        hasError = issues["environment"] != null,
        hint = issues["environment"],
    ) {
        ChoiceRow(
            label = "Google Pay environment",
            options = GooglePayEnvironment.entries.map { it to it.name },
            selected = form.environment,
        ) { value -> onChange { it.withEnvironment(value) } }
    }
}

@Composable
private fun TransactionSection(
    form: GooglePayForm,
    issues: GooglePayIssues,
    onChange: FormChange,
    newTransactionId: () -> String,
) {
    SectionCard(title = "Transaction") {
        GooglePayTextField(
            "Total price (for example 10.00)",
            form.totalPrice,
            issues["totalPrice"],
            keyboardType = KeyboardType.Decimal,
        ) {
            value -> onChange { it.copy(totalPrice = value) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            GooglePayTextField(
                "Currency",
                form.currencyCode,
                issues["currencyCode"],
                modifier = Modifier.weight(1f),
                capitalization = KeyboardCapitalization.Characters,
                onFocusLost = { onChange { it.withNormalizedCurrency() } },
            ) { value -> onChange { it.copy(currencyCode = value) } }
            GooglePayTextField(
                "Country",
                form.countryCode,
                issues["countryCode"],
                modifier = Modifier.weight(1f),
                capitalization = KeyboardCapitalization.Characters,
            ) { value -> onChange { it.copy(countryCode = value) } }
        }
        Text(
            "Currency is an ISO 4217 code. Country is the acquirer's. It is optional for a one-time " +
                "payment, but required for a recurring plan and for EEA acquirers, and it must be BR " +
                "for the Brazilian networks (Electron, Maestro, Elo, Elo debit).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ChoiceRow(
            label = "Price status",
            options = GooglePayPriceStatus.entries.map { it to it.name },
            selected = form.priceStatus,
        ) { value -> onChange { it.copy(priceStatus = value) } }
        GooglePayFieldError(issues["totalPriceStatus"])
        GooglePayDropdown(
            label = "Checkout option",
            selected = form.checkoutOption?.name ?: NOT_SET,
            options = listOf<Pair<GooglePayCheckoutOption?, String>>(null to NOT_SET) +
                GooglePayCheckoutOption.entries.map { it to it.name },
        ) { value -> onChange { it.copy(checkoutOption = value) } }
        GooglePayFieldError(issues["checkoutOption"])
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            GooglePayTextField(
                "Transaction id (optional)",
                form.transactionId,
                null,
                modifier = Modifier.weight(1f),
            ) { value ->
                onChange { it.copy(transactionId = value) }
            }
            OutlinedButton(
                onClick = { val id = newTransactionId(); onChange { it.copy(transactionId = id) } },
            ) { Text("Generate") }
        }
    }
}

@Composable
private fun CardsSection(form: GooglePayForm, issues: GooglePayIssues, onChange: FormChange) {
    SectionCard(
        title = "Cards",
        expansion = SectionExpansion.START_CLOSED,
        hasError = listOf("allowedAuthMethods", "allowedCardNetworks", "issuerCountryCodes").any { issues[it] != null },
    ) {
        ChipGroup(
            label = "Authentication methods",
            options = GooglePayAuthMethod.entries.map { it to it.name },
            selected = form.authMethods,
        ) { value, checked ->
            onChange { it.copy(authMethods = if (checked) it.authMethods + value else it.authMethods - value) }
        }
        GooglePayFieldError(issues["allowedAuthMethods"])
        ChipGroup(
            label = "Card networks",
            options = GooglePayCardNetwork.entries.map { it to it.name },
            selected = form.networks,
        ) { value, checked ->
            onChange { it.copy(networks = if (checked) it.networks + value else it.networks - value) }
        }
        GooglePayFieldError(issues["allowedCardNetworks"])
        ChoiceRow(
            label = "Prepaid cards",
            options = GooglePayTriState.entries.map { it to it.label },
            selected = form.prepaid,
        ) { value -> onChange { it.copy(prepaid = value) } }
        ChoiceRow(
            label = "Credit cards",
            options = GooglePayTriState.entries.map { it to it.label },
            selected = form.credit,
        ) { value -> onChange { it.copy(credit = value) } }
        ChoiceRow(
            label = "Issuer countries",
            options = GooglePayIssuerMode.entries.map { it to it.label },
            selected = form.issuerMode,
        ) { value -> onChange { it.copy(issuerMode = value) } }
        if (form.issuerMode != GooglePayIssuerMode.NONE) {
            GooglePayTextField(
                "Country codes, comma separated (ISO 3166-1)",
                form.issuerCountryCodes,
                issues["issuerCountryCodes"],
                capitalization = KeyboardCapitalization.Characters,
            ) { value -> onChange { it.copy(issuerCountryCodes = value) } }
        }
    }
}

@Composable
private fun MetadataSection(form: GooglePayForm, issues: GooglePayIssues, onChange: FormChange) {
    SectionCard(
        title = "Metadata",
        expansion = SectionExpansion.START_CLOSED,
        hasError = issues["metadata"] != null,
        hint = "Key/value pairs sent with the payment method.",
    ) {
        form.metadata.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider()
            fun update(change: (GooglePayMetadataRow) -> GooglePayMetadataRow) = onChange { f ->
                f.copy(
                    metadata = f.metadata.mapIndexed { i, existing -> if (i == index) change(existing) else existing },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                GooglePayTextField(
                    "Key",
                    row.key,
                    null,
                    modifier = Modifier.weight(1f),
                ) { value -> update { it.copy(key = value) } }
                GooglePayTextField(
                    "Value",
                    row.value,
                    null,
                    modifier = Modifier.weight(1f),
                ) { value -> update { it.copy(value = value) } }
            }
            TextButton(
                onClick = { onChange { f -> f.copy(metadata = f.metadata.filterIndexed { i, _ -> i != index }) } },
            ) {
                Text("Remove row")
            }
        }
        GooglePayFieldError(issues["metadata"])
        OutlinedButton(
            onClick = { onChange { it.copy(metadata = it.metadata + GooglePayMetadataRow()) } },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Add metadata") }
    }
}

@Composable
private fun TestCardSection(form: GooglePayForm, issues: GooglePayIssues, onChange: FormChange) {
    SectionCard(
        title = "Test card number",
        expansion = SectionExpansion.START_CLOSED,
        hasError = issues["testCardNumber"] != null,
        hint = "Required with PRODUCTION in a debuggable build: replaces a real Google Pay card's payload " +
            "so no real card reaches a sandbox gateway. Never use it with Google's test card suite.",
    ) {
        GooglePayTextField(
            "Test card number",
            form.testCardNumber,
            issues["testCardNumber"],
            keyboardType = KeyboardType.NumberPassword,
            masked = true,
        ) {
            value -> onChange { it.copy(testCardNumber = value) }
        }
    }
}

@Composable
private fun ButtonSection(form: GooglePayForm, onChange: FormChange) {
    val radiusError = form.buttonRadiusError()
    SectionCard(
        title = "Button",
        expansion = SectionExpansion.START_CLOSED,
        hasError = radiusError != null,
    ) {
        ChoiceRow(
            label = "Theme",
            options = GooglePayButtonTheme.entries.map { it to it.name },
            selected = form.buttonTheme,
        ) { value -> onChange { it.copy(buttonTheme = value) } }
        GooglePayDropdown(
            label = "Type",
            selected = form.buttonType.name,
            options = GooglePayButtonType.entries.map { it to it.name },
        ) { value -> onChange { it.copy(buttonType = value) } }
        GooglePayTextField(
            "Corner radius (dp, blank = Google default)",
            form.buttonRadiusDp,
            radiusError,
            keyboardType = KeyboardType.Number,
        ) {
            value -> onChange { it.copy(buttonRadiusDp = value) }
        }
    }
}

private const val NOT_SET = "Not set"
private const val BILLING_AGREEMENT = "merchantInitiated.billingAgreement"
private const val MANAGEMENT_URL = "merchantInitiated.managementUrl"
private const val MIT_LABEL = "merchantInitiated.label"
private const val MIT_PRICE = "merchantInitiated.price"
private const val MIT_DATE = "merchantInitiated.dateTime"
private const val MIT_INTRO = "merchantInitiated.introductoryPeriod"
private const val PERIOD_COUNT = "merchantInitiated.recurrencePeriodCount"
private const val RECURRENCE_ITEMS = "merchantInitiated.recurrenceItems"

/** A valid future date-time for the hints, 30 days from now in UTC, to the second. */
@Composable
private fun rememberDateExample(): String = remember {
    Instant.now().plus(DATE_EXAMPLE_DAYS, ChronoUnit.DAYS)
        .truncatedTo(ChronoUnit.SECONDS).toString()
}

private fun dateHint(example: String, meaning: String) =
    "$meaning Typed format: year-month-day, T, time, Z for UTC. Example: $example"

private const val DATE_EXAMPLE_DAYS = 30L

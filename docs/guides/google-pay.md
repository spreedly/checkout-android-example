# Google Pay Integration Guide

Accept Google Pay in your Android app with the Spreedly SDK `:googlepay` module. Google's payment
sheet collects the card, Spreedly tokenizes it inside the sheet, and your app receives a Spreedly
payment method token.

## Table of Contents

- [Introduction](#introduction)
- [Prerequisites](#prerequisites)
- [Installation](#installation)
- [Quick start](#quick-start)
- [Java](#java)
- [Configuration](#configuration)
- [Subscriptions](#subscriptions)
- [Charging later: stored credentials](#charging-later-stored-credentials)
- [Handling results](#handling-results)
- [After the token: your server](#after-the-token-your-server)
- [Starting the checkout yourself](#starting-the-checkout-yourself)
- [Testing](#testing)
- [Going live](#going-live)
- [Branding and accessibility](#branding-and-accessibility)
- [Security](#security)
- [Error codes](#error-codes)
- [Limitations](#limitations)
- [Troubleshooting](#troubleshooting)

---

## Introduction

Google Pay is a token courier: what Google returns is an encrypted payload, not a card. The SDK passes
it to Spreedly unmodified and never decrypts it on the device. Spreedly Core decrypts it and returns a
payment method token that you use in a server-side transaction, as for any other payment method.

- **One-time and recurring payments.** A one-time payment is the default. Set `merchantInitiated` to show
  subscription terms; your server makes the later charges.
- **Tokenized in the sheet.** The shopper confirms a card, the SDK tokenizes it while Google's sheet is
  open, and the sheet closes on success. If tokenization fails, the sheet shows an error. After an attempt
  that reached Spreedly it says to close the window and start again, because the signed set is spent. The same text
  also shows when the checkout is gone before any request, so it does not prove by itself that the set is spent.
- **Google's own button.** The SDK renders Google's `PayButton` and shows it only when Google reports
  the shopper can pay. A tap can still fail, for example when `Spreedly.init` has not completed.

## Prerequisites

1. **Spreedly SDK initialized** with `sdk.init(options)` on a `Spreedly` instance before any checkout starts. See
   [Getting Started](getting-started.md#2-initialize-the-sdk). Authentication parameters come from
   `init` and are not renewed: initialize again before each checkout, either with `init` on the same
   `Spreedly` instance or on a fresh instance as the Getting Started guide advises. The module publishes
   its results to the `Spreedly` instance created last, so collect results from that one.
2. **A Spreedly environment** with a gateway that accepts Google Pay. See Spreedly's
   [Google Pay documentation](https://developer.spreedly.com/docs/google-pay) for supported gateways.
3. **Google Play services** with Google Pay on the device. Devices without them show no button.
4. **Android API 26 or higher**, the SDK's minimum (see the [Compatibility table](../../README.md#compatibility)).
5. **A device with a Google account** for Google's test card suite. Test on a physical device before you go live.
6. **Google Pay & Wallet Console approval** before you take live payments; see [Going live](#going-live).
7. **Physical goods and services only.** Google Pay must not be used for digital goods, features or
   subscriptions inside the app; those require Google Play Billing. This applies to recurring
   charges too.
8. **Google's terms accepted in the Console.** The merchant accepts the Google Pay API Terms of
   Service and Acceptable Use Policy; some business categories are prohibited there.
9. **Your own risk controls.** Apply the same fraud and risk controls you use for any card payment.
10. **An app published on Google Play** (any track), under a Google account with Console access, as Google's Console asks.
11. **Enhanced Security turned on** for the Spreedly environment, in TEST and in PRODUCTION. Until it is on,
    Spreedly does not check the nonce, timestamp, or signature, and a reused signed set is not refused.
    See [Tokenization](https://developer.spreedly.com/docs/tokenization).

## Installation

Add the Spreedly repository as described in [Getting Started](getting-started.md#1-install), then add the
module. It is not in a release yet: use the first release that lists `checkout-googlepay`, which comes after 1.5.0. If you use the Spreedly BOM, leave the version out.

```kotlin
dependencies {
    implementation("com.spreedly:checkout-googlepay:$spreedlyVersion")
}
```

The module brings `payments-core` and Google's Wallet library (`play-services-wallet` 20.0.0). Its
manifest declares what Google Pay needs, so you add nothing to yours: the `com.google.android.gms.wallet.api.enabled`
flag, the sheet Activity, and a Google-bound callback service that only Google may bind. Release builds
keep the service and the entry point through the module's consumer ProGuard rules.

Google's Wallet library 20.0.0 also brings its own dependencies (`play-services-maps` 18.0.2 and
`play-services-identity` 18.1.0, among others), and their manifests merge into your app: a `uses-feature` for OpenGL ES 2.0 that Google Play uses to
filter devices, the `ACCESS_NETWORK_STATE` permission, a `<queries>` entry for the Google Maps package and a
`uses-library` for `org.apache.http.legacy`. Check your merged manifest. If another library in your app uses an
older `play-services-wallet`, Gradle resolves to the highest version, so test both together.

## Quick start

Show Google's Pay button through `GooglePayWalletButton`, then collect the result. `LocalActivity` in the sample needs
`androidx.activity:activity-compose` 1.10 or later; with an older version, use your own way to get the Activity. The button
implements `SpreedlyWalletButton`: ask `isAvailable`, draw `Content` only when Google says the shopper
can pay, and call `onClick` when it is tapped. A shopper who cannot pay never sees a button.

```kotlin
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.spreedly.googlepay.GooglePayCheckoutConfig
import com.spreedly.googlepay.GooglePayTransactionInfo
import com.spreedly.googlepay.ui.GooglePayButtonStyle
import com.spreedly.googlepay.ui.GooglePayButtonType
import com.spreedly.googlepay.ui.GooglePayWalletButton
import com.spreedly.sdk.ui.wallet.SpreedlyWalletButton

@Composable
fun GooglePaySection(modifier: Modifier = Modifier) {
    val config = GooglePayCheckoutConfig(
        merchantName = "Your store",
        transaction = GooglePayTransactionInfo(
            totalPrice = "10.00",
            currencyCode = "USD",
            countryCode = "US",
        ),
    )
    val wallet: SpreedlyWalletButton = remember(config) {
        GooglePayWalletButton(config, GooglePayButtonStyle(type = GooglePayButtonType.PAY))
    }
    val activity = LocalActivity.current ?: return
    var available by remember(wallet) { mutableStateOf(false) }
    LaunchedEffect(wallet) { available = wallet.isAvailable(activity) }
    if (available) {
        wallet.Content(onClick = { wallet.onClick(activity) }, modifier = modifier)
    }
}
```

Collect the result from the same flow as every other payment method (samples in this guide are excerpts:
imports and helpers such as `sendToServer` and `showError` are yours):

```kotlin
import com.spreedly.googlepay.googlePayErrorCode
import com.spreedly.sdk.ui.PaymentResult

lifecycleScope.launch {
    sdk.paymentResultFlow.collect { result ->
        when (result) {
            is PaymentResult.Completed -> {
                if (result.paymentMethodType == "google_pay") {
                    sendToServer(result.token, result.googlePayType)
                }
            }
            is PaymentResult.Canceled -> {
                if (result.paymentMethodType == "google_pay") { /* the shopper closed the sheet; keep the button */ }
            }
            is PaymentResult.Failed -> {
                // Show your own text; the description is for your logs, not for the shopper.
                val code = result.googlePayErrorCode
                if (code != null) showError(code)
            }
            PaymentResult.Initial -> Unit
        }
    }
}
```

`paymentResultFlow` carries results from every payment method in the app. Filter Google Pay results
with `paymentMethodType == "google_pay"` on `Completed` and `Canceled`, and with
`googlePayErrorCode != null` on `Failed`. Start this collector when the activity is created and collect from an
app-scoped or ViewModel scope: the flow has no replay, so a result published while nothing is collecting, for example
while the collector is torn down during a rotation, is lost. If the process dies with the sheet open, the SDK
publishes no result: your UI was rebuilt and a result on this shared flow could reach another checkout's collector.
It records a `google_pay_checkout_canceled` event with `reason` `lost_session` instead, as the other payment modules
do. Keep any order state you need on your server, not in the screen that started the checkout.

### Inside the payment sheet

To offer Google Pay above the card form of `SpreedlyBottomSheet`, pass the same button to the sheet. The row
appears only when Google says the shopper can pay, and canceling Google Pay leaves the card form open. The sheet
disables the card form's pay button while a Google Pay checkout is live, and a checkout whose attempt was admitted to send its request
locks it until you initialize the SDK again, as described below. See
[Express Checkout](express-checkout.md#wallet-buttons-above-the-card-form).

```kotlin
val walletButtons = remember(config) { listOf(GooglePayWalletButton(config)) }
SpreedlyBottomSheet(sdk = sdk, walletButtons = walletButtons)
```

Against the **canonical** Spreedly-hosted sample backend only, retain ownership uses a per-install owner secret; tag
tokenization with `sample_app_owner` metadata and send the matching `owner_secret` on retain. Custom `demoBackendUrl`
values omit that metadata; see [Demo backend](testing-guide.md#demo-backend). **`SpreedlyBottomSheet` `tokenizationMetadata` applies to
the card form only** — put the owner hash on `GooglePayCheckoutConfig.metadata` for wallet buttons (the example app
merges it in `GooglePayForm.toConfig(...)`). See [Demo backend — retain](testing-guide.md#demo-backend).

Build the button inside `remember`, as above: a button created on every recomposition is a new object each time, so a
check keyed on it, such as the `LaunchedEffect(wallet)` in the first sample, asks Google again every time.

The card form and the Google Pay button in the sheet share one signed set, and with Enhanced Security on Spreedly
spends it with the first attempt that reaches it. After a Google Pay checkout whose attempt was admitted to send its
request, however it ends (a failure, a payment or a cancel), the sheet keeps the card pay button disabled, with a line asking the shopper to start
again, until you initialize the SDK again with a fresh set. Fetch that set as soon as an
attempt fails, from the listener, so the card form is not locked once Google's sheet closes:

```kotlin
val listener = object : GooglePayCheckoutListener() {
    override fun onAttemptFailed(failure: GooglePayAttemptFailure) {
        // The attempt is over and may have spent the shared signed set: fetch a fresh one now.
        viewModel.refreshAuth() // gets a set from your backend and calls Spreedly.init again
    }
}
val walletButtons = remember(config) { listOf(GooglePayWalletButton(config, checkoutListener = listener)) }
```

Do the same when a result arrives, and initialize before you open the sheet. The sample app's Google Pay screen and its
Express checkout screen both fetch a fresh set as soon as an attempt fails. The Google Pay screen also fetches one after
a result, and the Express checkout screen marks the set used after a result and initializes again before it opens the
sheet next. If either screen cannot fetch the new set, it closes the payment sheet if it is open, so its wallet row
cannot offer Google Pay with a spent set. The Google Pay screen also turns its Google Pay button off and shows Retry
until the SDK is initialized again. Refresh only after the attempt has ended: `Spreedly.init` closes the HTTP client of the
previous initialization, so a refresh during a request can cancel it.

### Product page or cart

Place the button next to the total, as the first way to pay. Build the config from the cart so the
amount in Google's sheet is the amount your server charges; Google asks that `totalPrice` and
`currencyCode` match the transaction you create afterwards.

```kotlin
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import java.util.Locale

@Composable
fun CartGooglePay(cart: Cart, modifier: Modifier = Modifier) {
    val config = remember(cart.totalInCents, cart.currencyCode) {
        GooglePayCheckoutConfig(
            merchantName = "Your store",
            transaction = GooglePayTransactionInfo(
                totalPrice = String.format(Locale.US, "%d.%02d", cart.totalInCents / 100, cart.totalInCents % 100),
                currencyCode = cart.currencyCode,
                countryCode = "US",
            ),
        )
    }
    Column(modifier = modifier) {
        Text("Total: ${cart.formattedTotal}")
        GooglePaySection(config, modifier = Modifier.fillMaxWidth())
    }
}
```

`GooglePaySection` here is the first sample with the config moved out into its first parameter:
`fun GooglePaySection(config: GooglePayCheckoutConfig, modifier: Modifier = Modifier)`. In that sample the check is keyed
on the button, so a changed cart builds a new button and Google is asked again whether the shopper can pay. The SDK's own
`WalletButtonHost` in the sample app and the payment sheet row ask again only when the request Google answers changes
(the environment, the allowed payment methods or whether the config is valid), so a price-only change keeps the
current answer.
Keep a card form below the button for shoppers who cannot use Google Pay, and put the button first, as
Google's guidelines ask. `Cart` and its fields are yours.

## Java

The config classes have constructors that take only the required arguments:

```java
GooglePayTransactionInfo transaction = new GooglePayTransactionInfo("10.00", "USD");
GooglePayCheckoutConfig config = new GooglePayCheckoutConfig("Your store", transaction);
SpreedlyWalletButton wallet = new GooglePayWalletButton(config);
```

To set optional fields from Java without passing every earlier argument, use the builder:

```java
GooglePayCheckoutConfig config = new GooglePayCheckoutConfig.Builder("Your store", transaction)
    .emailRequired(true)
    .shippingAddress(new GooglePayShippingAddressOptions())
    .build();
```

A button listener goes on the full constructor: `new GooglePayWalletButton(config, style, "google_pay", listener, checkoutListener)`; pass `null` for a listener you do not need.

Collect results with `PaymentSheetJavaHelper.observePaymentResults(sdk, lifecycleOwner, result -> { ... })` and read
a failure's code with `GooglePayFailures.getGooglePayErrorCode(result)`:

```java
PaymentSheetJavaHelper.observePaymentResults(sdk, this, result -> {
    if (result instanceof PaymentResult.Completed) {
        String token = ((PaymentResult.Completed) result).getToken();
    } else if (result instanceof PaymentResult.Failed) {
        GooglePayErrorCode code = GooglePayFailures.getGooglePayErrorCode((PaymentResult.Failed) result);
    }
});
```

`isAvailable` is `false` for an invalid config, a failed Google query, a query that takes longer than 10 seconds or
when the shopper cannot pay, so the button is not drawn. This holds for Kotlin callers too. To offer Google Pay in the
payment sheet from Java, see `PaymentSheetJavaHelper.setupContentWithWalletButtons` in
[Express Checkout](express-checkout.md#wallet-buttons-above-the-card-form). The sample app hosts the button through a shared `WalletButtonHost` in `app/src/main/java/com/spreedly/example/screens/common/WalletButtonHost.kt`.

## Configuration

`GooglePayCheckoutConfig` holds everything you supply. Required fields have no default; everything else
has a documented default; optional features, such as the billing address, are requested only when you set them.
The config classes have no `copy`: build a new one with its constructor when a value changes. They copy the
lists and maps you pass in, so changing the original afterwards has no effect on a config you already built.

| Field | Default | Notes |
|---|---|---|
| `merchantName` | required | Shown in the Google Pay sheet and required for SCA; must not be blank. |
| `transaction` | required | See below. |
| `environment` | `TEST` | `TEST` returns non-chargeable tokens. Use `PRODUCTION` only after Google approves your app. |
| `card` | see below | Accepted networks, authentication methods and restrictions. |
| `metadata` | empty | Key/value pairs sent to Spreedly with the payment method, at most 25, keys up to 50 and values up to 500 characters (Spreedly's limits). Never logged. It is stored with the payment method, so never put a card number, CVV, token, password or other secret in it. |
| `testCardNumber` | none | Only for `PRODUCTION`, 12 to 19 digits (spaces allowed). Not needed with `TEST`: use Google's test card suite there, and setting it with `TEST` is an `INVALID_CONFIG`. See [Testing](#testing). It replaces the shopper's real card, so the SDK refuses a checkout that sets it when the app is not debuggable (an `INVALID_CONFIG` failure, and `startCheckout` returns `false`). |
| `merchantInitiated` | none | Set for a subscription. See [Subscriptions](#subscriptions). |
| `billingAddress` | none | `GooglePayBillingOptions(format)` with `MIN` (the default), `FULL` or `FULL_ISO3166` (the ISO 3166-2 region code comes back as `iso3166AdministrativeArea`; Spreedly still gets the plain region). Asks Google for the billing address and sends it to Spreedly with the payment method, for gateways that check the address. Returned on `result.googlePayBillingAddress` (a `GooglePayAddress`: `name`, `address1` to `address3`, `locality`, `administrativeArea`, `postalCode`, `countryCode`, `sortingCode`, `iso3166AdministrativeArea`), trimmed, with blank values as `null`. Not logged. |
| `emailRequired` | `false` | Asks Google for the shopper's email and sends it to Spreedly on the payment method; returned on `result.googlePayEmail`. Not logged and not part of the config's text. |
| `shippingAddress` | none | `GooglePayShippingAddressOptions(allowedCountryCodes, format)`; `allowedCountryCodes` are upper-case ISO 3166-1 codes without duplicates, and an empty list allows every country. `format` is `FULL` (default) or `FULL_ISO3166` (the ISO 3166-2 region code comes back as `iso3166AdministrativeArea`; Spreedly still gets the plain region). Asks Google for the delivery address (`shippingAddress` is Google's name for it) and returns it on `result.googlePayShippingAddress`, trimmed, with blank values as `null`. It is also sent to Spreedly and stored on the payment method as the `shipping_*` fields: address lines, city, region, postal code and country. The recipient name and the sorting code come back to your app only and are not sent to Spreedly. Not logged. |
| `assuranceDetailsRequired` | `false` | Asks Google how it verified the card; read the answer from `result.googlePayAssuranceDetails`. |

`GooglePayTransactionInfo`:

| Field | Default | Notes |
|---|---|---|
| `totalPrice` | required | Digits with no decimals or exactly two, for example `10` or `10.00`. A one-time total must be above zero; `0.00` is accepted only together with `merchantInitiated`, for a free first period. Google's format cannot express currencies with three decimals. |
| `currencyCode` | required | ISO 4217, upper case. |
| `countryCode` | unset | ISO 3166-1 alpha-2 country of your **acquirer**, not the shopper. Required by Google for EEA merchants (SCA), and always required with `merchantInitiated`. |
| `totalPriceStatus` | `FINAL` | `FINAL` or `ESTIMATED`. Google requires a final price to be shown before the transaction is processed. |
| `checkoutOption` | unset | `DEFAULT`, `CONTINUE_TO_REVIEW` or `COMPLETE_IMMEDIATE_PURCHASE`; the last is allowed only with a `FINAL` price. |
| `transactionId` | unset | Your reference; must not be blank when set. |

`GooglePayCardOptions`: `allowedAuthMethods` (`PAN_ONLY`, `CRYPTOGRAM_3DS`; default both),
`allowedCardNetworks` (`AMEX`, `DISCOVER`, `JCB`, `MASTERCARD`, `VISA`; default all five; also `INTERAC`; `ELECTRON`, `MAESTRO`, `ELO` and `ELO_DEBIT` are for Brazilian debit and credit combination cards only, so `countryCode` must be `BR` and list both networks of a pair, otherwise the checkout fails with `INVALID_CONFIG`: `VISA` with `ELECTRON`, `MASTERCARD` with `MAESTRO`, `ELO` with `ELO_DEBIT`. A card is vaulted only if its BIN matches a brand on Spreedly's supported cards page, and your gateway or acquirer must take the brand too), `allowPrepaidCards`,
`allowCreditCards` (unset leaves Google's default; `false` refuses that card kind: `allowPrepaidCards = false` hides prepaid cards only and leaves debit and credit, and `allowCreditCards = false` hides credit cards and leaves debit; Google's TEST card list has no prepaid card, so `allowPrepaidCards` shows no difference there), and the mutually exclusive
`allowedIssuerCountryCodes` / `blockedIssuerCountryCodes` (upper-case ISO 3166-1 codes, not empty when set).
`allowedAuthMethods` and `allowedCardNetworks` must not be empty. `INTERAC` is for Canada. Offer only the networks and
methods your gateway and acquirer accept.

Check a config before you use it:

```kotlin
val issues = config.validate()   // List<GooglePayConfigIssue(field, message)>
```

A checkout started with an invalid config is refused with `GooglePayErrorCode.INVALID_CONFIG`; the
button stays hidden for an invalid config.

`GooglePayButtonStyle` sets `theme` (`DARK` by default, for light backgrounds; `LIGHT` for dark ones), `type` (`BUY` by
default) and `cornerRadiusDp` (unset keeps Google's default; it must be 0 or more, and a negative value throws an
`IllegalArgumentException` when the style is built). Google's brand rules also ask that the button is not altered,
so confirm a custom radius in your Console review. Font, color and padding inside the button cannot be changed.

## Subscriptions

Set `merchantInitiated` to show the terms of a charge you will make later, without the shopper present.
The Google Pay sheet then shows the billing terms, and the request carries exactly one matching Google
transaction object instead of a one-time `transactionInfo`.

```kotlin
val config = GooglePayCheckoutConfig(
    merchantName = "Your store",
    transaction = GooglePayTransactionInfo(
        totalPrice = "0.00", // amount due now; 0.00 is fine for a free first period
        currencyCode = "USD",
        countryCode = "US",
    ),
    merchantInitiated = GooglePayMerchantInitiated.Recurring(
        recurrenceItems = listOf(
            GooglePayRecurrenceItem(
                label = "Premium plan, monthly",
                price = "25.00",
                recurrencePeriod = GooglePayRecurrencePeriod.MONTH,
                billingInitialDateTime = "2030-02-01T00:00:00Z", // first billing after a free period
            ),
        ),
        billingAgreement = "Billed monthly until canceled.",
        managementUrl = "https://example.com/account/subscriptions",
    ),
)
```

`transaction` still supplies the currency, the acquirer country, the transaction id and the amount due now.
Use `GooglePayButtonType.SUBSCRIBE` for the button text of a subscription.

| Type | Use | Terms |
|---|---|---|
| `Recurring` | Charges at a fixed interval, with or without a free or discounted first period | `recurrenceItems` (label, price, `recurrencePeriod` `DAY`/`WEEK`/`MONTH`/`YEAR`, `recurrencePeriodCount`, optional first and last billing date), optional `introductoryPeriod` |

`Recurring` accepts `billingAgreement` and `managementUrl`. A recurrence item defaults to `FINAL`.
`FINAL` and `ESTIMATED` need a `price` above zero; use `NOT_CURRENTLY_KNOWN` with no price when the amount is not known yet. A free
first period is the config's `0.00` immediate total with a later `billingInitialDateTime`, not a `0.00` item price.

To show a first period with its own price, set `introductoryPeriod = GooglePayIntroductoryPeriod(label, totalPrice, endDateTime)`
(optional `startDateTime`). Its `totalPrice` is for the whole period and may be `0.00`. Every recurrence item
then needs a `billingInitialDateTime` at or after the period's end.

`validate()` checks these rules and reports every problem:

- A recurring plan has at least one recurrence item, and `recurrencePeriodCount` is at least 1.
- `transaction.countryCode` is set: Google requires the acquirer's country on the recurring object.
- Recurrence item labels are not blank and at most 100 characters; `billingAgreement` is at most 300 characters.
- A price is present exactly when its status is not `NOT_CURRENTLY_KNOWN`, with no decimals or exactly two, and above zero.
- Dates are RFC 3339 date-times; Google checks that they are in the future, because a wrong device clock must not
  refuse a valid subscription. A last billing date is not before the first. Only one recurrence item may omit
  `billingInitialDateTime`, and it must be the item that ends first; only one may omit `billingFinalDateTime`, and it
  must be the item that starts last. The list order does not matter. A date needs its seconds, for example `2099-02-01T00:00:00Z`.
- `managementUrl` is `https` with no trailing slash, query or fragment. Google also requires its domain to have a
  public suffix, so a reserved name such as `.example` or `localhost` is rejected by Google, in our device checks with a
  generic `OR_BIBED_06` "merchant is having trouble accepting your payment" error; the device log line
  `WalletMerchantError` names the field.
- `managementUrl` may not contain a user name or password.
- An introductory period has a non-blank label of at most 100 characters, a price with no decimals or exactly two, and an end
  date, with its start before the end when set.
- `checkoutOption` and a `totalPriceStatus` other than `FINAL` are not allowed together with `merchantInitiated`.

Telemetry reports `recurring` as `total_price_status`.

Google Pay is for physical goods and services. A subscription to digital content or features inside your
Android app must use Google Play Billing, not Google Pay.

## Charging later: stored credentials

The SDK tokenizes the card and stops. The later charges are made by **your server** with Spreedly's
[stored credential](https://developer.spreedly.com/docs/stored-credentials) fields; nothing about them
changes in the SDK.

1. **First charge, shopper present.** Purchase or authorize with the payment method token,
   `stored_credential_initiator: "cardholder"` and a `stored_credential_reason_type` (`recurring`,
   `installment` or `unscheduled`). Retain the payment method, with `retain_on_success: true` or
   `PUT /v1/payment_methods/<token>/retain` from your server. Without a retained token there is nothing to
   charge later. A `0.00` first charge is a verification only where the gateway supports it; check with
   your gateway before relying on it.
2. **Later charges, shopper absent.** Same token with `stored_credential_initiator: "merchant"` and the
   same reason type.
3. Send both fields on every transaction. To move to another gateway, set `stored_credential_alternate_gateway`.

Spreedly supports recurring Google Pay transactions on Adyen, Checkout.com, CyberSource,
CyberSource REST, NMI, Stripe Payment Intents and WorldPay. On other gateways Spreedly ignores the
stored-credential fields and the charge runs without recurring treatment. If you route or fail over between gateways, every
target must support Google Pay and, for recurring, Google Pay stored credentials.

3DS on the first charge follows `googlePayType`: a `TOKENIZED_CARD` already carries authentication, while a
`NON_TOKENIZED_CARD` subscription in the EEA usually needs 3DS on the cardholder-initiated first charge so
later merchant-initiated charges are exempt. Use [Global 3DS](3ds-global.md); the sample app's Google Pay
screen runs that challenge for a pending purchase and retains the payment method when its Retain switch is on. The sample reads the switch when the result arrives, so a
later change to it does not affect a purchase that is still running. The switch is
off for a one-time payment, because Google Pay data is for the current transaction unless the shopper agrees, and starts on for
the merchant-initiated types, whose later charges need the retained payment method.

## Handling results

Results arrive on `paymentResultFlow` of the `Spreedly` instance created last (`Spreedly.getInstance()`). If your app
creates more than one `Spreedly` instance, collect from that one, and start collecting before the checkout starts.

| Result | When | What to do |
|---|---|---|
| `PaymentResult.Completed` | A card was tokenized | Send `token` and `googlePayType` to your server. |
| `PaymentResult.Canceled` | The shopper closed the sheet | Keep the button; nothing else. |
| `PaymentResult.Failed` | See [Error codes](#error-codes) | Read `googlePayErrorCode`; show your own message. `errorType` is always `UNKNOWN_ERROR`, and for a config the SDK refused the description lists the broken rules (not for Google's status 10), so log it and do not show it to shoppers. `originalError` is a `GooglePayCheckoutException` with `httpStatus` and `statusCode` (see [Checkout notifications](#checkout-notifications)). |

At most one result is published per checkout, and none after `SpreedlyGooglePayCheckout.cancel()`, which also stops a
request to Spreedly that is still running for that checkout. A late answer from Spreedly after a cancel, a
timed-out attempt or a closed sheet is dropped.

If you set `assuranceDetailsRequired`, `result.googlePayAssuranceDetails` holds `accountVerified` and
`cardHolderAuthenticated`. It is `null` unless Google sent both answers. Google describes both being true as the card
verified and the shopper authenticated; decide with your own risk checks whether to step up, and follow Google's guidance
for your region.

What Spreedly stores on the payment method follows what you asked for: the billing address in its address fields,
the delivery address in its `shipping_*` fields and the email in `email`. The `googlePayBillingAddress`,
`googlePayShippingAddress` and `googlePayEmail` getters on the result come from Google's answer, not from Spreedly's.

`result.googlePayCardFundingSource` is Google's `paymentMethodData.info.cardFundingSource` text, or `null`
when Google omits it. It is read on every checkout, whatever you ask for. Treat a missing or unrecognized value as unknown.

`result.googlePayCardNetwork` and `result.googlePayLastFour` are the card network name and the last digits of the card
as Google reports them (`paymentMethodData.info.cardNetwork` and `cardDetails`), trimmed, or `null` when Google omits
them or sends an unusable value. They are the same values `GooglePayCheckoutListener.onPaymentAuthorized` receives, read
on every checkout, whatever you ask for. Google asks that you do not show the network name to the shopper as it is;
see Branding and accessibility.

`result.googlePayType` is a nullable text value from Spreedly, not an enum; Core can omit it or send a value this guide
does not list. It tells you how Spreedly saw the card. `googlePayType` and the other Google Pay members of the
payment method (`googlePayExtras`) live in the body of the response class, not its constructor, so `copy()` on the
response does not carry them: read them from the result you received.

- `TOKENIZED_CARD`: a device token with a cryptogram. It is already authenticated; do not request 3DS.
- `NON_TOKENIZED_CARD`: a card on file with Google and no cryptogram. It may need 3DS step-up depending
  on region and gateway.

To avoid 3DS entirely, set `allowedAuthMethods = listOf(GooglePayAuthMethod.CRYPTOGRAM_3DS)` in `GooglePayCardOptions`;
shoppers whose card is not on their device then cannot pay with Google Pay. Google does not offer `CRYPTOGRAM_3DS` for every
network; check Google's documentation for the networks you accept.

Spreedly describes three ways to handle this branch in its [Google Pay documentation](https://developer.spreedly.com/docs/google-pay).
Reading `googlePayType` after tokenizing and then choosing is the natural one with this SDK. Use
[Global 3DS](3ds-global.md) when a step-up is required: send `sca_provider_key` with the purchase. The sample uses
Global 3DS. Gateway-specific 3DS (`attempt_3dsecure: true`) is a separate path: Spreedly's Google Pay documentation
says how a `NON_TOKENIZED_CARD` transaction run with 3DS is routed, so confirm that for your gateway before you rely
on it. If you send `sca_provider_key` for a `TOKENIZED_CARD`, Spreedly skips 3DS and adds a warning to the transaction.

### Button notifications

`GooglePayWalletButton` takes an optional `GooglePayButtonListener` for merchant UI. `onReady()` runs when Google
says the shopper can pay and the button is shown, `onUnavailable(reason)` when it is not (`INVALID_CONFIG`,
`NOT_READY`, `PLAY_ERROR` or `TIMEOUT` when Google took longer than 10 seconds; the shopper sees no error) and
`onTapped()` when the shopper taps the button, before the checkout starts. `onTapped()` also runs when the start is
refused and the sheet does not open. `onCheckoutNotStarted()` runs after it when the tap did not open the sheet: a
checkout is already running (this includes the time after `cancel()` until the shopper closes the canceled sheet), the SDK is not
initialized, the config was refused, or the sheet host could not open; use it to tell the shopper to try again.
`onReady` and `onUnavailable` run in the coroutine context that called `isAvailable`, and `onTapped` and
`onCheckoutNotStarted` on the thread that called `onClick`, normally the main thread. They do nothing by default,
and an exception or `Error` thrown from one is logged and ignored. Payment results still arrive on the payment result flow.

```kotlin
GooglePayWalletButton(
    config,
    listener = object : GooglePayButtonListener() {
        override fun onUnavailable(reason: GooglePayUnavailableReason) = showCardFormOnly()
    },
)
```

### Checkout notifications

Pass a `GooglePayCheckoutListener` to react while the sheet is still open, for example to show "Visa 1234 with Google
Pay" as soon as the shopper approves a card, or to tell them why an attempt failed. Give it to `GooglePayWalletButton`
as `checkoutListener`, or to `SpreedlyGooglePayCheckout.startCheckout(config, activity, listener)`.

```kotlin
val listener = object : GooglePayCheckoutListener() {
    override fun onPaymentAuthorized(summary: GooglePayPaymentSummary) {
        showNote("Approved: card ending ${summary.last4 ?: "unknown"}")
    }

    override fun onAttemptFailed(failure: GooglePayAttemptFailure) {
        // The sheet itself tells the shopper whether another card can work. Keep the numbers and the key for support.
        showNote("Payment failed (${failure.code}).")
        supportLog("status=${failure.httpStatus} key=${failure.spreedlyErrorKey}")
    }
}
val wallet = GooglePayWalletButton(config, checkoutListener = listener)
```

- `onPaymentAuthorized` runs once per attempt: after the shopper approves, the SDK posts it to the main thread and then
  calls Spreedly. It can therefore run after Spreedly has already answered. It does not run for a payload the SDK refuses, an attempt that is no longer current or a
  changed environment key. The summary
  holds Google's `cardNetwork` and the last digits (`last4`); either is `null` when Google sent no usable value. It
  never holds the token. Google asks that the network name is not shown to the shopper as it is, so write your own
  receipt text.
- `onAttemptFailed` runs once for each attempt that failed while the sheet is open: `code` is `TOKENIZE_TIMEOUT` for an
  attempt that ran out of time and `TOKENIZE_FAILED` for any other failure, `httpStatus` is the HTTP status of the
  Spreedly call when it answered with one, and `spreedlyErrorKey` is the key of Spreedly's error when it gave a plain
  one. No new call is queued once the checkout was canceled or the sheet ended; a call
  that was queued earlier can still run.
- Calls are posted to the main thread, so a slow method cannot hold up the answer to Google's sheet. An exception or
  `Error` thrown from a method is logged by class name and ignored, except an out-of-memory or stack overflow error,
  which is not hidden. The SDK keeps the listener only while the
  checkout runs, but a call that is already queued when the checkout ends is still delivered. Both methods are for
  display only: ignore a call when your screen has moved on, and take the outcome from the payment result. Scope the
  listener to a ViewModel or another short-lived object and do not let it hold an Activity. In Java,
  extend `GooglePayCheckoutListener` and pass it as the third argument of `startCheckout` or the fifth of the
  `GooglePayWalletButton` constructor.
- These are for display only. The final result still arrives on the payment result flow, and a failure that ends the
  checkout is still a `PaymentResult.Failed` when the sheet closes.

A final failure also carries two numbers and a key on its `originalError`, a `GooglePayCheckoutException`: `httpStatus`
is the HTTP status of the Spreedly call when the last attempt failed with an HTTP error, and `statusCode` is Google's
numeric status when Google ended the sheet with an error. `spreedlyErrorKey` is the key of Spreedly's error for that
call, for example the one that says a signed set was already used, so you can tell a used set from bad credentials
when both answer HTTP 401. It is an identifier only: the SDK drops any key that is not a plain lowercase identifier,
and never passes on Spreedly's message or the rest of its response. All three are `null` when there is nothing to
report, and none carries request data or the token. Use them in your logs and support tools; branch on
`googlePayErrorCode`.

## After the token: your server

Create the transaction on your server with the token. Use the `totalPrice` and `currencyCode` from your own order,
not values sent by the app; Google requires them to match what you authorize. Retain the payment method
from your server if you want to reuse it, as for any other payment method. Data returned by Google Pay
may be used only for the current transaction unless the shopper gives separate consent.

## Starting the checkout yourself

`SpreedlyGooglePayCheckout.startCheckout(config, activity)` opens the sheet without the SDK's button. It
returns `true` when the sheet is opening and `false` when a checkout is already running (or a canceled one has
not finished closing yet), the config was refused, the SDK is not initialized, or the sheet host could not be opened
(that case also publishes a `SHEET_ERROR` failure). Once the SDK is
initialized, a refused config publishes a failed result (`INVALID_CONFIG`). Before `Spreedly.init` has completed
nothing can be published: you get `false`, a log line and a `google_pay_checkout_failed` event, and
`SDK_NOT_INITIALIZED` never reaches your result flow. Check the return value, and initialize first.

```kotlin
// Call this from Google's own Pay button, never from a custom button.
val started = SpreedlyGooglePayCheckout.startCheckout(config, activity)
```

`startCheckout` does not draw a button. Google's brand guidelines and Console review require its own button
wherever Google Pay is offered, so show Google's `PayButton` or the SDK's `GooglePayWalletButton`, which renders it,
and call `startCheckout` only from a tap on that button. Never trigger it from a custom button, a menu item or
another control that stands in for Google Pay. `SpreedlyGooglePayCheckout.cancel()` releases
a running checkout without publishing a result. It cannot close a sheet Google has already opened, so once that sheet
is up the SDK keeps its transparent host open until the shopper closes the sheet; that result is how the SDK knows
the sheet is gone. `startCheckout` returns `false` until then (the button's `onCheckoutNotStarted()` runs), and a
shopper who confirms the old sheet in the meantime gets an error in the sheet and is not tokenized. If the sheet never
reports a result, the SDK gives up after about ten minutes. A host that had not shown a sheet yet, including one still
waiting for Google to finish loading it, is closed at once, and Google's sheet is not opened for it afterwards. The next
checkout can start after about ten seconds if the host never came, and after about 30 seconds if it had started. If the
system itself destroys the host,
there is no result to wait for, so the next checkout is refused for about 30 seconds (Google's callback deadline).
A card the shopper already confirmed is not returned. See [Limitations](#limitations) for the case this does not
cover.

What happens to the next checkout and to a card confirmed in the old sheet depends on how the old checkout ended:

| How the old checkout ended | Sheet host | `startCheckout` for a new checkout | A card confirmed in Google's old sheet |
|---|---|---|---|
| `cancel()` before Google's sheet is up | Closed at once | Refused for about 10 seconds when the host never starts, and for up to about 30 seconds when it starts and is destroyed | There is no sheet to confirm in |
| `cancel()` with Google's sheet up | Kept open until the shopper closes the sheet | Refused until the shopper closes the sheet; the SDK gives up waiting after about 10 minutes | The sheet shows the "start again" text; nothing is tokenized and Spreedly is not called |
| The system destroys the host with the sheet up | Gone | Refused for about 30 seconds (Google's callback deadline) | Refused inside those 30 seconds; after them it is tokenized with the newer checkout's config (see [Limitations](#limitations)) |
| The shopper closes the sheet, or it ends with a result | Closed | Allowed | There is no old sheet left |

If you know the web SDK: `cancel()` plays the part of `destroy()`, together with leaving the composition that
draws the button. There is no button instance to remove or terminal state to reach, and the checkout can start
again once the canceled sheet has closed.

## Testing

1. Join Google's [test card suite](https://developers.google.com/pay/api/android/guides/resources/test-card-suite)
   group with your test Google account, so stub cards appear in the sheet.
2. Keep `environment = TEST`. Test tokens are not chargeable.
3. Test both `PAN_ONLY` and `CRYPTOGRAM_3DS` cards and read `googlePayType` for each.
4. To check a real card in `PRODUCTION` against a Spreedly sandbox, set `testCardNumber` to a test card
   number Spreedly recognizes. Spreedly Core uses it in place of the decrypted card, so no real card data reaches a
   sandbox gateway; the encrypted payload itself still goes to Spreedly. Do not use it with the test card suite. It works only in a debuggable build (an internal or debug variant): a release build refuses it, so a left-over value cannot replace a shopper's card.
5. Cancel the sheet by every gesture, rotate the device with the sheet open, background the app, and
   test on a device with no Google Pay: the button must be absent and nothing must crash.

The sample app's **Google Pay** screen is a config playground: most controls map to one config field (the rest set
the purchase and retain steps of the sample), and each flow above can be reproduced by changing a control. The merchant name is not a control: the sample app is
the merchant, so it sends a fixed name (`Spreedly Demo`), as the web sample app does. Each switch has a short
description under it, the Test card number field appears only when `PRODUCTION` is selected (the SDK allows
`testCardNumber` only there, and only in a debuggable build) and is required there in a debug build of the sample, so a
real card does not reach its sandbox gateway. A release build of the sample refuses `PRODUCTION` outright, because it
cannot send a test card, and the Test card number field is hidden there. The payment type chips wrap onto a second line on narrow screens. Groups of
controls with required fields (payment type and transaction) stay open; the optional groups start folded and open
when their header is tapped, and a group with a validation error stays open. The date fields of the
recurring mode have a **Pick** button: choose a day and a time in your own time zone and the field fills in the
UTC RFC 3339 text Google expects (for example `2026-11-13T15:30:00Z`), with the local time shown under it. Typing
the text still works.
Under the Google Pay button, an **Express checkout (bottom sheet)** button opens the payment sheet with the same Google
Pay button, config and style in its wallet row, so you can see the row the way a merchant's sheet would show it. The
sheet's own "save payment information" checkbox is hidden there: the **Retain the payment method** switch is the one
retention decision for both the card form and Google Pay. The controls behind the sheet cannot be edited while it is
open. The checkout uses the form captured when the sheet opened.

## Going live

Google approves each merchant Android app, not the SDK. The SDK builds its requests and renders
Google's `PayButton` to follow Google's guidelines; you submit your app.

1. Test against `TEST` until the checks above pass, then run Google's
   [integration checklist](https://developers.google.com/pay/api/android/guides/test-and-deploy/integration-checklist).
2. In the [Google Pay & Wallet Console](https://pay.google.com/business/console), select **Merchant**, complete the
   Business Profile, open the Google Pay API section, choose **Get Started** and accept the Terms of Service and
   Acceptable Use Policy. Optional regional features, such as fraud liability protection, are set up here.
3. Select **Manage** for your app under *Integrate with your Android app*. The app must be published on Google Play
   under an account with access to the Console; if it is missing, invite the Play Console account owner as a Console
   user. Choose the **Gateway** integration type.
4. Upload screenshots of every surface where the Google Pay button or mark appears, through the sheet
   and the confirmation screen, and submit. The status becomes **Active** when approved or **Needs More Info** with
   the fixes Google asks for.
5. When the status is **Active**, switch the config to `PRODUCTION`, use your Spreedly **production**
   environment key, and sign the build with the release key registered on Google Play.
6. Run a real card for a small amount against your production gateway, then void or refund it.
7. Add the module to your Play Data safety disclosure. What leaves the device: Google's encrypted payment payload,
   and the email, billing address, delivery address and metadata you asked for, go to Spreedly over TLS; the request
   to Google Pay, through Google Play services, carries your merchant name, the price, currency and country, any
   transaction id, price label and recurring details you set, your Spreedly environment key as the gateway merchant
   id, and which cards and details to collect; SDK telemetry goes to Datadog, a third-party processor, only when you
   pass a `context` in `SpreedlySDKInitOptions`. The `google_pay_*` events carry error codes, durations and the
   attributes listed in the [privacy policy](privacy-policy.md#telemetry-data) (platform, OS version, region, carrier,
   SDK version, a session id and your environment key), and no payment data or shopper details. Datadog's own SDK
   may add its standard log fields and may record the IP address of the upload.

Then publish the build on Google Play. Google's [Publish your integration](https://developers.google.com/pay/api/android/guides/test-and-deploy/publish-your-integration)
page describes the same steps. Any new screen that shows the Google Pay button or mark needs Console approval before
release.

Production checklist:

- [ ] `environment = PRODUCTION` and the production environment key in release builds
- [ ] No `testCardNumber` in your code for release builds (the SDK refuses it there, but remove it anyway)
- [ ] Google Pay is offered only through Google's `PayButton` or `GooglePayWalletButton`, never a custom button
- [ ] `countryCode` set to your acquirer's country if you serve the EEA, and always with `merchantInitiated`
- [ ] Only the networks and authentication methods your gateway accepts
- [ ] Google's `PayButton` is the only way to start a checkout
- [ ] Your server works out `totalPrice` and `currencyCode` from its own order, not from values sent by the app
- [ ] Tested on a physical device with TalkBack
- [ ] Subscriptions: the first charge uses the `cardholder` initiator and retains the payment method, later
  charges use `merchant`, and your gateway is on the recurring list
- [ ] No Google Pay for digital goods or subscriptions inside the app
- [ ] Enhanced Security is on for the Spreedly environment in TEST and in PRODUCTION. Without it, Spreedly does
  not check the nonce, timestamp, or signature, and a reused signed set is not rejected.

## Branding and accessibility

- Use only the SDK's button (Google's `PayButton`); custom-drawn buttons are not allowed.
- Choose the theme by background: dark on light backgrounds, light on dark or colorful ones. Do not
  change it mid-checkout.
- Keep at least 8dp of clear space on all sides. Google's brand guidelines give a minimum width of 90dp, and 152dp for the
  "Buy with" variant.
- The button must be at least as prominent as your other payment buttons. Put Google Pay above manual
  card entry where you can.
- Write "Google Pay" with an upper-case G and P, never abbreviated or translated; follow Google's
  brand guidelines for the trademark symbol. The button label follows the device language; do not override it.
- Do not show the card network name from Google's response to the shopper. The result does not carry Google's
  descriptive text, so show your own receipt line, for example "Paid with Google Pay", plus the last four digits
  when your server returns them.
- Give the button a slot at least 48dp tall so it is an easy touch target. The wallet row in the payment
  sheet does this and sets the button's width; the button's height and content are Google's and are never changed. Do not set your own content
  description on it: Google supplies the label and the device language.
- If you show a note when Google Pay is unavailable, or a status line while it loads, mark it as a polite live
  region so TalkBack announces it:

  ```kotlin
  Text(text = note, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
  ```

- Test with TalkBack on a device before you submit: the button, the wallet row, an error shown in the sheet and
  the result you show afterwards must all be reachable and read out.

## Security

### Screen capture

The SDK's sheet Activity sets `FLAG_SECURE`; the Activity is transparent, so the protection that matters is Google's
own sheet, which is a Google window that Google controls. If you build custom UI that
shows a result with a token or card details, call `SecureScreen()` or `Modifier.secureScreen()` (see
[Security](security.md)).

### Logging and personal data

The SDK never logs the payment payload, token, test card number or metadata, never puts them in
telemetry, and never keeps them on disk. Do not log `PaymentResult` values yourself.

`googlePayEmail`, `googlePayBillingAddress`, `googlePayShippingAddress`, `googlePayCardNetwork` and `googlePayLastFour` on
the result are personal data. Show them where the shopper needs them and do not log or store them without a reason.

### Sensitive data

- **Sent to Spreedly** over TLS: Google's encrypted payment payload, your signed authentication parameters and
  environment key, the `metadata` you set, `testCardNumber` when set, and the billing address, delivery address and
  email only when you asked Google for them.
- **Never seen by the SDK**: the shopper's card number, expiry and CVV. The payload is encrypted for Spreedly and the
  SDK passes it on without decrypting it. `testCardNumber` above is a debug-only test input you set yourself.
- **Never logged, sent in telemetry, or kept on disk**: the payload, the Google Pay token, the test card
  number, the metadata and the billing address, delivery address and email. The SDK's own `toString` for the
  config and checkout types does not print those. `PaymentResult.Completed` is a data class, so its `toString`
  includes the payment method `token`. Do not log a `PaymentResult`. Log lines carry class names and status
  numbers, and telemetry carries event types, durations, error codes and HTTP or Google status numbers.
- **Keep out of `metadata`**: card numbers, CVV, tokens, passwords and other secrets. The SDK limits only the number
  and length of entries (25 entries, keys up to 50 and values up to 500 characters), not what they hold, and Spreedly
  stores them with the payment method.
- **Returned to your app**: the Spreedly payment method `token`, `googlePayType`, the funding source, and the address,
  email and assurance values you asked for. The optional `GooglePayCheckoutListener` also gets the card network and
  last four digits while the sheet is open. Keep these out of your own logs and crash reports.
- Merchants confirm their own scope with their QSA or acquirer; this list says what the SDK does with the data, not
  what your integration is scoped to.

## Error codes

Read the code from a failed result; do not parse the message.

```kotlin
val code: GooglePayErrorCode? = (result as PaymentResult.Failed).googlePayErrorCode  // Java: GooglePayFailures.getGooglePayErrorCode(result)
```

| Code | Meaning | Suggested handling |
|---|---|---|
| `INVALID_CONFIG` | The config failed validation and nothing was shown, or Google returned status 10 (`DEVELOPER_ERROR`) after the sheet opened (Console, package name, or signing) | Fix the config (see `validate()`), or the Google Pay Console registration. |
| `SDK_NOT_INITIALIZED` | The SDK was not initialized. Logged and sent as a telemetry event; a start before `init` publishes no result. A checkout whose authentication parameters were lost while the sheet opened still ends with this code | `init` before starting; see the note under [Starting the checkout yourself](#starting-the-checkout-yourself). |
| `PLAY_SERVICES` | Google Play services is missing, disabled or too old | Offer another payment method. |
| `SHEET_ERROR` | The sheet ended with an error or without a result, did not start within about ten seconds, did not finish loading within 60 seconds, its host was destroyed with no confirmed card, Google never received the success answer for a confirmed card, or Google returned a status the SDK does not map | Let the shopper retry. |
| `TOKENIZE_FAILED` | The shopper closed the sheet after an in-sheet attempt failed, or while an attempt was still running. A Google error status takes priority over an earlier failed attempt | Initialize the SDK again with fresh signed parameters before the shopper starts again. After an attempt that reached Spreedly the sheet has said to start again, and `httpStatus` and `spreedlyErrorKey` on the failure say why. |
| `TOKENIZE_TIMEOUT` | The shopper closed the sheet after an in-sheet attempt timed out. An attempt times out after 20 seconds and the sheet stays open, saying to start again | Initialize the SDK again, then let the shopper start again. Spreedly may still have created a payment method for the slow attempt that your app never receives. Match that token to your own order. A retry in the same sheet reuses the signed set and can come back HTTP 401, and it can create another payment method. |

`GooglePayErrorCode` also has `CANCELED` and `SDK_NOT_INITIALIZED`, which a `Failed` result does not normally carry:
a dismissed sheet arrives as `PaymentResult.Canceled`, and an uninitialized SDK has nowhere to publish. A `when`
over the enum can use an `else` branch for both.

## Limitations

- A late callback can reach a newer checkout when the system destroys the sheet host (for example with "Don't keep
  activities"). Google's sheet can outlive that host and calls the module's service, which carries no checkout id,
  and the SDK gets no result for the sheet. After the 30 second hold (see
  [Starting the checkout yourself](#starting-the-checkout-yourself)) a card confirmed in that old sheet is tokenized with
  the config of the checkout that started since, for example its `metadata` and requested fields. The token carries no
  amount, so your server's own order decides what is charged. `cancel()` does not have this problem once the sheet has
  started: the SDK waits for the sheet to close before it allows a new checkout.
  This limit is kept on purpose:
  - Google's callback and `PaymentData` carry no value that the SDK chose, so the SDK cannot tell an old sheet's
    approval from a new one's. The Google transaction id is created by Google when the sheet opens, so it is not known
    when the checkout starts.
  - Google's `PaymentData` on Android carries no amount or currency (it has the token, card information, email,
    addresses and that Google transaction id), so the SDK cannot compare the old sheet's amount with the new
    checkout's.
  - It needs all of these together: the system destroys the host while the sheet is open and the process stays
    alive, a new checkout with different config starts after the 30 second hold, and the shopper then approves the
    old sheet. If the process dies, the late callback finds no checkout and the sheet shows an error.
  - The effect is a payment method that carries the newer checkout's `metadata` and requested fields. It has no amount
    and no charge, and your server decides what to charge for which order.
  - Blocking every new Google Pay checkout until the app restarts would close the window, but a sheet that never
    reports would then lock Google Pay out of the app, which is the more likely failure. A per-checkout value returned
    by Google would close it fully; that needs a change in Spreedly Core and is not available.
  - To avoid it, do not start a new checkout with different `metadata` or requested fields right after the app comes
    back from the background with an old Google Pay sheet still on screen. Check that the order you pass in is the one
    the shopper is paying, and match the token to your order on your server.
- A returning shopper is not remembered: the SDK does not default to Google Pay for someone who used it before.
  Keep that preference in your own app if you want it.
- Not in this release: delivery options and price updates while the sheet is open, line items (an itemized order with
  a total label) on the sheet, a shopper phone number, the
  deferred and automatic reload merchant-initiated types (`merchantInitiated` accepts only `Recurring`), and a
  setting to show the button only to shoppers who already have a payment method. The button shows whenever Google
  says Google Pay is available.
- If the system recreates the sheet's transparent host for a configuration change (the manifest declares the changes
  that would otherwise recreate it, including `grammaticalGender`), the checkout carries on: the new instance takes
  over the sheet result and nothing is published for the old one.
- If the system destroys the sheet's transparent host while Google's sheet is open, for example under memory pressure,
  the checkout ends with a `SHEET_ERROR` failure, unless a confirmed card was already held, which is then returned as
  `Completed`. In our device checks the developer option **Don't keep activities** did not trigger it, and rotating the
  device with the sheet open completes normally. Back is ignored while an attempt is being tokenized.
- Recurring checkouts only declare the terms in the sheet; the later charges
  are made by your server (see [Charging later](#charging-later-stored-credentials)).
- The billing address, delivery address and email are sent to Spreedly and returned on the result.
- Card networks default to AMEX, DISCOVER, JCB, MASTERCARD and VISA. INTERAC can be added. ELECTRON, MAESTRO, ELO and ELO_DEBIT work only for Brazilian combination cards (`countryCode` `BR`, and both networks of a pair listed: VISA with ELECTRON, MASTERCARD with MAESTRO, ELO with ELO_DEBIT; a missing partner gives `INVALID_CONFIG`). Spreedly vaults a card only when its BIN matches a brand on its supported cards page, so a network that page does not cover is declined; ELECTRON and ELO_DEBIT are not named there.
- The SDK sends no `merchantId`; it sends your Spreedly environment key to Google as the gateway merchant id. Your app is
  registered in the Google Pay Console.
- A name, address or email value longer than 256 characters is ignored, and a Google payload with comments or a quote
  inside an unquoted value is refused as malformed.
- If a Google payload names the same member twice, the last value is read, and the SDK forwards the token text to
  Spreedly unread and unchanged, so Spreedly Core checks its signature. The SDK limits the payload to 128 KiB, the
  token to 64 KiB and the nesting to 32 levels before it parses anything.
- The error text Google shows inside the sheet comes from two string resources. They are English; override them in
  your own `strings.xml` (and its translations) to localize them.
  - `googlepay_sheet_error` ("We couldn't complete this payment. Please try another card.") is shown when the SDK
    rejected the payload before it sent anything to Spreedly (malformed, too large or too deep, or a token that is
    missing or has the wrong shape), when the callback itself failed before an attempt could start, or for a second
    Google callback while an attempt is running or after a success was already answered. The signed set is still
    unused in the first case, so another card can succeed.
  - `googlepay_sheet_restart` ("We couldn't authorize this payment. Please close this window and start again.") is
    shown when a retry in that sheet is not expected to succeed. That is the case after any attempt that reached Spreedly, whatever
    it answered: HTTP 401 (the status this SDK has seen when Enhanced Security rejects a reused signed set),
    HTTP 402 (the account is inactive), HTTP 406 (the request was blocked, or the Accept header was not accepted),
    any other HTTP error such as 422 or 5xx, a payment method that was not created, a timeout, or a call that failed.
    Every attempt in the sheet uses the signed set the SDK was initialized with, and with Enhanced Security on
    Spreedly spends it before it creates the payment method, so another card can only get HTTP 401. The SDK cannot
    see that setting, so it applies the rule to every environment. A timeout or an HTTP 5xx may still have created a
    payment method the app never receives: match the token to your own order. The text is also shown when the SDK has
    no auth parameters or the environment key changed since the checkout started, or when a card was confirmed in a
    sheet whose checkout was canceled, ended, destroyed or never existed, including a checkout canceled or destroyed
    while the call to Spreedly was still running, or when a card was already confirmed but Google never received
    the SUCCESS answer, so the sheet cannot succeed any more. Because some of these cases never reach Spreedly, the
    restart text is not proof that Spreedly spent the signed set. It is recovery guidance and not a guarantee: with
    Enhanced Security off Spreedly does not check the signed set, so a retry in the same sheet could still succeed.
- Authentication parameters are read from the initialized SDK and not renewed. Spreedly checks the nonce,
  timestamp, and signature only when [Enhanced Security](https://developer.spreedly.com/docs/tokenization) is on for
  that environment. With it on, a signed set creates one payment method. A second tokenize with the same set is
  rejected. HTTP 401 is the status this SDK has seen for that rejection, and the sheet then shows "close this
  window and start again" (`googlepay_sheet_restart`, see above), because another card cannot succeed once
  Spreedly has used the set. Spreedly's tokenization page does not name that HTTP status. With it off, Spreedly does not check
  the set, so the same parameters can create another payment method. Turn Enhanced Security on in TEST and in
  PRODUCTION before you go live. Initialize the SDK again with fresh parameters after each checkout. The sample app
  does this after a completed checkout, after one that failed while tokenizing, and, while the payment sheet is open,
  after any failed Google Pay attempt. In the payment sheet's wallet row
  the card form and the Google Pay button read the same initialized SDK, so they share one signed set: once
  Spreedly has used it for one method, an attempt with the other is rejected the same way. Initialize again after
  any attempt in the sheet that reached Spreedly, whichever method it used, before the shopper tries the other.
  The environment key is read when the checkout starts: if you initialize another `Spreedly` instance with a
  different environment key while a sheet is open, tokenization in that sheet fails with an error and Spreedly is
  not called.
- `tokenUpdateUrl` is not supported in this release. Spreedly Core does not host a token lifecycle endpoint yet, so a
  merchant URL could not read the messages Google sends there.

## Troubleshooting

**No button appears.** Google reports the shopper cannot pay, the config is invalid (call `validate()`),
Google Play services is unavailable, or the screen is not hosted in an Activity. The button is hidden on purpose
in all of these cases. The log tags `GooglePayReadiness` and `GooglePayAvailabilityCheck` say which one applies: an invalid config names the
broken rules, a failed query is logged with its status, and a query that took longer than 10 seconds is logged by
`GooglePayAvailabilityCheck`; a plain "cannot pay" answer logs nothing. The sample app's Google Pay
screen shows a Retry button when SDK initialization fails, and a note when Google says the shopper cannot pay.

**The button works in `TEST` but not in `PRODUCTION`.** Your app is not approved in the Console yet, or
the build is not signed with the release key registered on Google Play.

**Nothing happens on tap.** `Spreedly.init` has not completed, so `startCheckout` returned `false` and only
logged `SDK_NOT_INITIALIZED`. Initialize before showing the button.

**The sheet stays open with an error after confirming a card.** Tokenization failed inside the sheet.
Check your environment key and gateway, and the `google_pay_authorized` events in your logs. If the text says to
close the window and start again, a retry in that sheet is not expected to succeed. Usually the attempt reached Spreedly and the
signed set is spent: initialize the SDK again with fresh parameters before the next checkout. The text also shows
when the checkout is gone before any request (the SDK is not initialized, the session ended, the environment key
changed or the checkout was canceled), so read `httpStatus` and `spreedlyErrorKey` on the failure to tell the cases
apart and to see why. An HTTP 401 is the status this SDK has seen when Enhanced Security rejects a reused signed set,
and the key tells a used set from bad credentials. Without Enhanced Security, Spreedly does not check the set, so that 401 does not happen.

**The payment sheet stays open after paying with the Google Pay row, or the token never arrives.** The module
publishes its result through `Spreedly.getInstance()`, which is the `Spreedly` object created last. If your app
creates more than one (one per screen, for example), the result goes to the newest one while the sheet listens on
an older one. Collect results from the instance created last, or keep one `Spreedly` instance and call `init` on it
again for fresh parameters.

**Google does not call the module's service, or your own callbacks service wins.** Google resolves one service for
the `com.google.android.gms.wallet.callback.PAYMENT_DATA_CALLBACKS` action. If your app already declares its own
service for it, remove that declaration or the tokenization inside the sheet cannot run. Do not run a second Google Pay
sheet with its own callbacks while an SDK checkout is open: the callbacks carry no checkout id, so Google can route them
to this module's service.

**A second tap does nothing.** A checkout is already running; the SDK allows one at a time and ignores
the second. The same holds after `cancel()` until the shopper closes the canceled sheet, and for about 30 seconds after the system destroys the sheet host. The button's
`onCheckoutNotStarted()` runs for such a tap, so you can tell the shopper to try again in a moment.

# Testing Guide

How to test your Spreedly Android SDK integration before going to production.

## Test Environment Setup

### Prerequisites

- A Spreedly test environment with a valid `environmentKey`
- Backend-signed authentication parameters (nonce, signature, timestamp, certificateToken)
- **Secure tokenization enabled** for your environment — see [Enable secure tokenization](getting-started.md#enable-secure-tokenization-required)
- For 3DS: a Forter `siteId` configured in your Spreedly environment
- For Stripe APM: a Stripe test publishable key (`pk_test_...`) and a Stripe Payment Intents gateway
- For Braintree APM: a Braintree sandbox gateway configured in Spreedly
- For offsite payments: an offsite gateway (use SPREL for testing)

### Test vs Production

| Setting | Test | Production |
|---------|------|------------|
| Card numbers | Use test cards below | Real cards |
| Environment | Spreedly test environment | Spreedly live environment |
| Stripe key | `pk_test_...` | `pk_live_...` |
| Braintree gateway | Sandbox gateway | Production gateway |
| Offsite gateway | SPREL (test) | PayPal, EBANX, etc. |
| Forter portal | Sandbox > Mobile Events Viewer | Production dashboard |

### Secure tokenization staging checks

Use a **dedicated Spreedly test environment** for the scenarios below. Do **not** disable secure
tokenization in production to debug failures.

| Scenario | What to exercise | What to look for |
|----------|------------------|------------------|
| Setting **on** + fresh signed params | Express checkout, custom card form, or ACH | Create succeeds. Payment-method token on `paymentResultFlow` |
| Recache | Recache a saved card | Success on `recacheResultFlow` or the `recachePaymentMethod` return. Same payment-method token. Nothing new on `paymentResultFlow`. The recache request sends the environment key and the CVV. It does not send `nonce`, `signature`, `timestamp`, or `certificate_token`, so do not use recache to test signature enforcement |
| Setting **on** + fresh signed params | Offsite | Offsite create succeeds and returns that flow's payment-method token |
| Setting **on** + fresh signed params | Click to Pay with tokenize | Payment-method token after tokenize |
| Setting **on** + expired or reused params | Submit a card or ACH | That create is rejected. `sdk.init()` still completes: it checks that the fields are non-blank and does not call Spreedly ([Troubleshooting](troubleshooting.md#sdk-initialization)) |
| Setting **on** + invalid nonblank signature | Submit a card or ACH | That create is rejected. This is the check that Enhanced Security is enforcing signatures. `sdk.init()` rejects a blank signature before any request, so an omitted signature never reaches Spreedly through the SDK |
| Setting **on** + wrong `environmentKey` | Submit a payment method | Not a reliable negative check. Organization-level certificates are valid in every environment, and the signed string does not include the environment key |
| Setting **on** + **Payment method submission** set to **iFrame or Spreedly Express** | In a test environment, each create path you ship: native card, ACH, offsite, Click to Pay, and any server-to-server Create | Record which calls succeed and which are rejected. Confirm the setting with Spreedly before production |
| Setting **off** (test env only) | Card, ACH, offsite, and Click to Pay tokenize | May succeed without a valid signature. Not a production configuration. Recache is not a signature check |

Confirm dashboard menu names (**Environment settings → Security → Enhanced Security → Enable secure
tokenization**) against the live UI before go-live. Platform enforcement details:
[Securing iFrame or Checkout SDK](https://developer.spreedly.com/docs/securing-iframe).

## Test Card Numbers

### Credit Card Tokenization

| Card Number | Brand | Use Case |
|-------------|-------|----------|
| `4111 1111 1111 1111` | Visa | Successful tokenization |
| `5555 5555 5555 4444` | Mastercard | Successful tokenization |
| `3782 822463 10005` | American Express | Successful tokenization |

Use any future expiry date (e.g., `12/30`) and any 3-digit CVV (e.g., `123`).

### 3DS (Forter Global)

| Card Number | 3DS Behavior | Expected Result |
|-------------|--------------|-----------------|
| `4000 0000 0000 0002` | Requires 3DS challenge | Challenge appears, complete to succeed |
| `4000 0000 0000 0101` | 3DS authentication fails | Challenge fails with error |
| `4242 4242 4242 4242` | Frictionless 3DS | No challenge, instant success |

Contact your Spreedly account manager or Forter support for complete test card lists specific to your configuration.

### 3DS (Gateway-Specific)

Use test **amounts** (not card numbers) to trigger different 3DS scenarios:

| Amount | Cents | Scenario |
|--------|-------|----------|
| $30.03 | 3003 | Device fingerprint only (no challenge) |
| $30.04 | 3004 | Device fingerprint + challenge (retained card) |
| $30.05 | 3005 | Direct challenge (no fingerprint) |

Your purchase request must include `attempt_3dsecure: true` for 3DS to trigger.

### EBANX Test Data

| Field | Brazil (Pix/Boleto/NuPay) | Mexico (OXXO) |
|-------|--------------------------|---------------|
| **CPF/Document** | `853.513.468-93` | Not required |
| **Name** | `Ana Santos Araujo` | `Manuela E. Beyer Rocabado` |
| **Email** | `test@test.com` | `test@test.com` |
| **Phone** | `8522847035` | `(040) 577-7687` |
| **Address** | `Rua E, 1040` | `Oyono, 882` |
| **City** | `Maracanaú` | `Hermosillo` |
| **State** | `CE` | `Sonora` |
| **Zip** | `12345` | `48822` |
| **Country** | `BR` | `MX` |
| **Currency** | `BRL` | `MXN` |

## Testing Each Payment Flow

### Card Tokenization (Express Checkout)

1. Initialize the SDK with fresh backend-signed parameters
2. Call `sdk.expressCheckout()` to present the payment sheet
3. Enter a test card number, future expiry, and any CVV
4. Tap "Pay"
5. Collect the result from `sdk.paymentResultFlow`:
   - `PaymentResult.Completed` with a `token` means success
   - `PaymentResult.Failed` indicates an error — check `errorType` and `apiError`
   - `PaymentResult.Canceled` means the user dismissed the sheet

### Card Tokenization (Custom Payment Forms / Hosted Fields)

1. Initialize the SDK
2. Render hosted fields via `SPLTextField` composables
3. Fill in test card data
4. Call `sdk.createCreditCard(...)` with form fields and any additional fields
5. Verify `PaymentResult.Completed` via `paymentResultFlow`

### Recaching (CVV Update)

1. Initialize the SDK
2. Present the recache UI with a saved payment method token
3. Enter any 3-digit CVV
4. Submit and verify `PaymentResult.Completed`

See [Recaching](recaching.md) for configuration details.

### 3DS Global (Forter)

1. Initialize the SDK with `forterSiteId` in `SpreedlySDKInitOptions`
2. Tokenize a card, send the token to your backend to create a purchase
3. If the purchase response includes `sca_authentication`, call `sdk.showThreeDSChallenge(transactionToken)`
4. Complete the challenge in the Forter UI
5. Collect results from `sdk.threeDSChallengeResultFlow`
6. Verify events in the Forter Portal under **Sandbox > Mobile Events Viewer**

See [3DS Global](3ds-global.md) for the full integration.

### 3DS Gateway-Specific

1. Initialize the SDK
2. Tokenize a card, send the token to your backend
3. Create a purchase with `attempt_3dsecure: true` and a test amount (e.g., 3005 cents for a direct challenge)
4. If the response includes `required_action`, call `sdk.showThreeDSChallenge(transactionToken)` with the Activity reference
5. The challenge opens in a Chrome Custom Tab (or Auth Tab on Chrome 137+)
6. Complete the challenge and verify the result via `gatewaySpecific3DSTriggerCompletionFlow`

See [3DS Gateway-Specific](3ds-gateway-specific.md) for the full integration.

### Offsite Payments (SPREL Test Gateway)

1. Initialize the SDK
2. Configure with `OffsitePaymentMethodType.SPREL`:

```kotlin
val config = OffsitePaymentConfig(
    paymentMethodType = OffsitePaymentMethodType.SPREL,
    email = "test@example.com",
    fullName = "Test User",
    documentId = DocumentId.standard("123456789"),
    country = "BR",
)
```

3. Tokenize, purchase via your backend, then call `SpreedlyOffsiteCheckout.present(token, activity)`
4. Complete checkout on the SPREL test page in Chrome Custom Tab
5. Verify the deep link returns to your app and `PaymentResult` is received

See [Offsite Payments](offsite-payments.md) for EBANX (Pix, Boleto, NuPay, OXXO) and PayPal flows.

### Stripe APM

1. Initialize the SDK
2. Configure with Stripe test keys:

```kotlin
val config = StripeAPMConfig(
    publishableKey = "pk_test_...",
    clientSecret = clientSecret,       // From test purchase response
    transactionToken = transactionToken,
    merchantDisplayName = "Test Store",
)
```

3. Present the Stripe PaymentSheet via `SpreedlyStripeAPMCheckout.present()`
4. Select an APM (e.g., iDEAL) and complete the test payment
5. Verify `PaymentResult` received via `paymentResultFlow`

See [Stripe APM](stripe-apm.md) for the full integration.

### Braintree APM (PayPal / Venmo)

1. Configure a Braintree sandbox gateway in your Spreedly environment
2. Use sandbox credentials for PayPal and Venmo testing
3. Set `braintreeGatewayToken` in `apikeys.properties` to the sandbox gateway token
4. PayPal: use PayPal sandbox buyer accounts for the PayPal checkout flow
5. Venmo: requires the Venmo app installed on the test device, or use Braintree SDK's test mode

See [Braintree APM](braintree-apm.md) for the full integration.

### ACH Bank Account

1. Initialize the SDK
2. Use the pre-built bank account sheet or custom form
3. Enter test bank account details (routing number, account number)
4. Submit and verify `PaymentResult.Completed`

See [ACH Bank Account](ach-bank-account.md) for the full integration.

## Testing Error Scenarios

### Trigger Common Errors

```kotlin
// Test account inactive (test gateway + non-test PAN) — use only synthetic test cards in QA builds
// Example: gateway in test mode but PAN not on the gateway's test list may return ACCOUNT_INACTIVE

// Test validation errors (use empty required fields)
// Present additionalFields keys pluck their value unchanged (including "" and whitespace-only),
// matching Checkout Web SDK tokenize. Omit a key to keep form state for that field.
sdk.createCreditCard(
    formFields = listOf(FormFieldType.CARD(true)),
    additionalFields = mapOf(
        AdditionalField.FIRST_NAME to "",
        AdditionalField.LAST_NAME to "",
    )
)

// Test success scenario (use test card)
// Set card number to "4111111111111111" in UI first
sdk.createCreditCard(
    formFields = listOf(FormFieldType.CARD(true)),
    additionalFields = mapOf(
        AdditionalField.FIRST_NAME to "John",
        AdditionalField.LAST_NAME to "Doe",
    )
)
```

### Expected Error Types

| Scenario | Error | API Error Enum |
|----------|-------|----------------|
| Non-test PAN in test gateway | 422 with `errors.account_inactive` | `SpreedlyApiError.ACCOUNT_INACTIVE` |
| Empty required fields | Validation error | `SpreedlyApiError.VALIDATION_ERROR` |
| Invalid/expired auth params | 401 Unauthorized | `SpreedlyApiError.UNAUTHORIZED` |
| Billing / account issues | 402 Payment Required | `SpreedlyApiError.PAYMENT_REQUIRED` |
| No network | Network error | `SpreedlyNetworkError` via `PaymentResult.Failed` |

For full error handling patterns, see [Error Handling](error-handling.md).

## Verifying with Logcat

Filter SDK logs in Android Studio's Logcat panel:

```
package:mine (tag~:^Spreedly- | tag:HttpClient)
```

Flow-specific filters:

```bash
# Stripe APM
adb logcat | grep -E "(Spreedly|StripeAPM|SpreedlyStripeAPMCheckout)"

# 3DS (Forter)
adb logcat | grep -E "(Spreedly|Forter3DS|ThreeDSChallenge)"

# Offsite payments
adb logcat | grep -E "(Spreedly|SpreedlyOffsiteCheckout|OffsiteReturn)"

# Braintree
adb logcat | grep -E "(Spreedly|Braintree)"
```

Key log messages to look for during offsite flows:

- `"Submitting offsite payment method"` -- Tokenization started
- `"Offsite payment method created successfully"` -- Token received
- `"Present called with transaction"` -- Checkout launch
- `"Launching Custom Tab"` -- Browser opened
- `"Return URL received: ..."` -- Deep link received
- `"Publishing payment result"` -- Final result

## Verifying Telemetry (Datadog)

The SDK sends telemetry to Spreedly's Datadog account when you pass a `context` in `SpreedlySDKInitOptions`. The logs are not visible to merchants, so verify locally: in Logcat, filter for `Spreedly` or `Datadog`. On SDK init you should see `"Datadog logging initialized successfully"`.

See the [Privacy Policy](privacy-policy.md) for what is sent. For telemetry troubleshooting, see [Troubleshooting](troubleshooting.md).

## Running the Demo App

The SDK includes a demo app (the `:app` module) with screens for every payment flow. This is the fastest way to verify SDK behavior end-to-end.

1. Clone the repo and create `apikeys.properties` with your credentials. For the default sample backend (`https://checkout.spreedly-demo.dev`), set a real `environmentKey` (the one your sample backend signs with), plus `backendBasicAuthUser` and `backendBasicAuthPassword` when your team provides them (see [Demo backend](#demo-backend)). To use your own backend, change `demoBackendUrl` in `app/build.gradle.kts`.
2. Open in Android Studio, select the `developmentDebug` build variant
3. Run on an emulator or device

Available demo screens: Payment Bottom Sheet, Reusable Payment Bottom Sheet, Basic Form, Additional Fields, Custom Theme, Flexible Expiry, Custom Text Fields, Recaching Showcase, 3DS Gateway-Specific, 3DS Forter, Offsite Payments, EBANX, Stripe APM, Braintree, Design System Showcase.

### Demo backend

The demo app never calls the Spreedly Core API with your API secret. It calls a merchant backend at the base URL in `demoBackendUrl`, near the top of `app/build.gradle.kts`, and that backend calls Spreedly. The default is `https://checkout.spreedly-demo.dev` (Spreedly's Fastly-fronted sample). That host expects HTTP Basic auth on backend calls — set `backendBasicAuthUser` and `backendBasicAuthPassword` in `apikeys.properties` (see below). For your own integration, change `demoBackendUrl` to your backend host:

```kotlin
val demoBackendUrl = "https://backend.example.com"
```

Your backend must sign auth params with the certificate for the environment key in `apikeys.properties`, which the sample backend can't do for your environment.

For backends without HTTP Basic auth, leave `backendBasicAuthUser` and `backendBasicAuthPassword` blank — the app omits the `Authorization` header. Never commit real credentials; use your team's secret store for staging values.

The sample-backend Basic auth header is sent only on **HTTPS** requests whose origin matches `demoBackendUrl` in `app/build.gradle.kts`, not to other merchant backends when a screen passes a custom `baseUrl`. Plain HTTP (including local emulator hosts) never receives those credentials. The header uses **UTF-8** credential encoding (not ISO-8859-1). Values are compiled into **debug** sample builds only; release builds leave both fields empty even if you set them locally. Use **debug** Firebase distributions and hosted-staging QA with **synthetic test cards** from [Test Card Numbers](#test-card-numbers) only — not live PANs. Use a debug build when your
team's CI supplies a real Spreedly test `environmentKey` (not the CI dummy placeholder) alongside
the Basic-auth credentials; Basic auth alone does not align tokenization with the sample backend.
Release Firebase builds are for minified/UI smoke unless you point `demoBackendUrl` at your own backend.

```properties
# apikeys.properties — only when the sample backend requires HTTP Basic auth
backendBasicAuthUser=your_user_here
backendBasicAuthPassword=your_password_here

# Omit redirect_url on sample-backend purchases when using the Spreedly-hosted demo (see below)
spreedlyOmitRedirectUrl=true
```

When `spreedlyOmitRedirectUrl` is `true`, `YES`, or `1`, the sample app leaves `redirect_url` out of purchase bodies **only** when the omit flag is on, `demoBackendUrl` is the Spreedly-hosted sample, and the purchase client targets that same **HTTPS origin** (scheme, host, and port) — `POST /api/v1/create-purchase`, `POST /api/v1/purchase`, and legacy `POST /offsite-purchase`. A different host, `http://`, or a non-default port keeps `redirect_url` even when the hostname matches. Custom `demoBackendUrl` values keep `redirect_url` in the JSON body; Gradle defaults the omit flag to **on** only when `demoBackendUrl` matches the **canonical** default hosted URL exactly (not another port or path on the same hostname). Override without editing `apikeys.properties` with `-PSPREEDLY_OMIT_REDIRECT_URL=true|false`.

`demoBackendUrl` takes a scheme and host, an optional port and an optional path prefix, with no query or fragment: `https://backend.example.test`, `http://10.0.2.2:8080` (your machine, from the emulator) or `https://backend.example.test/demo`. A path prefix applies to every endpoint below. If the value is missing or malformed, the app shows `Set demoBackendUrl (scheme and host) in app/build.gradle.kts`. Auth parameters and payment-method tokens travel over this URL, so use `https://`. Plain `http://` is accepted only for a local host (`localhost`, loopback, the emulator's `10.0.2.2`, a private-network address or a `.local` name) and only in debug builds; any other host, and every release build, is rejected with `Use https for demoBackendUrl; plain http is allowed only for a local host in debug builds`. Android also blocks plain `http://` unless the app's network security config allows it for that host, so scope any exception to your local host, not to all domains.

All bodies are JSON. Your backend picks the gateway, signs requests, and authenticates to Spreedly with your environment key and access secret.

On the **Spreedly-hosted sample backend**, saved **credit cards** are stored on the device (not listed from a shared server); `GET /api/v1/payment_methods` is not used. **Delete** and **Clear all** in the demo update that on-device list only; they do not remove vaulted payment methods from the Spreedly environment. Retain ownership uses a **per-install** UUID in app storage (`SampleAppOwnerSecret` — the Web sample uses the same key name in `sessionStorage` per tab); `sample_app_owner` metadata is the SHA-256 hex of that value. Android excludes the owner and saved-card preference files from cloud backup and device-to-device transfer so a new installation does not inherit another device's sample ownership boundary. Tokenizations that you may retain on that backend must include that metadata (`sample_app_owner` on card, bank (drop-in and headless), hosted-field, Java express, **Google Pay wallet** on the dedicated Google Pay screen and the generic bottom-sheet wallet row, and sheet card-form `tokenizationMetadata` where used). Successful **Google Pay** retains are not added to the card-only local list; the sample still reports backend retain success when applicable.

When you change `demoBackendUrl` to anything other than the **canonical** default hosted URL (including another host, a path prefix, or a non-default port on the demo hostname), the sample **syncs** saved cards with `GET /api/v1/payment_methods`, uses the legacy retain response (`success: true`) without `owner_secret`, and does **not** add `sample_app_owner` to tokenization metadata (Web sample parity for hosted-only ownership). Saved cards in app storage are scoped to the configured `demoBackendUrl` **and** `environmentKey`; changing either without clearing app data drops the previous cache on first list read. On a **custom** backend, in-place upgrades that only add the scope marker do not show old unscoped cards until the first successful `GET /api/v1/payment_methods` sync (avoids displaying tokens that may belong to a previous URL or environment). Compose screens that show saved cards (including **Basic Form**, Additional Fields, and Recaching Showcase) and **Java** recache activities publish the scoped **local** list immediately, then call `GET /api/v1/payment_methods` on custom backends to reconcile; they skip offline mock card seeding while that sync is pending and **never** seed mock cards after a successful custom-backend list response (including an empty `payment_methods` array). Offline mock cards exist only on the **hosted** sample when the local list is empty. **Delete** on a custom backend removes the card from the demo list only (tokens the user hides are suppressed locally for that backend URL and `environmentKey`; the sample app does not call a backend delete API, and only the **256** most recent suppressions are kept — older hides may reappear after many deletes). The sample shows at most 20 **visible** valid cards after sync (hidden tokens and malformed backend rows do not count toward that cap). When you switch `demoBackendUrl` or `environmentKey`, clear app data or use **Clear all** saved cards in the demo so scope migration does not leave cards from a previous backend or environment visible. In-place upgrades that change scope without clearing are not supported. On the **hosted** sample, the first read after upgrading from an older build with no scope marker clears any leftover local cards so another backend's tokens are not reused.

| Method and path | Used by | Request | Response |
|---|---|---|---|
| `GET /api/v1/auth/params` | Every screen that tokenizes | — | `{"nonce", "timestamp", "signature", "certificateToken"}`: a fresh nonce, the timestamp, and the signature over `nonce + timestamp + certificate_token`, signed with the certificate's private key (RSA-SHA256, Base64). See [Getting Started](getting-started.md#enable-secure-tokenization-required). |
| `GET /api/v1/payment_methods` | Custom merchant demo backends only | — | `{"payment_methods": [...]}` — the sample syncs **credit cards** into local storage (not used against the Spreedly-hosted sample). |
| `PUT /api/v1/payment_methods/{token}/retain` | Screens that save a card for reuse | **Hosted sample:** JSON `{"owner_secret": "<uuid>"}`. **Custom backend:** empty PUT body (legacy). | **Hosted:** `{"transaction": {"succeeded": true, "payment_method": {...}}}` — fail-closed without `succeeded: true`; the sample reports **retain success** to the app when `succeeded: true` and adds **credit cards** to the on-device list only when display fields are valid (four ASCII-digit last four and card type). **Custom:** `{"success": true}` (and optional `payment_method`). Hosted retains require `sample_app_owner` metadata on tokenization (card form **and** Google Pay wallet config where applicable). |
| `POST /api/v1/create-purchase` | Offsite, EBANX, Stripe APM, Braintree | `{"gateway", "transaction": {...}}`. `gateway` is `paypal`, `ebanx`, `stripe`, `braintree`, or omitted for the Spreedly test gateway. `transaction` carries `amount` (minor units), `currency_code`, optional `redirect_url` (omitted only for the hosted-sample HTTPS origin when the omit flag is on), `callback_url`, `channel`, and either `payment_method_token` or, for Stripe APM and Braintree, a `payment_method` object; plus `gateway_specific_fields` where the flow needs it. | `{"transaction": {...}}` with the Spreedly transaction (`token`, `state`, `succeeded`, `message`, `checkout_url`, `gateway_specific_response_fields`), or `{"errors": [{"attribute", "key", "message"}]}` with a non-2xx status. |
| `POST /api/v1/transactions/{token}/confirm` | Braintree | `{"state": "Successful" \| "Failed" \| "Cancelled", "nonce", "message", "payment_method_type"}` | Same as `create-purchase` |
| `POST /api/v1/purchase` | 3DS Gateway-Specific, 3DS Forter | `amount`, `currency_code`, `payment_method_token`, optional `redirect_url` (same host-aware omit as create-purchase), `callback_url`, `ip`, `browser_info`, `three_ds_version`, and `attempt_3dsecure` (gateway-specific 3DS only) | `{"transaction": {...}}` with the Spreedly transaction, including its 3DS fields, or `errors` as above |
| `POST /api/v1/transactions/{token}/complete` | 3DS Gateway-Specific | `{}` | The Spreedly transaction status after completing the transaction |

The backend's purchase calls map onto Spreedly's purchase, complete and confirm endpoints; see the [Spreedly API reference](https://developer.spreedly.com/reference) for the transaction fields.

## See Also

- [Error Handling](error-handling.md) -- Error types, retry logic, user-facing messages
- [Troubleshooting](troubleshooting.md) -- Symptom-based troubleshooting across all flows
- [Getting Started](getting-started.md) -- Installation and first payment
- [Security](security.md) -- Screenshot protection, field encryption, PCI compliance

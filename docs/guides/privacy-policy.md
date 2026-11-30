# Privacy Policy

This document describes what data the Spreedly Android SDK collects, how it
is processed, and which third-party services receive it. It applies to all
modules distributed under the `com.spreedly` namespace.

## Data Collected by the SDK

### Payment data

When a user submits a payment, the SDK transmits the following to the
Spreedly API (`core.spreedly.com`) over HTTPS:

| Category | Fields |
|----------|--------|
| Authentication | Environment key, nonce, timestamp, RSA-SHA256 signature (signed with the certificate's private key on your server), certificate token |
| Card details | Card number, CVV/CVC, expiry month and year |
| Bank account | Account number (encrypted in memory), routing number, account type, holder type, optional bank name |
| Cardholder info | First name, last name, full name, company |
| Billing address | Address lines 1--2, city, state, ZIP, country, phone number |
| Shipping address | Address lines 1--2, city, state, ZIP, country, phone number |
| Optional fields | Email, custom metadata key-value pairs, `retainOnSuccess` flag |
| Google Pay (`checkout-googlepay`) | Google's encrypted payment payload, which the SDK passes on without decrypting it, and the billing address, delivery address and email only when your configuration asks Google for them. Google also returns the card's network, last four digits and funding type, and, when you set `assuranceDetailsRequired`, whether the account was verified and the cardholder authenticated; these go to your app only and are not sent to Spreedly. The SDK sends Google your merchant name, the price, currency and country, any transaction id, price label and recurring details you set, your Spreedly environment key as the gateway merchant id, and which cards and details to collect. The SDK never sees the shopper's card number, expiry or CVV; the debug-only `testCardNumber` setting is the one exception, and an app that is not debuggable refuses it |
| Mandate | Opaque merchant-supplied mandate object, forwarded verbatim. Mandate **values** are do-not-log and are never persisted on the device; request `toString` redacts them. Conversion diagnostics may include structural mandate **key paths**. Click to Pay unexpected local conversion failures expose only a static public failure message. |

For offsite payment methods (PayPal, Pix, Boleto, etc.), the same
authentication fields are sent along with the payment method type, email,
name, address, country, country code, and -- where required -- a document
identifier.

All payment data is used exclusively for tokenization and payment
processing. The SDK does not use it for advertising, profiling, or any
purpose other than completing the requested transaction.

### Telemetry data

Datadog logging starts when you pass a `context` in `SpreedlySDKInitOptions` (at
`VERBOSE` level by default). The SDK then sends operational log messages and
structured events (for example event type, module, payment method type,
sanitized API URL, HTTP method and status code, durations, success flags,
error codes and messages, hosted-field names and types) to Datadog for error
monitoring, along with the attributes below. The SDK uses its own named
Datadog instance (`spreedly-checkout-sdk`) and does not use or modify your
app's default Datadog instance. If an instance with that name already exists
and the SDK didn't create it, the SDK sends no Datadog telemetry. Telemetry is
sent with Spreedly's Datadog client token. If you create several `Spreedly`
instances, or call `init` again with a different environment key, telemetry
carries the environment key of the most recent `init` that passed `context`.
`LoggerManager.disableLogging()` and `setLogLevel()` only change Logcat output;
they don't stop Datadog telemetry.

| Attribute | Source | Example |
|-----------|--------|---------|
| Platform | Fixed value | `"Android"` |
| OS version | `Build.VERSION.RELEASE` | `"14"` |
| SDK platform | Fixed value per SDK flavor | `"checkout-android"` |
| SDK version | Build-time constant | `"x.y.z"` |
| Event type | Event name set by the SDK (`event_type`) | `"payment_method_created"` |
| Tag | Log tag set by the SDK | `"PaymentFailure"` |
| Session ID | Random UUID per SDK init | `"a1b2c3d4-..."` (ephemeral, not tied to a user) |
| Region | Mapped from network country ISO code (coarse) | `"america"` |
| Carrier | Network operator name | `"Verizon"` |
| Environment key | Complete key from `SpreedlySDKInitOptions.environmentKey`, sent to Datadog (third-party processor) | `"your_environment_key"` |
| Error code | Payment failure code | `"CLIENT_ERROR"` |
| Error message | Payment failure message | `"Failed to create payment method"` |
| Network info | Datadog SDK (connectivity type) | Wi-Fi / cellular |
| RN version (React Native only) | `SpreedlySDKInitOptions.rnVersion` | `"0.76.5"` |
| RN SDK version (React Native only) | `SpreedlySDKInitOptions.rnSdkVersion` | `"1.3.0"` |

The `region` attribute is a coarse geographic label (e.g. "america",
"europe") derived from the mobile network country code -- not from GPS or
fine-grained location. The `carrier` attribute is the operator name
(e.g. "Verizon"). The `session_id` is a temporary UUID generated on each
SDK init; it is not persisted and is not tied to any user identity. None
of the attributes the SDK sets are used for user identification.

The Datadog Android SDK may also attach its own standard log fields when it
uploads logs (for example device and OS details and the app's package name
and version), and Datadog may record the IP address of the upload. See
Datadog's documentation for the current list.

The RN version attributes are only sent when the integration is React
Native (`sdkPlatform = SdkPlatform.REACT_NATIVE`); native Android
integrations never send them. Values are validated as short version
strings (letters, digits, `.`, `-`, `+`, `_`, up to 32 characters) and
rejected if they would be redacted by `LogSanitizer` -- for example a
card-number-shaped digit run -- before being sent; anything else is
dropped.

Log messages and event attributes pass through `LogSanitizer` before
transmission. Card-number-like digit runs, labeled CVV values, labeled
tokens, secrets, API keys, passwords and signatures, labeled bank routing and
account numbers, and email addresses are replaced with `[REDACTED]`. This is pattern-based, so it reduces but does not
guarantee the absence of such values. URL paths containing
payment method or transaction tokens are also sanitized. The system
attributes above and `environment_key` are sent as collected. See the [Security](security.md)
guide for the full list of sanitized patterns.

Integrators can reduce or stop Datadog telemetry after `init`:

```kotlin
import com.spreedly.analytics.LogLevel

sdk.setDatadogLogLevel(LogLevel.ERROR) // errors only
sdk.setDatadogLogLevel(LogLevel.NONE)  // no further Datadog telemetry
```

Telemetry starts during `init`, so events emitted before you call
`setDatadogLogLevel` are still sent, and batches the Datadog SDK has already
queued may still upload. The level applies to every SDK instance in the app,
not to one instance, and has no effect on your app's own Datadog instance. Creating
a new instance doesn't change it, but the first `init` that passes `context` on any new instance starts
Datadog again at the default level, replacing a level you set earlier through
any instance (including `NONE`). A later `init` on an instance that already
started Datadog leaves the level alone. If you create a new instance per
payment flow, call `setDatadogLogLevel` after each instance's first `init`.

To keep Datadog telemetry off entirely, do not pass `context` in
`SpreedlySDKInitOptions` on any `init` in your app. Global 3DS (Forter) also
needs `context`: without it `forterSiteId` is ignored and Global 3DS is not
available, so this option does not fit an integration that uses Global 3DS.

The SDK always starts Datadog with tracking consent granted and has no
separate consent API. Telemetry is controlled by you, the merchant, through
`context` and `setDatadogLogLevel`; end users have no in-SDK opt-out, which
matters for your Google Play data safety answers.

Datadog processes this telemetry on behalf of Spreedly (US1 region). The SDK is designed to
exclude card data (number, CVV, expiry) from telemetry and sanitizes log
output before sending (see [Security](security.md)). If you complete Google Play data safety
disclosures, treat this as operational diagnostics data and confirm the
classification with your own compliance team.

## Data Not Collected

The SDK does **not** collect:

- Device IDs or advertising identifiers (the Datadog SDK may add its own
  fields, see Telemetry data)
- GPS or fine-grained location data (region is derived from the mobile
  carrier's country code, not from GPS)
- Advertising analytics or cross-app tracking (the SDK sends operational
  events about its own flows, described under Telemetry data)
- Contact lists, calendar data, or other on-device content
- Biometric data

## How Data Is Processed

### Payment data

1. Card numbers, CVV values, and bank account numbers are encrypted in memory using AES-128-GCM
   with a per-process random key (one `SecureRandom` 128-bit key for the process, not per SDK
   instance) that is never persisted to disk.
2. Encrypted values are decrypted only when the SDK needs the plaintext for
   validation, card scheme detection, or API submission.
3. Data is transmitted over HTTPS to `core.spreedly.com` and is not stored
   locally in SharedPreferences, databases, or the file system.
4. Once the Spreedly API returns a payment method token, the raw card data
   is no longer needed and exists only in process memory until garbage
   collected. Recache CVV is held in process memory only (not in saved instance state).

### Telemetry data

1. Log messages are sanitized by `LogSanitizer` to strip any sensitive
   values that may have been included in error messages.
2. Sanitized logs are batched by the Datadog SDK and uploaded approximately
   every 5 seconds.
3. SDK-controlled logging and telemetry paths run through `LogSanitizer` for supported
   PAN/CVV/token/credential patterns. That is not a guarantee that every string a merchant
   logs, or every residual public error getter, is free of sensitive data. See
   [Security](security.md).

## Third-Party Services

| Service | Purpose | Data received | Optional |
|---------|---------|---------------|----------|
| **Spreedly API** (`core.spreedly.com`) | Payment tokenization | Payment data listed above | No (core function) |
| **Datadog** | Error monitoring and telemetry | Sanitized telemetry listed above | Yes (omit `context`, which also disables Global 3DS, or reduce with `setDatadogLogLevel` after each new instance's first `init`) |
| **Braintree** (`checkout-braintree-apm`) | PayPal and Venmo payments | Braintree performs its own device data collection for fraud prevention | Yes (module not required) |
| **Stripe** (`checkout-stripe-apm`) | iDEAL, Bancontact, EPS, P24, SEPA | Stripe processes payment data through its own PaymentSheet | Yes (module not required) |
| **Google Pay** (`checkout-googlepay`) | Google Pay payments | Google collects the card and shows its own payment sheet through Google Play services; the SDK sends Google your merchant name, the price, currency and country, any transaction id, price label and recurring details you set, your Spreedly environment key as the gateway merchant id, and which cards and details to collect, and receives Google's encrypted payload, the card's network, last four digits and funding type, the assurance flags when you request them, and the billing address, delivery address and email only when your configuration asks for them. It never sees the shopper's full card number, expiry or CVV; the debug-only `testCardNumber` setting is the one exception, and an app that is not debuggable refuses it | Yes (module not required) |
| **3DS gateway** (`checkout-threeds`) | 3D Secure authentication | For Gateway-Specific 3DS the SDK loads the gateway's device fingerprint page in a Chrome Custom Tab; fingerprinting is performed by the gateway, not the SDK. For Global 3DS (Forter) the SDK provides a `DeviceInfoCollector` utility that reads device model and OS version; the merchant calls this and sends the result to their backend. | Yes (module not required) |

Each optional module has its own third-party SDK with its own privacy
policy. Refer to [Braintree](https://www.braintreepayments.com/legal),
[Stripe](https://stripe.com/privacy),
[Google](https://policies.google.com/privacy), and
[Forter](https://www.forter.com/privacy-policy/) for their respective
policies.

## Data Security

The SDK implements multiple layers of protection for payment data:

- **In-memory encryption** -- AES-128-GCM for card numbers, CVV, and bank account numbers
- **No local persistence** -- sensitive data is never written to disk
- **Clipboard blocking** -- copy/cut disabled on card and CVV fields; paste disabled on CVV only
- **Screenshot prevention** -- `FLAG_SECURE` applied to payment UI
- **CVV auto-clear** -- CVV field is cleared after 3 minutes in background
- **Log sanitization** -- SDK-controlled log APIs redact supported card-number, labeled CVV,
  token, email, and secret patterns before Logcat and Datadog. Residual surfaces are listed in
  [Security](security.md).
- **HTTPS only** -- no plaintext HTTP endpoints

For full details, see the [Security](security.md) guide.

## Data Retention

The SDK does not persist sensitive payment data (card numbers, CVV, etc.)
to disk. All card data exists only in encrypted process memory and is gone
when the app process ends.

The Braintree module (`checkout-braintree-apm`) temporarily stores an
opaque session continuation token in SharedPreferences to survive browser
switches during PayPal or Venmo flows. This token contains no payment card
data and is cleared immediately when the flow completes (success, failure,
or cancellation).

Data retention on the server side is governed by each service's own
policies:

- **Spreedly**: [spreedly.com/privacy](https://www.spreedly.com/privacy)
- **Datadog**: [datadoghq.com/legal/privacy](https://www.datadoghq.com/legal/privacy/)

## PCI Compliance

The SDK is designed to support PCI DSS compliance:

- SDK-controlled logging paths are sanitized for supported sensitive-data patterns
- Card and bank account CHD is encrypted in process memory
- No card data is persisted to disk or local storage
- Transmission uses HTTPS exclusively
- Log sanitization reduces accidental exposure in Logcat or Datadog; it does not certify PCI DSS
  scope. Merchants confirm scope with their QSA or acquirer.

See the [Security](security.md) guide for the complete list of PCI
compliance controls.

## Changes to This Policy

Updates to this policy will be noted in the
[Changelog](../CHANGELOG.md). Review the changelog when upgrading to a new
SDK version.

## Contact

- **Spreedly Support**: [support.spreedly.com](https://support.spreedly.com/)
- **Spreedly Documentation**: [developer.spreedly.com](https://developer.spreedly.com/)

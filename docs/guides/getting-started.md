# Getting Started

Integrate the Spreedly Android SDK and process your first payment in under 5 minutes.

## 1. Install

Add the Spreedly Maven repository to your `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        maven {
            url = uri("https://maven.pkg.github.com/spreedly/checkout-android-maven")
            credentials {
                username = "your_github_username"
                password = "your_github_personal_access_token"
            }
        }
        // Only if you add checkout-threeds: add the Forter Maven repository with credentials.
        // See 3ds-global.md#step-1-add-maven-repository
        google()
        mavenCentral()
    }
}
```

Add the SDK dependencies to your `app/build.gradle.kts`:

```kotlin
// Replace $spreedlyVersion with the latest version
// from https://github.com/spreedly/checkout-android-maven/packages
dependencies {
    implementation("com.spreedly:checkout-payments-core:$spreedlyVersion")
    implementation("com.spreedly:checkout-hostedfields:$spreedlyVersion")
    implementation("com.spreedly:checkout-paymentsheet:$spreedlyVersion")
}
```

## 2. Initialize the SDK

Obtain authentication parameters from your backend, then initialize:

```kotlin
import com.spreedly.sdk.Spreedly
import com.spreedly.sdk.SpreedlySDKInitOptions

val sdk = Spreedly()

val options = SpreedlySDKInitOptions(
    nonce = authParams.nonce,
    signature = authParams.signature,
    certificateToken = authParams.certificateToken,
    timestamp = authParams.timestamp.toString(),
    environmentKey = "your_environment_key",
    context = applicationContext,
    // sdkPlatform = SdkPlatform.ANDROID,  // default; pass SdkPlatform.REACT_NATIVE for RN bridges
)
// RN bridges only -- properties, not constructor parameters, so adding them doesn't change
// this class's constructor or copy() signature for apps compiled against an earlier SDK version:
// options.rnVersion = "0.76.5"       // host app's React Native version
// options.rnSdkVersion = "1.3.0"     // Spreedly React Native package version

sdk.init(options)
```

**React Native bridges only** -- set `sdkPlatform` to `SdkPlatform.REACT_NATIVE` and assign the
version properties (from the host app's and the Spreedly RN package's own version metadata, not
hardcoded) after construction and before `init()`, since `copy()` does not carry them over:

```kotlin
import com.spreedly.sdk.SdkPlatform

val options = SpreedlySDKInitOptions(
    nonce = authParams.nonce,
    signature = authParams.signature,
    certificateToken = authParams.certificateToken,
    timestamp = authParams.timestamp.toString(),
    environmentKey = "your_environment_key",
    context = applicationContext,
    sdkPlatform = SdkPlatform.REACT_NATIVE,
).apply {
    rnVersion = hostReactNativeVersion
    rnSdkVersion = spreedlyReactNativePackageVersion
}

sdk.init(options)
```

Your backend signs `nonce + timestamp + certificate_token` with the certificate private key
(RSA-SHA256), then Base64-encodes it. The API access secret is not part of that signature. HMAC
signatures are rejected once secure tokenization is on. See
[Spreedly tokenization](https://developer.spreedly.com/docs/tokenization).

> **Important**: Create a new SDK instance each time users enter a payment flow. This ensures
> fresh authentication and optimal security.

### Enable secure tokenization (required)

Generating auth details (certificate token, nonce, timestamp, signature) is not enough on its
own. Until **Environment settings → Security → Enhanced Security → Enable secure tokenization**
is checked in [app.spreedly.com](https://app.spreedly.com) and you **Save changes**, Spreedly does
not enforce the signature check, so tokenization requests from your app are not authenticated. For
authoritative platform behavior and dashboard details, see
[Securing iFrame or Checkout SDK](https://developer.spreedly.com/docs/securing-iframe).

1. Sign in to [app.spreedly.com](https://app.spreedly.com) and open **Environment settings** for the
   environment you integrate.
2. Under **Security → Enhanced Security**, check **Enable secure tokenization**, then **Save
   changes**.
3. **Optional, and separate from step 2:** Under **Payment method submission**, Spreedly recommends
   **iFrame or Spreedly Express** so payment methods cannot be created through the direct API. See
   [Securing iFrame or Checkout SDK](https://developer.spreedly.com/docs/securing-iframe). Do not
   enable it until you have tried every create path you ship in a Spreedly test environment and
   confirmed the result with Spreedly. This SDK does not use one create URL:
   - Card, ACH, and Click to Pay call `v1/payment_methods/restricted` and carry the signed `nonce`,
     `timestamp`, `certificate_token`, and `signature` from `sdk.init()`.
   - Offsite (PayPal, Pix, and similar) calls `v1/payment_methods` and also carries those same
     signed auth fields.
   - Any other server-to-server Create payment method call is a direct API create.

   The restriction can reject offsite and other direct API creates. Step 2 does not require this
   restriction. With only **Enable secure tokenization** on, direct API creates still work when they
   use HTTP basic auth today — but basic auth alone does not satisfy Spreedly's separate deprecation
   of non-secure API tokenization (see below). A basic-auth-only create still needs `nonce`,
   `timestamp`, `certificate_token`, and `signature` added before end of life, or it needs to move to
   iFrame or the Checkout SDK. Confirm the plan for each one with Spreedly.

> **Per environment:** Enable **secure tokenization** in **each** environment you use (for example,
> staging and production). The setting applies to the whole environment, not just this SDK — if the
> same environment key also backs a web iFrame, iOS app, or any other integration, confirm those
> send valid signed auth details too before you save in production, not only the Android flows
> below. **Before you save** in production, confirm staging for every flow you ship that tokenizes:
> express checkout, custom fields, ACH, offsite, and Click to Pay. Recache does not tokenize and is
> not affected by this setting — see [Recaching](recaching.md#prerequisites).
> **Once secure tokenization is on, every Create payment method call** in that environment needs authentication: SDK requests must
> carry valid auth details (`nonce`, `signature`, `timestamp`, `certificate_token`), and direct API
> calls must use **HTTP basic auth**. Turning the setting on does not by itself establish PCI DSS
> compliance — confirm scope with your QSA or acquirer.

Non-secure tokenization was deprecated on **October 31, 2026**, with end of life on **December 31,
2028**. This covers any Create payment method call — direct API included — that omits `nonce`,
`timestamp`, `certificate_token`, and `signature`; HTTP basic auth by itself does not exempt a
direct API create from this. See [Direct API](https://developer.spreedly.com/docs/direct-api) and
[Securing iFrame or Checkout SDK](https://developer.spreedly.com/docs/securing-iframe) for the
current policy.

## 3. Show the Payment Sheet

Launch the Express Checkout payment sheet:

```kotlin
sdk.expressCheckout()
```

This presents a pre-built bottom sheet with card fields, validation, and a save card checkbox.
For configuration options (theming, additional fields, name display, year format), see the
[Express Checkout](express-checkout.md) guide.

Or use Hosted Fields for a custom payment form. See the
[Custom Payment Forms](custom-payment-forms.md) guide for catalogue fields, canonical tokenize
keys, and custom validators (`addValidation` / `runCustomValidationBeforeSubmit` on custom Pay buttons).

## 4. Handle the Result

Collect payment results via `paymentResultFlow`:

```kotlin
import com.spreedly.sdk.ui.PaymentResult

lifecycleScope.launch {
    sdk.paymentResultFlow.collect { result ->
        when (result) {
            is PaymentResult.Completed -> {
                val token = result.token
                // Send token to your backend to complete the transaction
            }
            is PaymentResult.Failed -> {
                val error = result.getDescription()
                // Show error to user
            }
            is PaymentResult.Canceled -> {
                // User dismissed the payment sheet
            }
            PaymentResult.Initial -> { /* Waiting for payment */ }
        }
    }
}
```

## Production Integration Checklist

Use this before shipping to production users. Details live in the linked guides — this section does not repeat install or init steps.

| Item | What to verify | Reference |
|------|----------------|-----------|
| Maven access | GitHub username + PAT with `read:packages` for `checkout-android-maven` | [§ 1. Install](#1-install) above |
| Backend signing | Your server mints **new** signed init params per session / flow | [§ 2. Initialize](#2-initialize-the-sdk) above |
| Secure tokenization | **Enable secure tokenization** is checked in app.spreedly.com for each environment | [Enable secure tokenization (required)](#enable-secure-tokenization-required) above |
| ProGuard / R8 | Keep rules for `com.spreedly.**` and Ktor if you customize rules | [README — ProGuard / R8](../../README.md#proguard--r8) |
| Errors & UX | Handle `PaymentResult.Failed` and validation cases | [Error Handling](error-handling.md) |
| Security | Use SDK fields; add `SecureScreen` on custom payment screens | [Security](security.md) |
| Privacy & telemetry | Understand Datadog and data handling | [Privacy Policy](privacy-policy.md) |
| Minimum SDK | Your `minSdk` is at least **26** | [README — Compatibility](../../README.md#compatibility) |

## Next Steps

- **[Error Handling](error-handling.md)** -- Handle all error scenarios
- **[Recaching](recaching.md)** -- Update CVV for saved cards
- **[Offsite Payments](offsite-payments.md)** -- PayPal, Pix, Boleto via Chrome Custom Tabs
- **[Stripe APM](stripe-apm.md)** -- iDEAL, Bancontact, EPS, P24, SEPA
- **[Braintree APM](braintree-apm.md)** -- PayPal and Venmo via Braintree
- **[ACH Bank Account](ach-bank-account.md)** -- Tokenize bank accounts via ACH
- **[3DS Authentication](3ds-global.md)** -- Add 3D Secure to your flow
- **[Theme & Styling](theme-and-styling.md)** -- Customize the SDK's appearance

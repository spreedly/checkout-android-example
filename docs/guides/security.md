# Security

The Spreedly Android SDK is designed to handle sensitive payment data safely.
It provides multiple layers of protection -- screenshot prevention, in-memory
field encryption, clipboard blocking, automatic CVV expiry, and log
sanitization -- to **minimize** cardholder data exposure in merchant code.
Sensitive values still exist transiently on SDK-managed paths (validation,
tokenization, and residual public crypto helpers documented below); follow
this guide and [error-handling.md](error-handling.md) for safe integration.

## Screenshot and Screen Recording Prevention

The SDK sets `FLAG_SECURE` on the host window whenever payment UI is visible.
This prevents secure window content from appearing in screenshots and on
non-secure displays (for example external monitors without secure output).

Ownership is reference-counted per window: overlapping secure surfaces (for
example a payment sheet under a 3-D Secure challenge) keep the flag until the
last Spreedly owner leaves. If the host app already had `FLAG_SECURE` set,
Spreedly leaves it set after release. The rest of your app is otherwise
unaffected.

Do not set or clear `FLAG_SECURE` yourself on a window while a Spreedly secure
surface is active on that window. Spreedly restores the flag state from the
first Spreedly acquire; concurrent merchant changes can race with that restore.

### Built-in coverage

`SecureScreen()` is called internally by:

- `SpreedlyPaymentBottomSheet`
- `PaymentSheet`
- `SpreedlyBankAccountBottomSheet` / `BankAccountSheet`
- `SpreedlyRecacheUI`
- `ThreeDSChallengeBottomSheet` / `ThreeDSChallengeSheet`
- `HostedFieldsJavaHelper`
- `ClickToPaySavedCardsDetector` (held for the detector mount duration)
- The transparent host that opens Google's payment sheet (`checkout-googlepay`), which sets `FLAG_SECURE` itself

No extra work is needed if you use these components.

### Custom screens

If you build your own payment UI, apply one of the two public APIs from
`com.spreedly.security`:

```kotlin
// Option 1: Side-effect composable (call anywhere in the composition)
@Composable
fun MyPaymentScreen() {
    SecureScreen()

    Column {
        CreditCardField()
        CVVField()
    }
}

// Option 2: Modifier (attach to any composable)
@Composable
fun MyPaymentScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .secureScreen()
    ) {
        CreditCardField()
        CVVField()
    }
}
```

### Limitations

`FLAG_SECURE` is not a guarantee on every device or capture path. Protection against
screen recording, screen sharing, overlays, rooted devices, and OEM-specific capture
mechanisms can vary by Android version, device, and capture mechanism.

For additional protection, consider server-side checks via Play Integrity
App Access Risk.

## Field Encryption

Card numbers, CVV, and bank account numbers (**CARD**, **CVV**, and **ACCOUNT_NUMBER**)
are encrypted in memory using **AES-128-GCM** (via `SpreedlyEncryption`). Encryption uses
a **per-process** lifetime key: each app process generates a random **128-bit** key with
`SecureRandom` (one `keyBytes` for the `SpreedlyEncryption` object, not per SDK instance);
the key lives only in process memory and is never persisted. `SpreedlyEncryption.KEY` is a
sentinel string (not key material) used to select that process key.

Encryption is applied automatically through the `Encryptor` interface:

- `DefaultEncryptor.encryptValue()` encrypts **CARD, CVV, and ACCOUNT_NUMBER** field types on
  every keystroke.
- `DefaultEncryptor.decryptValue()` decrypts only when the SDK itself needs
  the plaintext (validation, scheme detection, API submission).
- All other field types (name, expiry, ZIP) pass through unencrypted.

**ZIP/postal-code input is intentionally unfiltered** (Checkout Web SDK parity — see
[Custom payment forms](custom-payment-forms.md#character-limits-formfieldcharlimits)):
`StandardZipCodeValidator` accepts any Unicode value subject only to required-ness and length —
including whitespace/control characters (tab, newline, CR), zero-width and bidirectional-formatting
characters, and combining-mark sequences, not only visibly-rendered ones. This is not itself a
vulnerability in this SDK layer, but merchants placing ZIP values into logs, HTTP headers, CSV
exports, or terminal output should apply context-appropriate encoding/sanitization at that
boundary — the same way any other untrusted user-supplied string would be handled.

`@RestrictTo(LIBRARY_GROUP)` and `@Deprecated` on the encryption surfaces are
**lint-only** — symbols remain in the published ABI. Public `decryptAES` / `KEY`
still accept CHD for SDK field ciphertext; this release improves entropy and
fail-closed decrypt behavior. It is **not** an egress reduction for every API
capability (`getDisplayValue`, public `decryptAES`, and residual FieldUtils paths).

## PCI Compliance Controls

### Clipboard blocking

Copy and cut are disabled on card number and CVV fields. Paste is allowed
on card number fields but blocked on CVV. The SDK uses a paste-only text
toolbar for card fields and an empty toolbar for CVV, controlled via
`disableClipboard` and `allowPaste` on `AppTextField`.

### Sensitive field auto-clear

When the app moves to the background, a timer starts. If the app stays
backgrounded for **3 minutes**, the following fields are automatically cleared:

- **CVV** -- via `SPLTextFieldSensitiveAutoClearEffect` and recache bottom sheet/dialog
- **Account Number** (ACH) -- via `SPLTextFieldSensitiveAutoClearEffect`

Routing numbers are not auto-cleared because they are semi-public bank identifiers.

### Custom additional-field validators

This path is **PCI-conscious**: validators receive a PCI-stripped `fields` snapshot, blur
errors are sanitized, and tokenize egress stays generic. That is not a claim of PCI SSC
Secure Software assessment or merchant PCI compliance — confirm scope with your QSA/acquirer.

Merchants can register cross-field rules on the **29 allowlisted wire keys** (excludes PAN,
CVV/CVC, expiry, and ACH bank fields; includes cardholder name) with `Spreedly.addValidation` /
`removeValidation`. See [Custom payment forms — Custom additional-field validators](custom-payment-forms.md#custom-additional-field-validators) for integration samples.

**Threading contract:** Call `addValidation` / `removeValidation`, hosted blur, and
`runCustomValidationBeforeSubmit` on the **main thread** (those APIs are annotated `@MainThread`).
Validators execute **synchronously on the thread that invokes validation**. Hosted blur runs
them on the main thread. `CheckoutButton` calls `createCreditCard` from its main-thread
coroutine, so that path runs them on the main thread too — it does not run a separate preflight.
A direct `createCreditCard` / `createPaymentMethod` follows the **caller coroutine context**
(for example IO if the merchant wrapped tokenize in `withContext(Dispatchers.IO)`). Keep
callbacks **fast, non-blocking, and thread-safe** — do not assume a UI thread during direct
tokenize.

#### Tokenize egress (merchant messages never leak)

Merchant `CustomValidationResult.errorMessage` **never** appears on tokenize `Failed`, headless
`Result.Error`, logs, or telemetry. Inline blur and submit preflight UI may still show a
**sanitized** merchant message.

| Surface | Merchant `CustomValidationResult.errorMessage` | Notes |
|---------|--------------------------------------------------|-------|
| Hosted blur field UI | May show **sanitized** message (length-capped) | Via `LogSanitizer.sanitizeStoredErrorString` |
| Submit preflight inline UI | May show **sanitized** message on mounted `SPLTextField` | Cached from `runCustomValidationBeforeSubmit`; not tokenize egress |
| `PaymentResult.Failed` on tokenize | **Never** — generic SDK message only | `originalError = null`; message is `Payment form validation failed` |
| `createPaymentMethod` / `Result.Error` | **Never** on API error detail or nested validation errors | Same generic top-level message |
| Logs / Datadog events | **Never** — field name + reason only | `validation.custom_validator_failed` / `_error`; reasons `threw`, `malformed`, `fields_oversized` |
| `PaymentProcessingResult.ValidationFailed` | Built-in union and custom-validator fail | Custom fail blocks tokenize before API call; `invalidFields` may be empty when only custom validation failed |

Do not log or display tokenize failures using raw validator return values.

#### Forbidden registration keys

Registration is a **no-op** (sanitized warn, never throws) for:

- PAN (cardholder data): `number`
- Sensitive authentication data: `verification_value` / `cvv`, and separator variants
- Expiry (cardholder data): `month`, `year`, `expiry`
- ACH: bank / routing / account keys
- Unknown names or names longer than **64** characters

Only the **29** non-bank `AdditionalField` snake_case keys are accepted (billing, shipping, canonical address/phone keys). See the allowlist in [custom-payment-forms.md](custom-payment-forms.md#custom-additional-field-validators).

#### `fields` map passed to validators (`stripPciOwnedKeys`)

At invoke time the SDK builds a merged allowlisted map, then **strips PCI-owned keys**
(`number`, `verification_value`, `month`, `year`, expiry aliases, ACH keys) before calling
your validator. The callback receives a **read-only snapshot** (`Collections.unmodifiableMap`)
so one validator cannot mutate cross-field values seen by later validators in the same pass.
Merchants never receive PAN, CVV, or expiry values in the `fields` snapshot even if they
were present in internal merge state. The current field **value** is still passed as the
first callback argument for the registered key.

#### Fail-closed behavior

Custom validation **blocks tokenize** when a validator returns `isValid = false`, throws,
returns a malformed result, or when the merged fields map exceeds size caps (**64** keys /
**32 768** UTF-16 code units). Tokenize does not fail-open on merchant errors (unlike web).

#### Sticky blur failure latch

When blur or submit preflight fails, the SDK sets a **per-wire-key sticky latch** so
`hasValidationError` / `areAllFieldsValid` and hosted `onValidationChange(false)` gate Pay
**without re-invoking** merchant validators on every poll. The latch clears on Pass,
`removeValidation`, form reset, and when the same mounted field value changes (SDK-internal).
For cross-field dependency edits, call **`runCustomValidationBeforeSubmit`** on Pay — do not
require merchants to clear sticky state manually.
Sticky state lives in the `Spreedly` instance process memory only (not restored after process
death).

#### Mounted catalogue in validator `fields` map

For card tokenize, owned keys are `formFields ∪` mounted catalogue field types. Hosted /
sheet state wins over conflicting `additionalFields` for those keys. Custom validators at
submit preflight and tokenize receive the same merged map (see
[Custom payment forms](custom-payment-forms.md#custom-additional-field-validators)).

#### Pay-path evaluation count

`CheckoutButton` calls `createCreditCard` directly — it does **not** call
`runCustomValidationBeforeSubmit` first. Custom validators run once, inside `createCreditCard`'s
tokenize tier; a failure there returns `PaymentProcessingResult.ValidationFailed` before any
network call. `runCustomValidationBeforeSubmit` is for custom Pay controls that want inline
blur errors refreshed before calling tokenize themselves — calling it ahead of `createCreditCard`
means validators run twice (preflight + tokenize fail-closed gate). Keep validators cheap; do not
rely on side effects that must run exactly once per click. Details:
[Custom payment forms — Pay-path evaluation](custom-payment-forms.md#custom-additional-field-validators).

#### Registry lifetime

Custom validator registrations and sticky blur latches are **per `Spreedly` instance** in
process memory. They survive `init()` on the same instance but not process death; re-register
after recreating the SDK.

### Card scheme-only storage

`CardNumberContext` stores only the detected card scheme (e.g. Visa, Amex) --
never the full PAN. Downstream components like `CardSchemeAwareCvvValidator`
read the scheme without ever seeing the card number.

### No local persistence

The SDK does not write card data to disk, SharedPreferences, or any local
database. Sensitive fields are encrypted in `PaymentSheetState` while the form is active; validation and tokenization briefly handle decrypted values in process memory before transmission to the Spreedly API over HTTPS.

## Log Sanitization

The SDK sanitizes log tags, messages, and throwables in `LoggerManager` before
any `SpreedlyLogger` implementation runs on the standard log APIs
(`verbose` / `debug` / `info` / `warn` / `error`) — including custom loggers
installed via `LoggerManager.setLogger(...)`. Structured events via
`LoggerManager.emitEvent` sanitize string attributes before Datadog and before
the base-logger copy (that path does not go through the log-API facade).
Implementations must not expect raw card data, CVV, or the original exception
instance. `LoggerManager.logger` is the log-API facade; it is not the same
instance passed to `setLogger`.

Built-in sanitization covers:

| Pattern | Action |
|---------|--------|
| ISO 7812 card numbers / PAN-like digit runs of **12 or more** digits, including contiguous runs and digits separated by any number of spaces, hyphens, dots, or underscores (covers double-/triple-/wide-spaced formatting, glued-after-letter forms such as `cardNumber4111…`, and 20+ digit embeddings). Candidates are detected in a single linear pass with no per-candidate character cap. 12-digit dotted IPv4 addresses and long numeric IDs may over-redact | Replaced with `[REDACTED]` |
| Labeled CVV / CVC / CVN / CAV2 / CSC / security code / verification value (JSON `"cvv":"123"`, escaped-JSON `\"cvv\":\"123\"`, prose `cvv: 123` or `security code: 123`, `cvv -> 123`, `CVC-123`, `CVV#123`, `cvv123`; unlabeled 3–4 digits are not redacted) | Replaced with `[REDACTED]` |
| Labeled API keys, tokens, secrets, passwords and passcodes (8+ characters, for example `api_key: …`, `api key -> …`, `token#…`) | Replaced with `[REDACTED]` |
| Labeled `signature` / `hmac` values (20+ base64 characters) | Replaced with `[REDACTED]` |
| Labeled bank routing numbers (9 digits) and account numbers (4–17 digits), for example `routing number -> 011000015`, `account no. 1234567`, `acct-1234567` | Replaced with `[REDACTED]` |
| Email addresses | Replaced with `[REDACTED]` |
| Payment method / transaction tokens in URL paths | Replaced with `[REDACTED]` |
| Log-forging control characters (`\r`, `\n`, null bytes) | Replaced with a space |

Labels may be written in any case and split by spaces, `_`, `.` or `-` (`security_code`, `securityCode`, `api.key`). Between label and value the sanitizer accepts `:`, `=`, `->`, `=>`, `>`, `#`, `-`, quotes and escaped quotes; text secrets need at least one of these, so a word such as `tokenization` isn't redacted.

`LogSanitizer` scrubs supported PAN/CVV/token/credential/value patterns and URL
tokens. Bare identifier-shaped path components (for example structural mandate
key paths in conversion diagnostics) are **not** automatically scrubbed.

Mandate **values** are do-not-log; request `toString` redacts them as
`mandate=[REDACTED]`. Conversion diagnostics may contain structural mandate key
paths. Click to Pay unexpected local conversion failures publish only a static
public failure message (`Tokenize failed`). The SDK default `sdkScope`
`CoroutineExceptionHandler` logs only the exception class name (no throwable
payload) so custom loggers cannot receive raw source exception content from
that last-resort path.

Additional protections:

- `PaymentMethodRequest.toString()` redacts `nonce`, `signature`, and
  `certificateToken`. The environment key is shown in full.
- `SpreedlyNetworkError.SpreedlyApiErrorDetail.toString()` matches
  `safeDescription()` (`statusCode` and `errorKey` only). It does not
  include `rawErrorBody`, `errorMessage`, or `validationErrors`. Getters
  return values stored after `LogSanitizer.sanitizeStoredErrorString` (pattern
  redaction, trailing separator-optional partial-digit redaction after the 8 KiB cap, log-forge
  control characters → space, then `trim()`), including nested
  `validationErrors` `fieldName` / `errorKey` / `errorMessage`, after an 8 KiB
  length cap. That is not the verbatim HTTP body and is not a guarantee every
  secret shape is removed. Prefer `safeDescription()` for logs; do **not** parse
  `rawErrorBody` / `rawErrorResponse` as wire JSON (over-redaction can break
  JSON, e.g. unlabeled 13-digit timestamps). Do not treat stored strings as a
  source of truth for analytics or retries — use `statusCode` / `errorKey` /
  `safeDescription()` instead.
  `AppNetworkError.API_ERROR.toString()` also matches `safeDescription()`.
  `errorBody` is sanitized the same way at HTTP ingress before storage (every production
  construction site passes it through `sanitizeStoredApiErrorBody`), so direct
  `AppNetworkError` consumers get the same redaction `SpreedlyNetworkError` applies, not a
  raw body. `RequestHandler` uses streaming
  `HttpStatement.execute { }` (not the no-arg overload that buffers the full
  body via `call.save()`), reads at most 8 KiB **bytes** from the HTTP error
  body channel, and cancels the rest; success (2xx) bodies are not capped.
  Cancel stops further channel reads on that path; it is not a socket-level
  cutoff if the engine already buffered data.
- `PaymentResult.Failed.toString()` is log-safe (`errorType`,
  `statusCode`, `apiError`, and `state` when present). It does not include
  `message`, `rawErrorResponse`, `validationErrors`, or `originalError`. Prefer
  `toString()` for logs and `getDescription()` for UI; never log getters
  directly on merchant-constructed failures.
- `ThreeDSChallengeResult.Failed.toString()` is log-safe
  (`errorType` only). It does not include `message` or `originalError`.
- `ApiClientBuilder` sanitizes the `Authorization` header in HTTP logs.
- `DatadogSpreedlyLogger` sends the complete environment key in the
  `environment_key` Datadog attribute. The environment key is a public
  identifier, not a credential.

## Google Pay

The optional `checkout-googlepay` module follows the same rules as the rest of the SDK. Its own controls:

- Google collects the card in its own sheet. The SDK passes Google's encrypted payment payload to Spreedly without
  decrypting it and never sees the shopper's card number, expiry or CVV. The one exception is the debug-only
  `testCardNumber` setting, which is sent to Spreedly for test flows and refused in an app that is not debuggable.
- The host Activity is not exported. The callback service is exported only behind Google's
  `BIND_PAYMENTS_CALLBACK_SERVICE` permission, so only Google Play services can call it.
- The payload is size and depth limited before it is parsed. Within a live checkout, a callback is refused while
  another attempt is still running and after a success is recorded, a callback for a checkout that has ended never
  reaches Spreedly, and no second result is published. After a failed or timed-out attempt a new callback starts a
  new attempt and reaches Spreedly again. The sheet tells the shopper to start again, because the signed set is
  spent, but the SDK does not block that callback. One case is not covered: when the system destroys the sheet
  host with the sheet open and the app process stays alive, a card confirmed in that old sheet after the 30 second
  hold, while a newer checkout is running, is tokenized with that checkout's `metadata` and requested fields. The
  token carries no amount, so match it to your order on your server. See [Limitations](google-pay.md#limitations)
  in the Google Pay guide.
- The payload, the Google Pay token, the metadata and the billing address, delivery address and email are never
  logged, sent in telemetry or kept on disk. A test card number is refused in an app that is not debuggable.

See the [Google Pay guide](google-pay.md) for the limits and the cases the SDK cannot cover.

## Telemetry Security

Structured telemetry events (SDK init, payment creation, 3DS flows, API
latency, etc.) are sent to Datadog for observability. These events never
contain PCI-sensitive data:

- Card numbers, CVV values, cardholder names, and billing addresses are
  never included in any telemetry event attribute.
- URL paths logged in API request events are sanitized: payment method
  tokens and transaction tokens in path segments are replaced with
  `[REDACTED]` before emission.
- Log messages and string event attribute values pass through
  `LogSanitizer` before being sent to Datadog. The device system
  attributes (`carrier`, `region`, `os_version` and similar) and
  `environment_key` are sent as collected.
- Numeric and boolean attributes (durations, success flags) are sent as
  typed values for Datadog facet queries.
- The environment key is sent in full as the `environment_key` attribute so
  logs can be attributed to a merchant environment.

Merchants can call `sdk.setDatadogLogLevel(LogLevel.NONE)` after `init` to stop
further Datadog logging, or set a higher threshold (e.g. `LogLevel.ERROR`) to
reduce volume. Events emitted during `init` are sent before that call, and
batches already queued by the Datadog SDK may still upload. The first `init`
on any new SDK instance that passes `context` starts Datadog again at the
default level for every SDK instance in the app, replacing a level you set
earlier through any instance (a later `init` on an instance that already
started Datadog leaves it alone), so set the level after that first `init`
when you create a new instance per flow. To keep Datadog telemetry off, omit `context` from `SpreedlySDKInitOptions` on every
`init`; Global 3DS (Forter) also needs `context`, so it is not available in
that setup.

## Network Security

- All API calls use HTTPS via the Ktor CIO engine.
- The SDK targets `core.spreedly.com` by default.
- `Spreedly.createWithCustomNetwork()` defaults to `URLProtocol.HTTPS` and is the primary way to
  change the protocol or host. It technically accepts `URLProtocol.HTTP`, intended only for
  advanced/local test infrastructure (e.g. a local mock server) — never use `HTTP` against a real
  backend, since cardholder data and other sensitive fields would then transit unencrypted.
  `createWithCustomDependencies()` and `createWithCustomRequestHandler()` can also change the
  protocol or host, since the caller supplies the underlying `SpreedlyApiService` /
  `RequestHandler` directly — the same HTTPS-only guidance applies to those call sites.

### ProGuard / R8

The SDK ships with consumer ProGuard rules. If you use custom rules and
encounter issues, add:

```proguard
-keep class com.spreedly.** { *; }
-keepclassmembers class com.spreedly.** { *; }
-keep class io.ktor.** { *; }
```

## Best Practices for Integrators

1. **Use SDK-managed input fields.** Never build custom card number or CVV
   fields. The SDK's hosted fields and payment sheet handle encryption,
   clipboard blocking, and auto-clear automatically.

2. **Apply `SecureScreen` on custom payment screens.** If you are not using
   `PaymentSheet` or `SpreedlyRecacheUI`, call `SecureScreen()` or use
   `Modifier.secureScreen()` to enable screenshot protection.

3. **Never log sensitive values.**

   ```kotlin
   // Good -- log only a truncated identifier
   Log.d("Payment", "Processing token ending in ${token.takeLast(4)}")

   // Bad -- leaks the full token and CVV
   Log.d("Payment", "CVV: $cvv, Token: $fullToken")
   ```

4. **Do not store card data yourself.** Let the SDK tokenize the card and
   store only the Spreedly payment method token on your backend.

5. **Keep the SDK up to date.** Security patches are included in regular
   releases. Check the [Changelog](../CHANGELOG.md) for details.

## Related Documentation

- [Privacy Policy](privacy-policy.md) -- Data collection, processing, and third-party services
- [Getting Started](getting-started.md) -- Installation and first payment
- [Custom Payment Forms](custom-payment-forms.md) -- Building payment UI with hosted fields
- [Error Handling](error-handling.md) -- Tokenize failures and custom-validator tokenize-egress behavior
- [Recaching](recaching.md) -- CVV recaching security details

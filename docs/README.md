# Spreedly Android SDK Documentation

## Integration Guides

| Guide | Description |
|-------|-------------|
| [Getting Started](guides/getting-started.md) | Installation, initialization, first payment |
| [Express Checkout](guides/express-checkout.md) | Pre-built payment bottom sheet with theming, save card, and configuration options |
| [Custom Payment Forms](guides/custom-payment-forms.md) | Build your own payment UI with hosted fields |
| [Theme and Styling](guides/theme-and-styling.md) | Colors, typography, dark mode |
| [Focus Management](guides/focus-management.md) | Field focus control and IME actions |
| [Error Handling](guides/error-handling.md) | Error types, retry logic, user-friendly messages |
| [Security](guides/security.md) | Screenshot protection, field encryption, PCI compliance |
| [Privacy Policy](guides/privacy-policy.md) | Data collection, processing, and third-party sharing |
| [Recaching](guides/recaching.md) | CVV recaching for saved payment methods |
| [ACH Bank Account](guides/ach-bank-account.md) | Tokenize bank accounts with pre-built UI, custom layout, or headless flow |
| [Offsite Payments](guides/offsite-payments.md) | PayPal, Pix, Boleto via Chrome Custom Tabs |
| [Click to Pay](guides/click-to-pay.md) | Mastercard Click to Pay / Unified Checkout via WebView |
| [Google Pay](guides/google-pay.md) | Google Pay with Google's Pay button, tokenized in the sheet: one-time and recurring payments |
| [Stripe APM](guides/stripe-apm.md) | iDEAL, Bancontact, EPS, P24, SEPA via Stripe |
| [Stripe Radar](guides/stripe-radar.md) | Device fingerprinting for fraud detection via Stripe Radar |
| [Braintree APM](guides/braintree-apm.md) | PayPal and Venmo via Braintree |
| [3DS Global](guides/3ds-global.md) | Forter-based 3D Secure authentication (`checkout-threeds`) |
| [3DS Gateway-Specific](guides/3ds-gateway-specific.md) | Gateway-managed 3DS via Chrome Custom Tabs (`checkout-threeds`) |
| [Testing Guide](guides/testing-guide.md) | Test cards, environment setup, flow-by-flow testing procedures |
| [Troubleshooting](guides/troubleshooting.md) | Symptom-based troubleshooting across all payment flows |

## Migration

| Guide | Description |
|-------|-------------|
| [From Legacy SDK / WebView](guides/migration/from-legacy.md) | Migrate from old `mobile-sdk-android` or WebView-based iFrame/Express to the Checkout SDK |
| [0.12.0 Migration](guides/migration/0.12.0.md) | Breaking changes upgrading from 0.11.x to 0.12.0 |
| [0.11.0 Migration](guides/migration/0.11.0.md) | Breaking changes upgrading from 0.10.4 to 0.11.0 |

## Other

- [Changelog](CHANGELOG.md)
- [Root README](../README.md)

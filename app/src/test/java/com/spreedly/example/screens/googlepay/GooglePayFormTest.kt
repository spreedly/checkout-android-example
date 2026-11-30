package com.spreedly.example.screens.googlepay

import com.spreedly.example.screens.common.Product
import com.spreedly.googlepay.GooglePayAuthMethod
import com.spreedly.googlepay.GooglePayCardNetwork
import com.spreedly.googlepay.GooglePayCardOptions
import com.spreedly.googlepay.GooglePayCheckoutOption
import com.spreedly.googlepay.GooglePayEnvironment
import com.spreedly.googlepay.GooglePayPriceStatus
import com.spreedly.googlepay.ui.GooglePayButtonStyle
import com.spreedly.googlepay.ui.GooglePayButtonTheme
import com.spreedly.googlepay.ui.GooglePayButtonType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class GooglePayFormTest {
    @Test
    fun `should start with every required field empty and report each as an issue`() {
        // When
        val issues = GooglePayForm().issues()

        // Then
        assertEquals(setOf("totalPrice", "currencyCode"), issues.keys)
    }

    @Test
    fun `should always send the fixed sample merchant name`() {
        assertEquals("Spreedly Demo", GooglePayForm().toConfig().merchantName)
        assertEquals("Spreedly Demo", GooglePayForm.SAMPLE.toConfig().merchantName)
    }

    @Test
    fun `should have no issues for the sample values of every payment type`() {
        // Given the sample dates are built from the same clock the validator reads, so the test does not age
        val now = Instant.now()

        // Then
        GooglePayPaymentType.entries.forEach { type ->
            assertEquals("sample for $type", emptySet<String>(), GooglePayForm.sampleFor(type, now).issues().keys)
        }
    }

    @Test
    fun `should report the plan label as missing after switching to recurring without sample values`() {
        // When
        val issues = GooglePayForm().withPaymentType(GooglePayPaymentType.RECURRING).issues()

        // Then
        assertEquals(
            setOf("totalPrice", "currencyCode", "countryCode", "merchantInitiated.label"),
            issues.keys,
        )
    }

    @Test
    fun `should still need the plan label after picking a product on the recurring type`() {
        // When
        val form = GooglePayForm().withPaymentType(GooglePayPaymentType.RECURRING).withProduct(products.first())

        // Then
        assertEquals(setOf("merchantInitiated.label"), form.issues().keys)
    }

    @Test
    fun `should start in the test environment`() {
        assertEquals(GooglePayEnvironment.TEST, GooglePayForm().environment)
    }

    @Test
    fun `should have no issues once the sample values are filled in`() {
        assertTrue(GooglePayForm.SAMPLE.issues().isEmpty())
    }

    @Test
    fun `should turn blank optional text into an unset country`() {
        // When
        val config = GooglePayForm.SAMPLE.copy(countryCode = "  ").toConfig()

        // Then
        assertNull(config.transaction.countryCode)
    }

    @Test
    fun `should carry the typed values into the config`() {
        // When
        val config = GooglePayForm.SAMPLE.copy(environment = GooglePayEnvironment.PRODUCTION).toConfig()

        // Then
        assertEquals(GooglePayEnvironment.PRODUCTION, config.environment)
        assertEquals(GooglePayForm.MERCHANT_NAME, config.merchantName)
        assertEquals("10.00", config.transaction.totalPrice)
        assertEquals("USD", config.transaction.currencyCode)
        assertEquals("US", config.transaction.countryCode)
    }

    @Test
    fun `should report a malformed price and country with the sdk's own messages`() {
        // When
        val issues = GooglePayForm.SAMPLE.copy(totalPrice = "10,5", countryCode = "xx").issues()

        // Then
        assertEquals(setOf("totalPrice", "countryCode"), issues.keys)
        assertTrue(issues["totalPrice"]!!.startsWith("totalPrice"))
    }

    @Test
    fun `should report the price status when a recurring plan is not final`() {
        // Given
        val form = GooglePayForm.sampleFor(GooglePayPaymentType.RECURRING, Instant.now())
            .copy(priceStatus = GooglePayPriceStatus.ESTIMATED)

        // When
        val issues = form.issues()

        // Then
        assertEquals(setOf("totalPriceStatus"), issues.keys)
        assertEquals("totalPriceStatus must be FINAL together with merchantInitiated", issues["totalPriceStatus"])
    }

    @Test
    fun `should keep only the first message per field`() {
        // Given: a metadata row with a too long key and a too long value breaks two rules on one field
        val form = GooglePayForm.SAMPLE.copy(
            metadata = listOf(GooglePayMetadataRow(key = "k".repeat(51), value = "v".repeat(501))),
        )

        // When
        val issues = form.issues()

        // Then
        assertEquals(setOf("metadata"), issues.keys)
        assertTrue(issues["metadata"]!!.startsWith("metadata keys"))
    }

    @Test
    fun `should start card options at the sdk defaults`() {
        // When
        val card = GooglePayForm.SAMPLE.toConfig().card

        // Then
        assertEquals(GooglePayCardOptions(), card)
    }

    @Test
    fun `should map tri state card restrictions`() {
        // When
        val card = GooglePayForm.SAMPLE.copy(
            prepaid = GooglePayTriState.REFUSE,
            credit = GooglePayTriState.ALLOW,
        ).toConfig().card

        // Then
        assertEquals(false, card.allowPrepaidCards)
        assertEquals(true, card.allowCreditCards)
        assertNull(GooglePayForm.SAMPLE.toConfig().card.allowPrepaidCards)
    }

    @Test
    fun `should place issuer countries on the allow or block list by mode`() {
        // Given
        val base = GooglePayForm.SAMPLE.copy(issuerCountryCodes = "US, GB DE")

        // Then
        assertNull(base.toConfig().card.allowedIssuerCountryCodes)
        assertEquals(
            listOf("US", "GB", "DE"),
            base.copy(issuerMode = GooglePayIssuerMode.ALLOW).toConfig().card.allowedIssuerCountryCodes,
        )
        assertEquals(
            listOf("US", "GB", "DE"),
            base.copy(issuerMode = GooglePayIssuerMode.BLOCK).toConfig().card.blockedIssuerCountryCodes,
        )
        assertNull(base.copy(issuerMode = GooglePayIssuerMode.BLOCK).toConfig().card.allowedIssuerCountryCodes)
    }

    @Test
    fun `should report an issuer mode with no country codes`() {
        // When
        val issues = GooglePayForm.SAMPLE.copy(issuerMode = GooglePayIssuerMode.ALLOW).issues()

        // Then
        assertEquals(setOf("issuerCountryCodes"), issues.keys)
    }

    @Test
    fun `should report an empty auth method or network selection`() {
        // When
        val issues = GooglePayForm.SAMPLE.copy(authMethods = emptySet(), networks = emptySet()).issues()

        // Then
        assertEquals(setOf("allowedAuthMethods", "allowedCardNetworks"), issues.keys)
    }

    @Test
    fun `should keep the selected auth methods and networks in the sdk's order`() {
        // When
        val card = GooglePayForm.SAMPLE.copy(
            authMethods = setOf(GooglePayAuthMethod.CRYPTOGRAM_3DS),
            networks = setOf(GooglePayCardNetwork.VISA, GooglePayCardNetwork.AMEX),
        ).toConfig().card

        // Then
        assertEquals(listOf(GooglePayAuthMethod.CRYPTOGRAM_3DS), card.allowedAuthMethods)
        assertEquals(listOf(GooglePayCardNetwork.AMEX, GooglePayCardNetwork.VISA), card.allowedCardNetworks)
    }

    @Test
    fun `should drop metadata rows without a key and keep the rest`() {
        // When
        val config = GooglePayForm.SAMPLE.copy(
            metadata = listOf(GooglePayMetadataRow("order", "42"), GooglePayMetadataRow("", "ignored")),
        ).toConfig()

        // Then
        assertEquals(mapOf("order" to "42"), config.metadata)
    }

    @Test
    fun `should allow a test card number only in production`() {
        // Given
        val withCard = GooglePayForm.SAMPLE.copy(testCardNumber = "4111111111111111")

        // Then
        assertEquals(setOf("testCardNumber"), withCard.issues(debuggableBuild = true).keys)
        assertTrue(
            withCard.copy(environment = GooglePayEnvironment.PRODUCTION).issues(debuggableBuild = true).isEmpty(),
        )
        assertNull(GooglePayForm.SAMPLE.toConfig().testCardNumber)
    }

    @Test
    fun `should require a test card number in production in a debuggable build`() {
        // Given PRODUCTION without a test card, so a real Google Pay card would reach the sandbox gateway
        val production = GooglePayForm.SAMPLE.copy(environment = GooglePayEnvironment.PRODUCTION)

        // Then a debuggable build reports the missing test card, whatever build type the unit test runs under
        assertEquals(GooglePayForm.TEST_CARD_REQUIRED, production.issues(debuggableBuild = true)["testCardNumber"])
        assertEquals(setOf("testCardNumber"), production.issues(debuggableBuild = true).keys)
    }

    @Test
    fun `should refuse production in a release build, where no test card can be sent`() {
        // Given PRODUCTION, which would send a real Google Pay card to the sandbox gateway
        val production = GooglePayForm.SAMPLE.copy(environment = GooglePayEnvironment.PRODUCTION)

        // Then a release build reports it on the environment, with or without a test card number typed in
        assertEquals(GooglePayForm.PRODUCTION_NEEDS_DEBUG_BUILD, production.issues(debuggableBuild = false)["environment"])
        assertEquals(
            GooglePayForm.PRODUCTION_NEEDS_DEBUG_BUILD,
            production.copy(testCardNumber = "4111111111111111").issues(debuggableBuild = false)["environment"],
        )
        assertNull(production.issues(debuggableBuild = false)["testCardNumber"])
    }

    @Test
    fun `should leave the test environment alone in a release build`() {
        assertTrue(GooglePayForm.SAMPLE.issues(debuggableBuild = false).isEmpty())
    }

    @Test
    fun `should not require a test card number with a test card or in the test environment`() {
        // Given
        val production = GooglePayForm.SAMPLE.copy(environment = GooglePayEnvironment.PRODUCTION)

        // Then
        assertTrue(production.copy(testCardNumber = "4111111111111111").issues(debuggableBuild = true).isEmpty())
        assertTrue(GooglePayForm.SAMPLE.issues(debuggableBuild = true).isEmpty())
    }

    @Test
    fun `should report immediate purchase with an estimated price`() {
        // When
        val issues = GooglePayForm.SAMPLE.copy(
            priceStatus = GooglePayPriceStatus.ESTIMATED,
            checkoutOption = GooglePayCheckoutOption.COMPLETE_IMMEDIATE_PURCHASE,
        ).issues()

        // Then
        assertEquals(setOf("checkoutOption"), issues.keys)
    }

    @Test
    fun `should build the button style from the controls`() {
        // Given
        val form = GooglePayForm(
            buttonTheme = GooglePayButtonTheme.LIGHT,
            buttonType = GooglePayButtonType.PAY,
            buttonRadiusDp = " 12 ",
        )

        // Then
        assertEquals(GooglePayButtonStyle(GooglePayButtonTheme.LIGHT, GooglePayButtonType.PAY, 12), form.buttonStyle())
        assertNull(GooglePayForm(buttonRadiusDp = "abc").buttonStyle().cornerRadiusDp)
        assertEquals(GooglePayButtonStyle(), GooglePayForm().buttonStyle())
    }

    @Test
    fun `should report a negative corner radius instead of building the button style`() {
        // Given
        val negative = GooglePayForm(buttonRadiusDp = " -4 ")

        // Then
        assertEquals("Corner radius must be 0 or more", negative.buttonRadiusError())
        assertNull(negative.buttonStyle().cornerRadiusDp)
        assertNull(GooglePayForm(buttonRadiusDp = "0").buttonRadiusError())
        assertNull(GooglePayForm(buttonRadiusDp = "  ").buttonRadiusError())
        assertEquals("Corner radius must be a whole number", GooglePayForm(buttonRadiusDp = "abc").buttonRadiusError())
        assertEquals(
            "Corner radius must be a whole number",
            GooglePayForm(buttonRadiusDp = "99999999999").buttonRadiusError(),
        )
        assertEquals(0, GooglePayForm(buttonRadiusDp = "0").buttonStyle().cornerRadiusDp)
    }

    @Test
    fun `should upper-case and trim the currency when it is normalized`() {
        // Given
        val typed = GooglePayForm(currencyCode = " usd ")

        // When
        val normalized = typed.withNormalizedCurrency()

        // Then
        assertEquals("USD", normalized.currencyCode)
        assertEquals("EUR", GooglePayForm(currencyCode = "EUR").withNormalizedCurrency().currencyCode)
        assertEquals("", GooglePayForm().withNormalizedCurrency().currencyCode)
    }

    @Test
    fun `should carry the transaction id into the config`() {
        // When
        val config = GooglePayForm.SAMPLE.copy(
            transactionId = "tx-1",
        ).toConfig()

        // Then
        assertEquals("tx-1", config.transaction.transactionId)
    }

    @Test
    fun `should format cents as two decimal prices without rounding errors`() {
        assertEquals("44.00", GooglePayAmount.fromCents(4400))
        assertEquals("0.05", GooglePayAmount.fromCents(5))
        assertEquals("1299.00", GooglePayAmount.fromCents(129900))
        assertEquals("0.99", GooglePayAmount.fromCents(99))
    }

    @Test
    fun `should set price currency and country when a product is picked`() {
        // When
        val form = GooglePayForm().withProduct(products.first())

        // Then
        assertEquals("44.00", form.totalPrice)
        assertEquals("USD", form.currencyCode)
        assertEquals("US", form.countryCode)
        assertTrue(form.issues().isEmpty())
    }

    @Test
    fun `should keep the other fields when a product is picked`() {
        // Given
        val before = GooglePayForm(environment = GooglePayEnvironment.PRODUCTION)

        // When
        val after = before.withProduct(products[1])

        // Then
        assertEquals(GooglePayEnvironment.PRODUCTION, after.environment)
    }

    @Test
    fun `should highlight the product whose values the form holds and clear it on a manual edit`() {
        // Given
        val product = products[2]
        val picked = GooglePayForm().withProduct(product)

        // Then
        assertEquals(product, picked.selectedProduct(products))
        assertNull(picked.copy(totalPrice = "299.01").selectedProduct(products))
        assertNull(picked.copy(countryCode = "GB").selectedProduct(products))
        assertNull(picked.copy(currencyCode = "EUR").selectedProduct(products))
        assertNull(GooglePayForm().selectedProduct(products))
    }

    @Test
    fun `should keep the test card number in PRODUCTION and drop it when leaving PRODUCTION`() {
        // Given
        val production = GooglePayForm.SAMPLE
            .withEnvironment(GooglePayEnvironment.PRODUCTION)
            .copy(testCardNumber = "4111111111111111")

        // When
        val stillProduction = production.withEnvironment(GooglePayEnvironment.PRODUCTION)
        val backToTest = production.withEnvironment(GooglePayEnvironment.TEST)

        // Then
        assertEquals("4111111111111111", stillProduction.testCardNumber)
        assertEquals("", backToTest.testCardNumber)
        assertTrue(backToTest.issues().isEmpty())
        assertNull(backToTest.toConfig().testCardNumber)
    }

    @Test
    fun `should merge additional metadata into checkout config`() {
        // Given user-entered metadata and sample-backend owner tag
        val form =
            GooglePayForm.SAMPLE.copy(
                metadata =
                    listOf(
                        GooglePayMetadataRow("order_id", "42"),
                        GooglePayMetadataRow("sample_app_owner", "stale"),
                    ),
            )

        // When the owner hash is supplied by the sample app
        val config = form.toConfig(mapOf("sample_app_owner" to "owner_hash"))

        // Then both keys are present and the installation owner wins on conflict
        assertEquals("42", config.metadata["order_id"])
        assertEquals("owner_hash", config.metadata["sample_app_owner"])
    }

    private val products = listOf(
        Product("Sunglasses", "Premium UV protection", 4400, "s"),
        Product("Watch", "Swiss precision", 19900, "w"),
        Product("Headphones", "Noise cancelling", 29900, "h"),
    )
}

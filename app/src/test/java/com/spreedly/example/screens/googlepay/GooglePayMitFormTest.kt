package com.spreedly.example.screens.googlepay

import com.spreedly.example.screens.common.Product
import com.spreedly.googlepay.GooglePayBillingAddressFormat
import com.spreedly.googlepay.GooglePayMerchantInitiated
import com.spreedly.googlepay.GooglePayMitPriceStatus
import com.spreedly.googlepay.GooglePayRecurrencePeriod
import com.spreedly.googlepay.GooglePayShippingAddressFormat
import com.spreedly.googlepay.GooglePayShippingAddressOptions
import com.spreedly.googlepay.ui.GooglePayButtonType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class GooglePayMitFormTest {
    private val now = Instant.parse("2026-10-13T12:00:00Z")

    @Test
    fun `should build no merchant initiated terms for a one time payment`() {
        assertNull(GooglePayForm.sampleFor(GooglePayPaymentType.ONE_TIME, now).toConfig().merchantInitiated)
    }

    @Test
    fun `should build valid terms for every type from the sample values`() {
        GooglePayPaymentType.entries.forEach { type ->
            // When: the dates are relative to "now", so the sample stays valid whenever it is built
            val form = GooglePayForm.sampleFor(type, Instant.now())

            // Then
            assertTrue("$type", form.toConfig().validate().isEmpty())
        }
    }

    @Test
    fun `should compute the sample dates from the given instant`() {
        // When
        val recurring = GooglePayForm.sampleFor(GooglePayPaymentType.RECURRING, now).toConfig().merchantInitiated

        // Then
        assertEquals(
            "2026-10-20T12:00:00Z",
            (recurring as GooglePayMerchantInitiated.Recurring).recurrenceItems.single().billingInitialDateTime,
        )
    }

    @Test
    fun `should treat a blank recurrence price as an unknown price`() {
        // Given
        val form = GooglePayForm.sampleFor(GooglePayPaymentType.RECURRING, now).copy(
            mit = GooglePayMitForm(itemLabel = "Usage", itemPrice = "", period = GooglePayRecurrencePeriod.WEEK),
        )

        // When
        val item = (form.toConfig().merchantInitiated as GooglePayMerchantInitiated.Recurring).recurrenceItems.single()

        // Then
        assertNull(item.price)
        assertEquals(GooglePayMitPriceStatus.NOT_CURRENTLY_KNOWN, item.priceStatus)
        assertEquals(GooglePayRecurrencePeriod.WEEK, item.recurrencePeriod)
    }

    @Test
    fun `should pass an unreadable period count on as zero so the SDK reports it`() {
        // Given
        val form = GooglePayForm.sampleFor(GooglePayPaymentType.RECURRING, Instant.now())
            .let { it.copy(mit = it.mit.copy(periodCount = "abc")) }

        // When
        val issues = form.toConfig().validate()

        // Then
        assertEquals(listOf("merchantInitiated.recurrencePeriodCount"), issues.map { it.field })
    }

    @Test
    fun `should suggest the subscribe button for recurring and restore the default otherwise`() {
        // Given
        val oneTime = GooglePayForm()
        val recurring = oneTime.withPaymentType(GooglePayPaymentType.RECURRING)

        // Then
        assertEquals(GooglePayButtonType.SUBSCRIBE, recurring.buttonType)
        assertEquals(GooglePayButtonType.BUY, recurring.withPaymentType(GooglePayPaymentType.ONE_TIME).buttonType)
        val custom = oneTime.copy(buttonType = GooglePayButtonType.DONATE)
        assertEquals(GooglePayButtonType.DONATE, custom.withPaymentType(GooglePayPaymentType.ONE_TIME).buttonType)
    }

    @Test
    fun `should carry the picked product price into the recurring price`() {
        // When
        val form = GooglePayForm().withProduct(Product("Watch", "Swiss", 19900, "w"))

        // Then
        assertEquals("199.00", form.totalPrice)
        assertEquals("199.00", form.mit.itemPrice)
    }

    @Test
    fun `should request billing and assurance only when the switches are on`() {
        // Given
        val off = GooglePayForm.sampleFor(GooglePayPaymentType.ONE_TIME, now).toConfig()
        val on = GooglePayForm.sampleFor(GooglePayPaymentType.ONE_TIME, now)
            .copy(
                requestBillingAddress = true,
                billingFormat = GooglePayBillingAddressFormat.FULL,
                requestAssuranceDetails = true,
            )
            .toConfig()

        // Then
        assertNull(off.billingAddress)
        assertEquals(false, off.assuranceDetailsRequired)
        assertEquals(GooglePayBillingAddressFormat.FULL, on.billingAddress?.format)
        assertEquals(true, on.assuranceDetailsRequired)
    }

    @Test
    fun `should request the delivery address only when its switch is on`() {
        // Given
        val base = GooglePayForm.sampleFor(GooglePayPaymentType.ONE_TIME, now)

        // Then
        assertNull(base.toConfig().shippingAddress)
        assertEquals(
            GooglePayShippingAddressOptions(),
            base.copy(requestShippingAddress = true).toConfig().shippingAddress,
        )
    }

    @Test
    fun `should pass the delivery address format to the config and default to the full format`() {
        // Given
        val base = GooglePayForm.sampleFor(GooglePayPaymentType.ONE_TIME, now).copy(requestShippingAddress = true)

        // Then
        assertEquals(GooglePayShippingAddressFormat.FULL, base.toConfig().shippingAddress?.format)
        assertEquals(
            GooglePayShippingAddressFormat.FULL_ISO3166,
            base.copy(shippingFormat = GooglePayShippingAddressFormat.FULL_ISO3166).toConfig().shippingAddress?.format,
        )
    }

    @Test
    fun `should request the email only when the switch is on`() {
        // Given
        val base = GooglePayForm.sampleFor(GooglePayPaymentType.ONE_TIME, now)

        // Then
        assertEquals(false, base.toConfig().emailRequired)
        assertEquals(true, base.copy(requestEmail = true).toConfig().emailRequired)
    }

    @Test
    fun `should build an introductory period only when one of its fields is filled`() {
        // Given
        val base = GooglePayMitForm.sample(now)

        // When
        val none = base.toMerchantInitiated(GooglePayPaymentType.RECURRING) as GooglePayMerchantInitiated.Recurring
        val set = base.copy(introLabel = "First month", introPrice = "1.00", introEnd = "2099-01-01T00:00:00Z")
            .toMerchantInitiated(GooglePayPaymentType.RECURRING) as GooglePayMerchantInitiated.Recurring

        // Then
        assertNull(none.introductoryPeriod)
        assertEquals("First month", set.introductoryPeriod?.label)
        assertEquals("1.00", set.introductoryPeriod?.totalPrice)
        assertEquals("2099-01-01T00:00:00Z", set.introductoryPeriod?.endDateTime)
    }

    @Test
    fun `should report a half filled introductory period as a form issue`() {
        // Given
        val form = GooglePayForm.sampleFor(GooglePayPaymentType.RECURRING, now)
            .copy(mit = GooglePayMitForm.sample(now).copy(introLabel = "First month"))

        // Then
        assertTrue(form.issues().keys.contains("merchantInitiated.introductoryPeriod"))
    }
}

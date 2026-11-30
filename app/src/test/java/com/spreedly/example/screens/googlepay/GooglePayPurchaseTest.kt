package com.spreedly.example.screens.googlepay

import com.spreedly.example.api.PurchaseApiError
import com.spreedly.example.api.PurchaseResponse
import com.spreedly.example.api.PurchaseTransaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GooglePayPurchaseTest {
    private fun transaction(succeeded: Boolean, state: String?, message: String? = null) =
        PurchaseTransaction(succeeded = succeeded, state = state, token = "tx-token", message = message)

    @Test
    fun `should report a succeeded purchase with its transaction token`() {
        // When
        val state = GooglePayPurchase.interpret(PurchaseResponse(transaction(true, "succeeded")))

        // Then
        assertEquals(GooglePayPurchaseState.Succeeded("tx-token", "succeeded"), state)
    }

    @Test
    fun `should report a pending purchase as needing a 3DS step-up`() {
        // When
        val state = GooglePayPurchase.interpret(PurchaseResponse(transaction(false, "pending")))

        // Then
        assertEquals(GooglePayPurchaseState.Pending("tx-token", "pending"), state)
    }

    @Test
    fun `should report an unsuccessful purchase with the gateway message and token`() {
        // When
        val state = GooglePayPurchase.interpret(
            PurchaseResponse(transaction(false, "gateway_processing_failed", "Declined")),
        )

        // Then
        assertEquals(GooglePayPurchaseState.Failed("Declined", "tx-token"), state)
    }

    @Test
    fun `should use a default message when an unsuccessful purchase has none`() {
        // When
        val state = GooglePayPurchase.interpret(PurchaseResponse(transaction(false, null)))

        // Then
        assertEquals(GooglePayPurchaseState.Failed("Purchase did not succeed", "tx-token"), state)
    }

    @Test
    fun `should report backend errors before looking at the transaction`() {
        // When
        val state = GooglePayPurchase.interpret(
            PurchaseResponse(transaction(true, "succeeded"), listOf(PurchaseApiError(message = "bad request"))),
        )

        // Then
        assertEquals(GooglePayPurchaseState.Failed("bad request"), state)
    }

    @Test
    fun `should report a response without a transaction or errors`() {
        // When
        val state = GooglePayPurchase.interpret(PurchaseResponse(transaction = null))

        // Then
        assertEquals(GooglePayPurchaseState.Failed("Purchase response had no transaction"), state)
    }

    @Test
    fun `should convert valid prices to cents and reject the rest`() {
        assertEquals(1000, GooglePayForm.SAMPLE.amountInCents())
        assertEquals(4400, GooglePayForm.SAMPLE.copy(totalPrice = "44").amountInCents())
        assertEquals(5, GooglePayForm.SAMPLE.copy(totalPrice = "0.05").amountInCents())
        assertEquals(129900, GooglePayForm.SAMPLE.copy(totalPrice = "1299.00").amountInCents())
        listOf("", "10.5", "10,00", "abc", "-1", "99999999999").forEach {
            assertNull("price '$it'", GooglePayForm.SAMPLE.copy(totalPrice = it).amountInCents())
        }
    }
}

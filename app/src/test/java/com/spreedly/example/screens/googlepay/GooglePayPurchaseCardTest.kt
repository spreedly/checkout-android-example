package com.spreedly.example.screens.googlepay

import org.junit.Assert.assertEquals
import org.junit.Test

class GooglePayPurchaseCardTest {
    @Test
    fun `should show a success card only once the purchase succeeded`() {
        // When
        val card = purchaseCardFor(GooglePayPurchaseState.Succeeded("txn", "succeeded"))

        // Then
        assertEquals(PurchaseCard.SUCCESS, card)
    }

    @Test
    fun `should show an error card when the purchase failed`() {
        // When
        val card = purchaseCardFor(GooglePayPurchaseState.Failed("declined"))

        // Then
        assertEquals(PurchaseCard.ERROR, card)
    }

    @Test
    fun `should not look like a success while the purchase has not succeeded`() {
        // Given every state that only means the token exists or the purchase is not finished
        val states = listOf(
            null,
            GooglePayPurchaseState.InProgress,
            GooglePayPurchaseState.NothingDue,
            GooglePayPurchaseState.Pending("txn", "pending"),
        )

        // Then
        states.forEach { assertEquals(it.toString(), PurchaseCard.NEUTRAL, purchaseCardFor(it)) }
    }
}

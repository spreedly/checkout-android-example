package com.spreedly.example.screens.googlepay

import com.spreedly.example.api.PurchaseResponse

/** Where the optional server-side purchase for a Google Pay payment method stands. */
sealed interface GooglePayPurchaseState {
    data object InProgress : GooglePayPurchaseState

    /** The amount due now is zero (a free trial), so there is nothing to charge yet. */
    data object NothingDue : GooglePayPurchaseState

    data class Succeeded(val transactionToken: String, val state: String?) : GooglePayPurchaseState

    /** The gateway needs a 3DS step-up before it can finish; the screen runs the challenge for it. */
    data class Pending(val transactionToken: String, val state: String?) : GooglePayPurchaseState

    data class Failed(val message: String, val transactionToken: String? = null) : GooglePayPurchaseState
}

/** Turns the merchant backend's purchase answer into what the result card shows. */
object GooglePayPurchase {
    private const val PENDING_STATE = "pending"

    fun interpret(response: PurchaseResponse): GooglePayPurchaseState {
        val errors = response.errors?.mapNotNull { it.message }?.filter { it.isNotBlank() }.orEmpty()
        if (errors.isNotEmpty()) return GooglePayPurchaseState.Failed(errors.joinToString(", "))
        val transaction = response.transaction ?: return GooglePayPurchaseState.Failed(
            "Purchase response had no transaction",
        )
        return when {
            transaction.succeeded -> GooglePayPurchaseState.Succeeded(transaction.token, transaction.state)
            transaction.state == PENDING_STATE -> GooglePayPurchaseState.Pending(transaction.token, transaction.state)
            else -> GooglePayPurchaseState.Failed(transaction.message ?: "Purchase did not succeed", transaction.token)
        }
    }
}

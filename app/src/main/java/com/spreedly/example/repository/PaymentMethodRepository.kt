package com.spreedly.example.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.spreedly.example.AuthService
import com.spreedly.example.models.BackendPaymentMethod
import com.spreedly.example.models.SavedPaymentMethod
import com.spreedly.example.samplebackend.SampleAppOwnerSecret
import com.spreedly.example.samplebackend.SampleBackendMode
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Repository for managing saved payment methods in the sample app.
 *
 * On the **Spreedly-hosted sample backend**, saved **credit cards** live **only** on device (no
 * `GET /api/v1/payment_methods`). Retain sends `owner_secret` and fails closed unless
 * `transaction.succeeded == true`. A confirmed retain stays **successful** even when optional local
 * card-cache fields from the response cannot be converted safely (malformed display metadata is not
 * persisted). **Custom** `demoBackendUrl` values sync the card list from the
 * server and use the legacy retain response (`success: true`). Custom-backend sync skips malformed
 * credit-card rows, keeps the last good cache when a list is unusable, and applies successful `GET`
 * results by **committed** refresh generation so a newer failed request does not discard an older
 * successful one (a later successful `GET` still wins over an earlier one). Local saved cards are keyed to the
 * normalized demo backend URL and [BuildConfig.ENVIRONMENT_KEY]; changing either clears stale entries.
 * Legacy installs without a scope marker: the **hosted** sample clears unscoped cards on first read.
 * **Custom** backends hide unscoped entries until the first successful `GET /api/v1/payment_methods`
 * sync so tokens from another URL or environment are not shown after an upgrade. While that sync is
 * pending, local saves and offline mock seeding are ignored so Java recache screens cannot merge
 * hidden legacy cache entries. On custom backends, **Delete** in the demo UI removes a card from the
 * list and records a per-scope suppression so the next list sync does not show it again (there is no
 * sample backend delete API). Custom-backend sync keeps at most [MAX_SAVED_CARDS] **visible** entries
 * after applying the hide list (hidden tokens do not consume display slots). Very large custom GET
 * lists are scanned up to a sample cap while skipping invalid rows; only visible valid cards count
 * toward the 20-card limit. The hide list keeps the latest [MAX_HIDDEN_PAYMENT_METHOD_TOKENS]
 * suppressions in app prefs (older local deletes may reappear after many deletes).
 */
class PaymentMethodRepository(
    private val authService: AuthService,
    private val prefs: SharedPreferences,
    private val ownerSecret: SampleAppOwnerSecret,
    private val hostedSampleBackend: Boolean = SampleBackendMode.usesHostedSampleBackend(),
    private val backendScopeProvider: () -> String = { PaymentMethodStoreScope.currentScope() },
) {
    /** Convenience constructor used from Java callers and ViewModels that only have [Context]. */
    constructor(context: Context) : this(
        authService = AuthService(),
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        ownerSecret = SampleAppOwnerSecret.from(context),
        hostedSampleBackend = SampleBackendMode.usesHostedSampleBackend(),
    )

    private val json =
        Json {
            ignoreUnknownKeys = true
            prettyPrint = true
        }

    companion object {
        internal const val PREFS_NAME = "spreedly_saved_payment_methods"
        private const val KEY_PAYMENT_METHODS = "saved_payment_methods"
        internal const val KEY_BACKEND_SCOPE = "saved_payment_methods_backend_scope"
        internal const val KEY_AWAITING_BACKEND_SYNC = "saved_payment_methods_awaiting_backend_sync"
        internal const val KEY_HIDDEN_PAYMENT_METHOD_TOKENS = "hidden_payment_method_tokens"
        const val MAX_SAVED_CARDS = 20
        internal const val MAX_HIDDEN_PAYMENT_METHOD_TOKENS = 256
        internal const val MAX_BACKEND_LIST_ENTRIES_TO_MAP = 64
        private val localStoreLock = Any()
        private val customBackendRefreshGeneration = AtomicLong(0)
        private val customBackendCommittedGeneration = AtomicLong(0)
    }

    private fun ensureSavedCardsBackendScope() {
        synchronized(localStoreLock) {
            val scope = backendScopeProvider()
            val stored = prefs.getString(KEY_BACKEND_SCOPE, null)
            if (stored == scope) {
                return
            }
            if (stored == null) {
                val editor = prefs.edit().putString(KEY_BACKEND_SCOPE, scope)
                val hasLegacyCards = prefs.getString(KEY_PAYMENT_METHODS, null) != null
                when {
                    hasLegacyCards && hostedSampleBackend -> editor.remove(KEY_PAYMENT_METHODS)
                    hasLegacyCards && !hostedSampleBackend ->
                        editor.putBoolean(KEY_AWAITING_BACKEND_SYNC, true)
                    else -> editor.remove(KEY_AWAITING_BACKEND_SYNC)
                }
                editor.apply()
                return
            }

            val urlPart = PaymentMethodStoreScope.backendUrlPart(scope)
            val storedUrlPart =
                if (stored.contains(PaymentMethodStoreScope.SCOPE_SEPARATOR)) {
                    PaymentMethodStoreScope.backendUrlPart(stored)
                } else {
                    stored
                }
            val urlUnchanged = storedUrlPart == urlPart
            val upgradingUrlOnlyMarker = !stored.contains(PaymentMethodStoreScope.SCOPE_SEPARATOR) && urlUnchanged
            val clearCards =
                when {
                    !urlUnchanged -> true
                    upgradingUrlOnlyMarker -> false
                    stored.contains(PaymentMethodStoreScope.SCOPE_SEPARATOR) && stored != scope -> true
                    else -> false
                }

            val editor = prefs.edit().putString(KEY_BACKEND_SCOPE, scope)
            if (clearCards) {
                editor
                    .remove(KEY_PAYMENT_METHODS)
                    .remove(KEY_AWAITING_BACKEND_SYNC)
                    .remove(KEY_HIDDEN_PAYMENT_METHOD_TOKENS)
            }
            editor.apply()
        }
    }

    private fun awaitingBackendSync(): Boolean =
        !hostedSampleBackend && prefs.getBoolean(KEY_AWAITING_BACKEND_SYNC, false)

    fun getSavedPaymentMethods(): List<SavedPaymentMethod> {
        ensureSavedCardsBackendScope()
        if (awaitingBackendSync()) {
            return emptyList()
        }
        return applyHiddenFilter(readSavedPaymentMethodsUnscoped())
    }

    suspend fun fetchAndSyncPaymentMethods(): kotlin.Result<List<SavedPaymentMethod>> {
        if (hostedSampleBackend) {
            return kotlin.Result.success(getSavedPaymentMethods())
        }
        ensureSavedCardsBackendScope()
        val refreshGeneration = customBackendRefreshGeneration.incrementAndGet()
        return authService.getPaymentMethods().fold(
            onSuccess = { response ->
                val mapped =
                    mapVisibleCreditCardsFromBackend(
                        response.paymentMethods.filter { it.isCreditCard() },
                    )
                if (mapped == null) {
                    Log.d(
                        "PaymentMethodRepository",
                        "Custom backend list contained unusable credit card entries",
                    )
                    return@fold invalidCustomBackendListResult()
                }
                val savedMethods =
                    persistSyncedCustomBackendCards(mapped, refreshGeneration)
                        ?: return@fold kotlin.Result.success(getSavedPaymentMethods())
                kotlin.Result.success(savedMethods)
            },
            onFailure = { error ->
                if (awaitingBackendSync()) {
                    kotlin.Result.failure(error)
                } else {
                    val cached =
                        synchronized(localStoreLock) {
                            ensureSavedCardsBackendScope()
                            applyHiddenFilter(readSavedPaymentMethodsUnscoped())
                                .take(MAX_SAVED_CARDS)
                        }
                    if (cached.isNotEmpty()) {
                        kotlin.Result.success(cached)
                    } else {
                        kotlin.Result.failure(error)
                    }
                }
            },
        )
    }

    fun savePaymentMethod(paymentMethod: SavedPaymentMethod) {
        synchronized(localStoreLock) {
            ensureSavedCardsBackendScope()
            if (awaitingBackendSync()) {
                return
            }
            val currentMethods = readSavedPaymentMethodsUnscoped().toMutableList()

            val existingIndex = currentMethods.indexOfFirst { it.token == paymentMethod.token }
            if (existingIndex >= 0) {
                currentMethods[existingIndex] = paymentMethod
            } else {
                currentMethods.add(0, paymentMethod)
            }

            val capped = currentMethods.distinctBy { it.token }.take(MAX_SAVED_CARDS)
            val jsonString = json.encodeToString(capped)
            prefs.edit()
                .putString(KEY_PAYMENT_METHODS, jsonString)
                .putBoolean(KEY_AWAITING_BACKEND_SYNC, false)
                .apply()
        }
    }

    suspend fun retainPaymentMethod(paymentMethodToken: String): kotlin.Result<Boolean> =
        if (hostedSampleBackend) {
            retainPaymentMethodOnHostedSample(paymentMethodToken)
        } else {
            retainPaymentMethodOnCustomBackend(paymentMethodToken)
        }

    private suspend fun retainPaymentMethodOnHostedSample(paymentMethodToken: String): kotlin.Result<Boolean> {
        val secret = ownerSecret.ownerSecret()
        return authService.retainPaymentMethod(paymentMethodToken, secret).mapCatching { response ->
            val transaction =
                response.transaction
                    ?: throw IllegalStateException("Retain response did not include a transaction")
            if (transaction.succeeded != true) {
                throw IllegalStateException("Retain transaction did not succeed")
            }
            val backendPm =
                transaction.paymentMethod
                    ?: throw IllegalStateException("Retain response did not include a payment method")
            if (backendPm.isCreditCard()) {
                try {
                    savePaymentMethod(backendPm.toSavedPaymentMethod())
                } catch (e: Exception) {
                    Log.d(
                        "PaymentMethodRepository",
                        "Hosted retain succeeded but card was not cached: ${e::class.simpleName}",
                    )
                }
            }
            true
        }
    }

    private suspend fun retainPaymentMethodOnCustomBackend(paymentMethodToken: String): kotlin.Result<Boolean> =
        authService.retainPaymentMethodLegacy(paymentMethodToken).mapCatching { response ->
            check(response.success) { "The backend did not retain the payment method" }
            true
        }

    private fun readHiddenTokens(): Set<String> = readHiddenTokenList().toSet()

    private fun readHiddenTokenList(): List<String> {
        if (hostedSampleBackend) {
            return emptyList()
        }
        val raw = prefs.getString(KEY_HIDDEN_PAYMENT_METHOD_TOKENS, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<String>>(raw)
        } catch (_: Exception) {
            try {
                json.decodeFromString<Set<String>>(raw).toList()
            } catch (e: Exception) {
                Log.d("PaymentMethodRepository", "Error decoding hidden tokens: ${e::class.simpleName}")
                emptyList()
            }
        }
    }

    private fun hidePaymentMethodToken(token: String) {
        val hidden = readHiddenTokenList().toMutableList()
        hidden.remove(token)
        hidden.add(token)
        val capped =
            if (hidden.size > MAX_HIDDEN_PAYMENT_METHOD_TOKENS) {
                hidden.takeLast(MAX_HIDDEN_PAYMENT_METHOD_TOKENS)
            } else {
                hidden
            }
        prefs.edit().putString(KEY_HIDDEN_PAYMENT_METHOD_TOKENS, json.encodeToString(capped)).apply()
    }

    /**
     * Maps custom-backend credit cards up to [MAX_SAVED_CARDS] visible entries. Skips malformed rows
     * and hidden tokens without consuming display slots; scans at most [MAX_BACKEND_LIST_ENTRIES_TO_MAP]
     * backend rows so adversarially large responses stay bounded.
     */
    private fun mapVisibleCreditCardsFromBackend(creditCards: List<BackendPaymentMethod>): List<SavedPaymentMethod>? {
        if (creditCards.isEmpty()) {
            return emptyList()
        }
        val hidden =
            synchronized(localStoreLock) {
                readHiddenTokens()
            }
        val mapped = mutableListOf<SavedPaymentMethod>()
        for (backendCard in creditCards.take(MAX_BACKEND_LIST_ENTRIES_TO_MAP)) {
            if (mapped.size >= MAX_SAVED_CARDS) {
                break
            }
            val saved =
                try {
                    backendCard.toSavedPaymentMethod()
                } catch (e: Exception) {
                    Log.d(
                        "PaymentMethodRepository",
                        "Skipped backend card entry: ${e::class.simpleName}",
                    )
                    null
                } ?: continue
            if (saved.token in hidden) {
                continue
            }
            mapped.add(saved)
        }
        if (mapped.isNotEmpty()) {
            return mapped
        }
        val anyConvertible =
            creditCards.take(MAX_BACKEND_LIST_ENTRIES_TO_MAP).any { card ->
                try {
                    card.toSavedPaymentMethod()
                    true
                } catch (_: Exception) {
                    false
                }
            }
        return if (anyConvertible) emptyList() else null
    }

    private fun invalidCustomBackendListResult(): kotlin.Result<List<SavedPaymentMethod>> {
        val cached =
            synchronized(localStoreLock) {
                ensureSavedCardsBackendScope()
                applyHiddenFilter(readSavedPaymentMethodsUnscoped()).take(MAX_SAVED_CARDS)
            }
        return if (cached.isNotEmpty()) {
            kotlin.Result.success(cached)
        } else {
            kotlin.Result.failure(IllegalStateException("Payment methods response could not be processed"))
        }
    }

    private fun persistSyncedCustomBackendCards(
        mappedFromBackend: List<SavedPaymentMethod>,
        refreshGeneration: Long,
    ): List<SavedPaymentMethod>? =
        synchronized(localStoreLock) {
            if (refreshGeneration <= customBackendCommittedGeneration.get()) {
                return null
            }
            ensureSavedCardsBackendScope()
            val hidden = readHiddenTokens()
            val visible =
                applyHiddenFilter(mappedFromBackend, hidden).take(MAX_SAVED_CARDS)
            prefs.edit()
                .putString(KEY_PAYMENT_METHODS, json.encodeToString(visible))
                .putBoolean(KEY_AWAITING_BACKEND_SYNC, false)
                .apply()
            customBackendCommittedGeneration.set(refreshGeneration)
            visible
        }

    private fun applyHiddenFilter(methods: List<SavedPaymentMethod>): List<SavedPaymentMethod> =
        if (hostedSampleBackend) {
            methods
        } else {
            applyHiddenFilter(methods, readHiddenTokens())
        }

    private fun applyHiddenFilter(
        methods: List<SavedPaymentMethod>,
        hidden: Set<String>,
    ): List<SavedPaymentMethod> {
        if (hostedSampleBackend || hidden.isEmpty()) {
            return methods
        }
        return methods.filter { it.token !in hidden }
    }

    private fun readSavedPaymentMethodsUnscoped(): List<SavedPaymentMethod> {
        val jsonString = prefs.getString(KEY_PAYMENT_METHODS, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<SavedPaymentMethod>>(jsonString)
        } catch (e: Exception) {
            Log.d("PaymentMethodRepository", "Error decoding saved payment methods: ${e::class.simpleName}")
            emptyList()
        }
    }

    /**
     * Removes a saved card from the demo list. On the **hosted** sample, only local storage is updated.
     * On a **custom** backend, the sample has no list-delete API — the token is hidden for this
     * backend/environment scope so a later `GET /api/v1/payment_methods` does not show it again in the UI.
     */
    fun deletePaymentMethod(token: String) {
        synchronized(localStoreLock) {
            ensureSavedCardsBackendScope()
            if (!hostedSampleBackend) {
                hidePaymentMethodToken(token)
            }
            val currentMethods = readSavedPaymentMethodsUnscoped().toMutableList()
            currentMethods.removeAll { it.token == token }

            val jsonString = json.encodeToString(currentMethods)
            prefs.edit().putString(KEY_PAYMENT_METHODS, jsonString).apply()
        }
    }

    /**
     * Clears cached saved cards and the custom-backend local hide list (demo reset).
     * A later `GET` on a custom backend can show tokens that were previously suppressed locally.
     */
    fun clearAllSavedPaymentMethods() {
        synchronized(localStoreLock) {
            ensureSavedCardsBackendScope()
            prefs.edit().remove(KEY_PAYMENT_METHODS).remove(KEY_HIDDEN_PAYMENT_METHOD_TOKENS).apply()
        }
    }

    /**
     * Initialize with mock data if no data exists (**hosted** sample only; mock tokens will not retain on a real backend).
     * Skipped on **custom** backends (including after an empty `GET /api/v1/payment_methods`) and while
     * [KEY_AWAITING_BACKEND_SYNC] is set so unverified legacy cache entries are not merged before the first sync.
     */
    fun initializeMockDataIfEmpty() {
        ensureSavedCardsBackendScope()
        if (!hostedSampleBackend || awaitingBackendSync()) {
            return
        }
        if (getSavedPaymentMethods().isEmpty()) {
            val mockMethods = getMockPaymentMethods()
            mockMethods.forEach { savePaymentMethod(it) }
        }
    }

    private fun getMockPaymentMethods(): List<SavedPaymentMethod> =
        listOf(
            SavedPaymentMethod(
                token = "mock_token_visa_4242",
                lastFourDigits = "4242",
                cardType = "visa",
                cardholderName = "John Doe",
                expiryMonth = 12,
                expiryYear = 2025,
                addressLine1 = "123 Main St",
                city = "San Francisco",
                state = "CA",
                zip = "94102",
                savedAt = System.currentTimeMillis() - 86400000,
            ),
            SavedPaymentMethod(
                token = "mock_token_mastercard_5555",
                lastFourDigits = "5555",
                cardType = "mastercard",
                cardholderName = "Jane Smith",
                expiryMonth = 8,
                expiryYear = 2026,
                addressLine1 = "456 Oak Ave",
                city = "New York",
                state = "NY",
                zip = "10001",
                savedAt = System.currentTimeMillis() - 172800000,
            ),
            SavedPaymentMethod(
                token = "mock_token_amex_0005",
                lastFourDigits = "0005",
                cardType = "amex",
                cardholderName = "Test User",
                expiryMonth = 3,
                expiryYear = 2027,
                savedAt = System.currentTimeMillis() - 259200000,
            ),
        )
}
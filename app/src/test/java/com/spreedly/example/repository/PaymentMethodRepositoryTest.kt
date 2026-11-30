package com.spreedly.example.repository

import android.content.SharedPreferences
import com.spreedly.example.AuthService
import com.spreedly.example.SampleOwnerTestFixtures
import com.spreedly.example.models.BackendPaymentMethod
import com.spreedly.example.models.PaymentMethodListResponse
import com.spreedly.example.models.RetainPaymentMethodResponse
import com.spreedly.example.models.SavedPaymentMethod
import com.spreedly.example.models.SpreedlyRetainTransactionResponse
import com.spreedly.example.repository.PaymentMethodStoreScope
import com.spreedly.example.samplebackend.SampleAppOwnerSecret
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PaymentMethodRepositoryTest {
    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var editor: SharedPreferences.Editor
    private lateinit var authService: AuthService
    private lateinit var ownerSecret: SampleAppOwnerSecret
    private lateinit var repository: PaymentMethodRepository
    private lateinit var hostedOwnerUuid: String

    @Before
    fun setup() {
        sharedPreferences = mockk(relaxed = true)
        editor = mockk(relaxed = true)
        authService = mockk(relaxed = true)
        ownerSecret = mockk(relaxed = true)

        every { sharedPreferences.edit() } returns editor
        every { editor.putString(any(), any()) } returns editor
        every { editor.putBoolean(any(), any()) } returns editor
        every { editor.remove(any()) } returns editor
        every { sharedPreferences.getBoolean(any(), any()) } returns false
        every { editor.apply() } returns Unit
        hostedOwnerUuid = SampleOwnerTestFixtures.newHostedOwnerUuid()
        every { ownerSecret.ownerSecret() } returns hostedOwnerUuid

        repository =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = true,
            )
    }

    @After
    fun tearDown() {
        io.mockk.unmockkAll()
    }

    @Test
    fun `getSavedPaymentMethods should return empty list when no cached data`() {
        every { sharedPreferences.getString(any(), any()) } returns null

        val result = repository.getSavedPaymentMethods()

        assertTrue(result.isEmpty())
    }

    @Test
    fun `initializeMockDataIfEmpty should add mock data when cache is empty on hosted sample`() {
        every { sharedPreferences.getString(any(), any()) } returns null

        repository.initializeMockDataIfEmpty()

        verify(atLeast = 1) { editor.putString(any(), any()) }
        verify(atLeast = 1) { editor.apply() }
    }

    @Test
    fun `deletePaymentMethod on hosted sample stays removed after fetchAndSync without backend GET`() =
        runTest {
            val token = "test-token"
            val store =
                mutableMapOf<String, Any?>(
                    "saved_payment_methods" to
                        """[{"token":"$token","lastFourDigits":"4242","cardType":"visa"}]""",
                )
            every { sharedPreferences.getString(any(), any()) } answers {
                store[firstArg()] as? String
            }
            every { editor.putString(any(), any()) } answers {
                store[firstArg()] = secondArg()
                editor
            }
            every { editor.remove(any()) } answers {
                store.remove(firstArg())
                editor
            }

            repository.deletePaymentMethod(token)

            val afterDelete = repository.fetchAndSyncPaymentMethods().getOrThrow()
            assertTrue(afterDelete.isEmpty())
            coVerify(exactly = 0) { authService.getPaymentMethods() }
        }

    @Test
    fun `SavedPaymentMethod getFormattedCardType should capitalize card type`() {
        val savedMethod =
            SavedPaymentMethod(
                token = "test-token",
                lastFourDigits = "4242",
                cardType = "visa",
            )

        assertEquals("Visa", savedMethod.getFormattedCardType())
    }

    @Test
    fun `SavedPaymentMethod getFormattedExpiry should format expiry date correctly`() {
        val savedMethod =
            SavedPaymentMethod(
                token = "test-token",
                lastFourDigits = "4242",
                cardType = "visa",
                expiryMonth = 12,
                expiryYear = 25,
            )

        assertEquals("12/25", savedMethod.getFormattedExpiry())
    }

    @Test
    fun `fetchAndSyncPaymentMethods should return local saved methods without calling auth service`() = runTest {
        every { sharedPreferences.getString(any(), any()) } returns
            """[{"token":"t1","lastFourDigits":"4242","cardType":"visa"}]"""

        val result = repository.fetchAndSyncPaymentMethods()

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrThrow().size)
        coVerify(exactly = 0) { authService.getPaymentMethods() }
        coVerify(exactly = 0) { authService.retainPaymentMethod(any(), any()) }
    }

    @Test
    fun `fetchAndSyncPaymentMethods should sync from custom backend when not hosted sample`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_remote",
                paymentMethodType = "credit_card",
                lastFourDigits = "4242",
                cardType = "visa",
            )
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(PaymentMethodListResponse(paymentMethods = listOf(pm)))
        every { sharedPreferences.getString(any(), any()) } returns null

        val result = customRepo.fetchAndSyncPaymentMethods()

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrThrow().size)
        assertEquals("tok_remote", result.getOrThrow().first().token)
        coVerify(exactly = 1) { authService.getPaymentMethods() }
        verify { editor.putString(any(), any()) }
    }

    @Test
    fun `deletePaymentMethod on custom backend should hide token across fetchAndSync`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_remote",
                paymentMethodType = "credit_card",
                lastFourDigits = "4242",
                cardType = "visa",
            )
        val store = mutableMapOf<String, Any?>()
        every { sharedPreferences.getString(any(), any()) } answers {
            val key = firstArg<String>()
            store[key] as? String
        }
        every { editor.putString(any(), any()) } answers {
            store[firstArg()] = secondArg()
            editor
        }
        every { editor.remove(any()) } answers {
            store.remove(firstArg())
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(PaymentMethodListResponse(paymentMethods = listOf(pm)))

        customRepo.fetchAndSyncPaymentMethods()
        assertEquals(1, customRepo.getSavedPaymentMethods().size)

        customRepo.deletePaymentMethod("tok_remote")
        assertTrue(customRepo.getSavedPaymentMethods().isEmpty())

        val afterResync = customRepo.fetchAndSyncPaymentMethods().getOrThrow()
        assertTrue(afterResync.isEmpty())
        coVerify(exactly = 2) { authService.getPaymentMethods() }
    }

    @Test
    fun `getSavedPaymentMethods should clear unscoped legacy cache when upgrading to hosted sample`() {
        var storedScope: String? = null
        var storedCards: String? =
            """[{"token":"foreign","lastFourDigits":"4242","cardType":"visa"}]"""
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } answers {
            storedScope
        }
        every { sharedPreferences.getString("saved_payment_methods", null) } answers { storedCards }
        every { editor.remove("saved_payment_methods") } answers {
            storedCards = null
            editor
        }
        every { editor.putString(PaymentMethodRepository.KEY_BACKEND_SCOPE, any()) } answers {
            storedScope = secondArg()
            editor
        }
        val hostedRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = true,
                backendScopeProvider = { "https://hosted-sample.example|env_hosted" },
            )

        val result = hostedRepo.getSavedPaymentMethods()

        assertTrue(result.isEmpty())
        verify { editor.remove("saved_payment_methods") }
    }

    @Test
    fun `getSavedPaymentMethods should preserve cache when backend scope matches`() {
        val scope = "https://merchant.example.com|env_a"
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } returns scope
        every { sharedPreferences.getString("saved_payment_methods", null) } returns
            """[{"token":"kept","lastFourDigits":"4242","cardType":"visa"}]"""
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
                backendScopeProvider = { scope },
            )

        val result = customRepo.getSavedPaymentMethods()

        assertEquals("kept", result.single().token)
        verify(exactly = 0) { editor.remove("saved_payment_methods") }
        verify(exactly = 0) { editor.putString(PaymentMethodRepository.KEY_BACKEND_SCOPE, any()) }
    }

    @Test
    fun `getSavedPaymentMethods should hide unscoped legacy cache on custom backend until sync`() {
        var storedScope: String? = null
        var awaitingSync = false
        val legacyCards =
            """[{"token":"legacy","lastFourDigits":"4242","cardType":"visa"}]"""
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } answers {
            storedScope
        }
        every { sharedPreferences.getString("saved_payment_methods", null) } returns legacyCards
        every { sharedPreferences.getBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, false) } answers {
            awaitingSync
        }
        every { editor.putString(PaymentMethodRepository.KEY_BACKEND_SCOPE, any()) } answers {
            storedScope = secondArg()
            editor
        }
        every { editor.putBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, true) } answers {
            awaitingSync = true
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
                backendScopeProvider = { "https://merchant.example.com|env_a" },
            )

        val result = customRepo.getSavedPaymentMethods()

        assertTrue(result.isEmpty())
        assertEquals("https://merchant.example.com|env_a", storedScope)
        verify { editor.putBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, true) }
        verify(exactly = 0) { editor.remove("saved_payment_methods") }
    }

    @Test
    fun `fetchAndSyncPaymentMethods should not resurrect unscoped legacy when backend GET fails`() = runTest {
        var awaitingSync = true
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } returns
            "https://merchant.example.com|env_a"
        every { sharedPreferences.getString("saved_payment_methods", null) } returns
            """[{"token":"legacy","lastFourDigits":"4242","cardType":"visa"}]"""
        every { sharedPreferences.getBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, false) } answers {
            awaitingSync
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.getPaymentMethods() } returns kotlin.Result.failure(RuntimeException("offline"))

        val result = customRepo.fetchAndSyncPaymentMethods()

        assertTrue(result.isFailure)
    }

    @Test
    fun `initializeMockDataIfEmpty should not seed mock cards on custom backend when list is empty`() {
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } returns
            "https://merchant.example.com|env_a"
        every { sharedPreferences.getString("saved_payment_methods", null) } returns null
        every { sharedPreferences.getBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, false) } returns false
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
                backendScopeProvider = { "https://merchant.example.com|env_a" },
            )

        customRepo.initializeMockDataIfEmpty()

        assertTrue(customRepo.getSavedPaymentMethods().isEmpty())
        verify(exactly = 0) { editor.putString("saved_payment_methods", any()) }
    }

    @Test
    fun `initializeMockDataIfEmpty should not bypass awaiting backend sync on custom backend`() {
        var storedScope: String? = null
        var awaitingSync = false
        val legacyCards =
            """[{"token":"legacy","lastFourDigits":"4242","cardType":"visa"}]"""
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } answers {
            storedScope
        }
        every { sharedPreferences.getString("saved_payment_methods", null) } returns legacyCards
        every { sharedPreferences.getBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, false) } answers {
            awaitingSync
        }
        every { editor.putString(PaymentMethodRepository.KEY_BACKEND_SCOPE, any()) } answers {
            storedScope = secondArg()
            editor
        }
        every { editor.putBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, true) } answers {
            awaitingSync = true
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
                backendScopeProvider = { "https://merchant.example.com|env_a" },
            )

        customRepo.initializeMockDataIfEmpty()

        assertTrue(customRepo.getSavedPaymentMethods().isEmpty())
        assertTrue(awaitingSync)
        verify(exactly = 0) { editor.putString("saved_payment_methods", any()) }
        verify(exactly = 0) { editor.putBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, false) }
    }

    @Test
    fun `savePaymentMethod should not clear awaiting backend sync on custom backend`() {
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } returns
            "https://merchant.example.com|env_a"
        every { sharedPreferences.getString("saved_payment_methods", null) } returns
            """[{"token":"legacy","lastFourDigits":"4242","cardType":"visa"}]"""
        every { sharedPreferences.getBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, false) } returns true
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        val mockCard =
            SavedPaymentMethod(
                token = "mock_token_visa_4242",
                lastFourDigits = "4242",
                cardType = "visa",
            )

        customRepo.savePaymentMethod(mockCard)

        assertTrue(customRepo.getSavedPaymentMethods().isEmpty())
        verify(exactly = 0) { editor.putString("saved_payment_methods", any()) }
        verify(exactly = 0) { editor.putBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, false) }
    }

    @Test
    fun `fetchAndSyncPaymentMethods should clear awaiting flag after successful sync on custom backend`() = runTest {
        var awaitingSync = true
        val pm =
            BackendPaymentMethod(
                token = "tok_synced",
                paymentMethodType = "credit_card",
                lastFourDigits = "4242",
                cardType = "visa",
            )
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } returns
            "https://merchant.example.com|env_a"
        every { sharedPreferences.getString("saved_payment_methods", null) } returns
            """[{"token":"legacy","lastFourDigits":"4242","cardType":"visa"}]"""
        every { sharedPreferences.getBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, false) } answers {
            awaitingSync
        }
        every { editor.putBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, false) } answers {
            awaitingSync = false
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(PaymentMethodListResponse(paymentMethods = listOf(pm)))

        val result = customRepo.fetchAndSyncPaymentMethods()

        assertTrue(result.isSuccess)
        assertEquals("tok_synced", result.getOrThrow().single().token)
        verify { editor.putBoolean(PaymentMethodRepository.KEY_AWAITING_BACKEND_SYNC, false) }
    }

    @Test
    fun `getSavedPaymentMethods should clear cache when environment key changes at same backend URL`() {
        var storedScope = "https://merchant.example.com|env_a"
        var storedCards: String? =
            """[{"token":"stale","lastFourDigits":"4242","cardType":"visa"}]"""
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } answers {
            storedScope
        }
        every { sharedPreferences.getString("saved_payment_methods", null) } answers { storedCards }
        every { editor.remove("saved_payment_methods") } answers {
            storedCards = null
            editor
        }
        every { editor.putString(PaymentMethodRepository.KEY_BACKEND_SCOPE, any()) } answers {
            storedScope = secondArg()
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
                backendScopeProvider = { "https://merchant.example.com|env_b" },
            )

        val result = customRepo.getSavedPaymentMethods()

        assertTrue(result.isEmpty())
        assertEquals("https://merchant.example.com|env_b", storedScope)
        verify { editor.remove("saved_payment_methods") }
    }

    @Test
    fun `getSavedPaymentMethods should upgrade url-only scope marker without clearing cards`() {
        var storedScope = "https://merchant.example.com"
        val legacyCards =
            """[{"token":"kept","lastFourDigits":"4242","cardType":"visa"}]"""
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } answers {
            storedScope
        }
        every { sharedPreferences.getString("saved_payment_methods", null) } returns legacyCards
        every { editor.putString(PaymentMethodRepository.KEY_BACKEND_SCOPE, any()) } answers {
            storedScope = secondArg()
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
                backendScopeProvider = { "https://merchant.example.com|env_a" },
            )

        val result = customRepo.getSavedPaymentMethods()

        assertEquals("kept", result.single().token)
        assertEquals("https://merchant.example.com|env_a", storedScope)
        verify(exactly = 0) { editor.remove("saved_payment_methods") }
    }

    @Test
    fun `getSavedPaymentMethods should clear stale cards when backend scope changes`() {
        var storedScope = "https://hosted.example|old_env"
        var storedCards: String? =
            """[{"token":"stale","lastFourDigits":"4242","cardType":"visa"}]"""
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } answers {
            storedScope
        }
        every { sharedPreferences.getString("saved_payment_methods", null) } answers { storedCards }
        every { editor.remove("saved_payment_methods") } answers {
            storedCards = null
            editor
        }
        every { editor.putString(PaymentMethodRepository.KEY_BACKEND_SCOPE, any()) } answers {
            storedScope = secondArg()
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
                backendScopeProvider = { "https://merchant.example.com|env_x" },
            )

        val result = customRepo.getSavedPaymentMethods()

        assertTrue(result.isEmpty())
        assertEquals("https://merchant.example.com|env_x", storedScope)
        verify { editor.remove("saved_payment_methods") }
    }

    @Test
    fun `fetchAndSyncPaymentMethods should not return stale cache after environment key changes`() = runTest {
        var storedScope = "https://merchant.example.com|env_a"
        var storedCards: String? =
            """[{"token":"stale","lastFourDigits":"4242","cardType":"visa"}]"""
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } answers {
            storedScope
        }
        every { sharedPreferences.getString("saved_payment_methods", null) } answers { storedCards }
        every { editor.remove(any<String>()) } answers {
            if (firstArg<String>() == "saved_payment_methods") {
                storedCards = null
            }
            editor
        }
        every { editor.putString(PaymentMethodRepository.KEY_BACKEND_SCOPE, any()) } answers {
            storedScope = secondArg()
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
                backendScopeProvider = { "https://merchant.example.com|env_b" },
            )
        coEvery { authService.getPaymentMethods() } returns kotlin.Result.failure(RuntimeException("offline"))

        val result = customRepo.fetchAndSyncPaymentMethods()

        assertTrue(result.isFailure)
        coVerify(exactly = 1) { authService.getPaymentMethods() }
    }

    @Test
    fun `fetchAndSyncPaymentMethods should not return stale cache after backend scope change`() = runTest {
        var storedScope = "https://hosted.example|old_env"
        var storedCards: String? =
            """[{"token":"stale","lastFourDigits":"4242","cardType":"visa"}]"""
        every { sharedPreferences.getString(PaymentMethodRepository.KEY_BACKEND_SCOPE, null) } answers {
            storedScope
        }
        every { sharedPreferences.getString("saved_payment_methods", null) } answers { storedCards }
        every { editor.remove(any<String>()) } answers {
            if (firstArg<String>() == "saved_payment_methods") {
                storedCards = null
            }
            editor
        }
        every { editor.putString(PaymentMethodRepository.KEY_BACKEND_SCOPE, any()) } answers {
            storedScope = secondArg()
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
                backendScopeProvider = { "https://merchant.example.com|env_x" },
            )
        coEvery { authService.getPaymentMethods() } returns kotlin.Result.failure(RuntimeException("offline"))

        val result = customRepo.fetchAndSyncPaymentMethods()

        assertTrue(result.isFailure)
        coVerify(exactly = 1) { authService.getPaymentMethods() }
    }

    @Test
    fun `fetchAndSyncPaymentMethods should return cache when custom backend GET fails`() = runTest {
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        every { sharedPreferences.getString(any(), any()) } returns
            """[{"token":"cached","lastFourDigits":"4242","cardType":"visa"}]"""
        coEvery { authService.getPaymentMethods() } returns kotlin.Result.failure(RuntimeException("offline"))

        val result = customRepo.fetchAndSyncPaymentMethods()

        assertTrue(result.isSuccess)
        assertEquals("cached", result.getOrThrow().single().token)
    }

    @Test
    fun `retainPaymentMethod should accept legacy success on custom backend`() = runTest {
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.retainPaymentMethodLegacy("tok_legacy") } returns
            kotlin.Result.success(RetainPaymentMethodResponse(success = true))

        val result = customRepo.retainPaymentMethod("tok_legacy")

        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { authService.retainPaymentMethodLegacy("tok_legacy") }
        coVerify(exactly = 0) { authService.retainPaymentMethod(any(), any()) }
    }

    @Test
    fun `retainPaymentMethod should fail legacy retain when success is false`() = runTest {
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.retainPaymentMethodLegacy("tok_fail") } returns
            kotlin.Result.success(RetainPaymentMethodResponse(success = false))

        val result = customRepo.retainPaymentMethod("tok_fail")

        assertTrue(result.isFailure)
    }

    @Test
    fun `fetchAndSyncPaymentMethods should return empty list when cache is empty`() = runTest {
        every { sharedPreferences.getString(any(), any()) } returns null

        val result = repository.fetchAndSyncPaymentMethods()

        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().isEmpty())
    }

    @Test
    fun `retainPaymentMethod should return success and persist when transaction succeeded is true`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_1",
                paymentMethodType = "credit_card",
                lastFourDigits = "4242",
                cardType = "visa",
            )
        val response =
            SpreedlyRetainTransactionResponse(
                transaction =
                    SpreedlyRetainTransactionResponse.RetainTransaction(
                        succeeded = true,
                        paymentMethod = pm,
                    ),
            )
        coEvery { authService.retainPaymentMethod("tok_1", any()) } returns kotlin.Result.success(response)

        val result = repository.retainPaymentMethod("tok_1")

        assertTrue(result.isSuccess)
        coVerify { authService.retainPaymentMethod("tok_1", hostedOwnerUuid) }
        verify { editor.putString(any(), any()) }
    }

    @Test
    fun `retainPaymentMethod should return success when backend succeeded but display fields are unusable`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_nodisplay",
                paymentMethodType = "credit_card",
                lastFourDigits = null,
                cardType = "visa",
            )
        val response =
            SpreedlyRetainTransactionResponse(
                transaction =
                    SpreedlyRetainTransactionResponse.RetainTransaction(
                        succeeded = true,
                        paymentMethod = pm,
                    ),
            )
        coEvery { authService.retainPaymentMethod("tok_nodisplay", any()) } returns kotlin.Result.success(response)

        val result = repository.retainPaymentMethod("tok_nodisplay")

        assertTrue(result.isSuccess)
        verify(exactly = 0) { editor.putString(any(), any()) }
    }

    @Test
    fun `retainPaymentMethod should return success when backend succeeded but card type is missing`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_nocard",
                paymentMethodType = "credit_card",
                lastFourDigits = "4242",
                cardType = null,
            )
        val response =
            SpreedlyRetainTransactionResponse(
                transaction =
                    SpreedlyRetainTransactionResponse.RetainTransaction(
                        succeeded = true,
                        paymentMethod = pm,
                    ),
            )
        coEvery { authService.retainPaymentMethod("tok_nocard", any()) } returns kotlin.Result.success(response)

        val result = repository.retainPaymentMethod("tok_nocard")

        assertTrue(result.isSuccess)
        verify(exactly = 0) { editor.putString(any(), any()) }
    }

    @Test
    fun `retainPaymentMethod should return success when backend succeeded but last four is non-ASCII`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_unicode",
                paymentMethodType = "credit_card",
                lastFourDigits = "\u0664\u0662\u0664\u0662",
                cardType = "visa",
            )
        val response =
            SpreedlyRetainTransactionResponse(
                transaction =
                    SpreedlyRetainTransactionResponse.RetainTransaction(
                        succeeded = true,
                        paymentMethod = pm,
                    ),
            )
        coEvery { authService.retainPaymentMethod("tok_unicode", any()) } returns kotlin.Result.success(response)

        val result = repository.retainPaymentMethod("tok_unicode")

        assertTrue(result.isSuccess)
        verify(exactly = 0) { editor.putString(any(), any()) }
    }

    @Test
    fun `retainPaymentMethod should return failure when transaction missing from response`() = runTest {
        coEvery { authService.retainPaymentMethod("tok_rejected", any()) } returns
            kotlin.Result.success(SpreedlyRetainTransactionResponse(transaction = null))

        val result = repository.retainPaymentMethod("tok_rejected")

        assertTrue(result.isFailure)
    }

    @Test
    fun `retainPaymentMethod should return failure when payment method missing from transaction`() = runTest {
        coEvery { authService.retainPaymentMethod("tok_empty", any()) } returns
            kotlin.Result.success(
                SpreedlyRetainTransactionResponse(
                    transaction = SpreedlyRetainTransactionResponse.RetainTransaction(succeeded = true, paymentMethod = null),
                ),
            )

        val result = repository.retainPaymentMethod("tok_empty")

        assertTrue(result.isFailure)
        verify(exactly = 0) { editor.putString(any(), any()) }
    }

    @Test
    fun `retainPaymentMethod should return failure on API error`() = runTest {
        coEvery { authService.retainPaymentMethod("tok_bad", any()) } returns
            kotlin.Result.failure(RuntimeException("server error"))

        val result = repository.retainPaymentMethod("tok_bad")

        assertTrue(result.isFailure)
    }

    @Test
    fun `retainPaymentMethod should return failure when transaction succeeded is null`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_3",
                paymentMethodType = "credit_card",
                lastFourDigits = "4242",
                cardType = "visa",
            )
        val response =
            SpreedlyRetainTransactionResponse(
                transaction =
                    SpreedlyRetainTransactionResponse.RetainTransaction(
                        succeeded = null,
                        paymentMethod = pm,
                    ),
            )
        coEvery { authService.retainPaymentMethod("tok_3", any()) } returns kotlin.Result.success(response)

        val result = repository.retainPaymentMethod("tok_3")

        assertTrue(result.isFailure)
        verify(exactly = 0) { editor.putString(any(), any()) }
    }

    @Test
    fun `retainPaymentMethod should return failure when transaction succeeded is false`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_2",
                paymentMethodType = "credit_card",
                lastFourDigits = "4242",
                cardType = "visa",
            )
        val response =
            SpreedlyRetainTransactionResponse(
                transaction =
                    SpreedlyRetainTransactionResponse.RetainTransaction(
                        succeeded = false,
                        paymentMethod = pm,
                    ),
            )
        coEvery { authService.retainPaymentMethod("tok_2", any()) } returns kotlin.Result.success(response)

        val result = repository.retainPaymentMethod("tok_2")

        assertTrue(result.isFailure)
        verify(exactly = 0) { editor.putString(any(), any()) }
    }

    @Test
    fun `retainPaymentMethod should succeed for google_pay without persisting to card list`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_gp",
                paymentMethodType = "google_pay",
            )
        val response =
            SpreedlyRetainTransactionResponse(
                transaction =
                    SpreedlyRetainTransactionResponse.RetainTransaction(
                        succeeded = true,
                        paymentMethod = pm,
                    ),
            )
        coEvery { authService.retainPaymentMethod("tok_gp", any()) } returns kotlin.Result.success(response)

        val result = repository.retainPaymentMethod("tok_gp")

        assertTrue(result.isSuccess)
        verify(exactly = 0) { editor.putString(any(), any()) }
    }

    @Test
    fun `fetchAndSync should cap visible cards after hiding not before when backend returns more than 20`() = runTest {
        val paymentMethods =
            (1..21).map { index ->
                BackendPaymentMethod(
                    token = "tok_%02d".format(index),
                    paymentMethodType = "credit_card",
                    lastFourDigits = "4242",
                    cardType = "visa",
                )
            }
        val store = mutableMapOf<String, Any?>()
        every { sharedPreferences.getString(any(), any()) } answers {
            store[firstArg<String>()] as? String
        }
        every { editor.putString(any(), any()) } answers {
            store[firstArg()] = secondArg()
            editor
        }
        every { editor.remove(any()) } answers {
            store.remove(firstArg())
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(PaymentMethodListResponse(paymentMethods = paymentMethods))

        val firstSync = customRepo.fetchAndSyncPaymentMethods().getOrThrow()
        assertEquals(PaymentMethodRepository.MAX_SAVED_CARDS, firstSync.size)
        assertEquals("tok_01", firstSync.first().token)
        assertEquals("tok_20", firstSync.last().token)

        customRepo.deletePaymentMethod("tok_01")
        val secondSync = customRepo.fetchAndSyncPaymentMethods().getOrThrow()
        assertEquals(PaymentMethodRepository.MAX_SAVED_CARDS, secondSync.size)
        assertEquals("tok_02", secondSync.first().token)
        assertEquals("tok_21", secondSync.last().token)
        assertFalse(secondSync.any { it.token == "tok_01" })
    }

    @Test
    fun `fetchAndSync should keep cache when backend credit card entries are incomplete`() = runTest {
        val cached =
            SavedPaymentMethod(token = "cached_tok", lastFourDigits = "1111", cardType = "visa")
        val store =
            mutableMapOf<String, Any?>(
                PaymentMethodRepository.KEY_BACKEND_SCOPE to PaymentMethodStoreScope.currentScope(),
                "saved_payment_methods" to
                    """[{"token":"cached_tok","lastFourDigits":"1111","cardType":"visa"}]""",
            )
        every { sharedPreferences.getString(any(), any()) } answers {
            store[firstArg<String>()] as? String
        }
        every { editor.putString(any(), any()) } answers {
            store[firstArg()] = secondArg()
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(
                PaymentMethodListResponse(
                    paymentMethods =
                        listOf(
                            BackendPaymentMethod(
                                token = "broken",
                                paymentMethodType = "credit_card",
                                lastFourDigits = null,
                                cardType = "visa",
                            ),
                        ),
                ),
            )

        val result = customRepo.fetchAndSyncPaymentMethods()

        assertTrue(result.isSuccess)
        assertEquals("cached_tok", result.getOrThrow().single().token)
        assertEquals("cached_tok", customRepo.getSavedPaymentMethods().single().token)
    }

    @Test
    fun `fetchAndSync should not persist older GET after newer refresh completes`() = runTest {
        val oldPm =
            BackendPaymentMethod(
                token = "older",
                paymentMethodType = "credit_card",
                lastFourDigits = "1111",
                cardType = "visa",
            )
        val newPm =
            BackendPaymentMethod(
                token = "newer",
                paymentMethodType = "credit_card",
                lastFourDigits = "2222",
                cardType = "visa",
            )
        val store = mutableMapOf<String, Any?>()
        every { sharedPreferences.getString(any(), any()) } answers {
            store[firstArg<String>()] as? String
        }
        every { editor.putString(any(), any()) } answers {
            store[firstArg()] = secondArg()
            editor
        }
        val releaseFirstGet = CompletableDeferred<Unit>()
        var calls = 0
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.getPaymentMethods() } coAnswers {
            when (++calls) {
                1 -> {
                    releaseFirstGet.await()
                    kotlin.Result.success(PaymentMethodListResponse(paymentMethods = listOf(oldPm)))
                }
                2 -> kotlin.Result.success(PaymentMethodListResponse(paymentMethods = listOf(newPm)))
                else -> error("unexpected get call")
            }
        }

        val older = async { customRepo.fetchAndSyncPaymentMethods() }
        val newer = async { customRepo.fetchAndSyncPaymentMethods() }
        newer.await()
        releaseFirstGet.complete(Unit)
        older.await()

        assertEquals("newer", customRepo.getSavedPaymentMethods().single().token)
    }

    @Test
    fun `fetchAndSync should persist when older GET succeeds after newer GET fails`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_ok",
                paymentMethodType = "credit_card",
                lastFourDigits = "4242",
                cardType = "visa",
            )
        val store = mutableMapOf<String, Any?>()
        every { sharedPreferences.getString(any(), any()) } answers {
            store[firstArg<String>()] as? String
        }
        every { editor.putString(any(), any()) } answers {
            store[firstArg()] = secondArg()
            editor
        }
        val releaseFirstGet = CompletableDeferred<Unit>()
        var calls = 0
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.getPaymentMethods() } coAnswers {
            when (++calls) {
                1 -> {
                    releaseFirstGet.await()
                    kotlin.Result.success(PaymentMethodListResponse(paymentMethods = listOf(pm)))
                }
                2 -> kotlin.Result.failure(IllegalStateException("network"))
                else -> error("unexpected get call")
            }
        }

        val older = async { customRepo.fetchAndSyncPaymentMethods() }
        val newer = async { customRepo.fetchAndSyncPaymentMethods() }
        assertTrue(newer.await().isFailure)
        releaseFirstGet.complete(Unit)
        val olderResult = older.await()

        assertTrue(olderResult.isSuccess)
        assertEquals("tok_ok", olderResult.getOrThrow().single().token)
        assertEquals("tok_ok", customRepo.getSavedPaymentMethods().single().token)
    }

    @Test
    fun `fetchAndSync should not return card deleted while GET is in flight`() {
        val pm =
            BackendPaymentMethod(
                token = "tok_remote",
                paymentMethodType = "credit_card",
                lastFourDigits = "4242",
                cardType = "visa",
            )
        val store = mutableMapOf<String, Any?>()
        every { sharedPreferences.getString(any(), any()) } answers {
            store[firstArg<String>()] as? String
        }
        every { editor.putString(any(), any()) } answers {
            store[firstArg()] = secondArg()
            editor
        }
        every { editor.remove(any()) } answers {
            store.remove(firstArg())
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        val getStarted = CountDownLatch(1)
        val releaseGet = CountDownLatch(1)
        var getCallCount = 0
        coEvery { authService.getPaymentMethods() } coAnswers {
            getCallCount++
            if (getCallCount == 1) {
                kotlin.Result.success(PaymentMethodListResponse(paymentMethods = listOf(pm)))
            } else {
                getStarted.countDown()
                check(releaseGet.await(5, TimeUnit.SECONDS))
                kotlin.Result.success(PaymentMethodListResponse(paymentMethods = listOf(pm)))
            }
        }

        runBlocking { customRepo.fetchAndSyncPaymentMethods() }

        val executor = Executors.newFixedThreadPool(2)
        try {
            val fetchFuture =
                executor.submit<List<SavedPaymentMethod>> {
                    runBlocking { customRepo.fetchAndSyncPaymentMethods().getOrThrow() }
                }
            check(getStarted.await(5, TimeUnit.SECONDS))
            customRepo.deletePaymentMethod("tok_remote")
            assertTrue(customRepo.getSavedPaymentMethods().isEmpty())
            releaseGet.countDown()
            val synced = fetchFuture.get(5, TimeUnit.SECONDS)
            assertEquals(0, synced.size)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `fetchAndSync should ignore unusable credit cards beyond mapping cap`() = runTest {
        val paymentMethods =
            (1..100).map { index ->
                BackendPaymentMethod(
                    token = "tok_%03d".format(index),
                    paymentMethodType = "credit_card",
                    lastFourDigits = if (index <= PaymentMethodRepository.MAX_SAVED_CARDS) "4242" else "BAD",
                    cardType = "visa",
                )
            }
        val store = mutableMapOf<String, Any?>()
        every { sharedPreferences.getString(any(), any()) } answers {
            store[firstArg<String>()] as? String
        }
        every { editor.putString(any(), any()) } answers {
            store[firstArg()] = secondArg()
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(PaymentMethodListResponse(paymentMethods = paymentMethods))

        val synced = customRepo.fetchAndSyncPaymentMethods().getOrThrow()

        assertEquals(PaymentMethodRepository.MAX_SAVED_CARDS, synced.size)
        assertEquals("tok_001", synced.first().token)
        assertEquals("tok_020", synced.last().token)
    }

    @Test
    fun `fetchAndSync should map twenty valid cards when first row is malformed`() = runTest {
        val paymentMethods =
            listOf(
                BackendPaymentMethod(
                    token = "tok_bad",
                    paymentMethodType = "credit_card",
                    lastFourDigits = null,
                    cardType = "visa",
                ),
            ) +
                (1..20).map { index ->
                    BackendPaymentMethod(
                        token = "tok_%02d".format(index),
                        paymentMethodType = "credit_card",
                        lastFourDigits = "4242",
                        cardType = "visa",
                    )
                }
        val store = mutableMapOf<String, Any?>()
        every { sharedPreferences.getString(any(), any()) } answers {
            store[firstArg<String>()] as? String
        }
        every { editor.putString(any(), any()) } answers {
            store[firstArg()] = secondArg()
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(PaymentMethodListResponse(paymentMethods = paymentMethods))

        val synced = customRepo.fetchAndSyncPaymentMethods().getOrThrow()

        assertEquals(PaymentMethodRepository.MAX_SAVED_CARDS, synced.size)
        assertEquals("tok_01", synced.first().token)
        assertEquals("tok_20", synced.last().token)
        assertFalse(synced.any { it.token == "tok_bad" })
    }

    @Test
    fun `fetchAndSync should show valid card after leading malformed rows`() = runTest {
        val malformed =
            (1..20).map { index ->
                BackendPaymentMethod(
                    token = "tok_bad_%02d".format(index),
                    paymentMethodType = "credit_card",
                    lastFourDigits = null,
                    cardType = "visa",
                )
            }
        val valid =
            BackendPaymentMethod(
                token = "tok_ok",
                paymentMethodType = "credit_card",
                lastFourDigits = "4242",
                cardType = "visa",
            )
        val store = mutableMapOf<String, Any?>()
        every { sharedPreferences.getString(any(), any()) } answers {
            store[firstArg<String>()] as? String
        }
        every { editor.putString(any(), any()) } answers {
            store[firstArg()] = secondArg()
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(PaymentMethodListResponse(paymentMethods = malformed + valid))

        val synced = customRepo.fetchAndSyncPaymentMethods().getOrThrow()

        assertEquals(1, synced.size)
        assertEquals("tok_ok", synced.single().token)
    }

    @Test
    fun `fetchAndSync should resurface oldest hidden token after hide cap and GET`() = runTest {
        val store = mutableMapOf<String, Any?>()
        every { sharedPreferences.getString(any(), any()) } answers {
            store[firstArg<String>()] as? String
        }
        every { editor.putString(any(), any()) } answers {
            store[firstArg()] = secondArg()
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        val extra = 1
        repeat(PaymentMethodRepository.MAX_HIDDEN_PAYMENT_METHOD_TOKENS + extra) { index ->
            customRepo.deletePaymentMethod("tok_hide_%03d".format(index))
        }
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(
                PaymentMethodListResponse(
                    paymentMethods =
                        listOf(
                            BackendPaymentMethod(
                                token = "tok_hide_000",
                                paymentMethodType = "credit_card",
                                lastFourDigits = "4242",
                                cardType = "visa",
                            ),
                        ),
                ),
            )

        val synced = customRepo.fetchAndSyncPaymentMethods().getOrThrow()

        assertEquals("tok_hide_000", synced.single().token)
    }

    @Test
    fun `deletePaymentMethod should cap persisted hidden tokens`() {
        val store = mutableMapOf<String, Any?>()
        every { sharedPreferences.getString(any(), any()) } answers {
            store[firstArg<String>()] as? String
        }
        every { editor.putString(any(), any()) } answers {
            store[firstArg()] = secondArg()
            editor
        }
        val customRepo =
            PaymentMethodRepository(
                authService,
                sharedPreferences,
                ownerSecret,
                hostedSampleBackend = false,
            )
        val extra = 5
        repeat(PaymentMethodRepository.MAX_HIDDEN_PAYMENT_METHOD_TOKENS + extra) { index ->
            customRepo.deletePaymentMethod("tok_cap_$index")
        }
        val hiddenJson =
            store[PaymentMethodRepository.KEY_HIDDEN_PAYMENT_METHOD_TOKENS] as? String
        requireNotNull(hiddenJson)
        val tokenCount = hiddenJson.count { it == '"' } / 2
        assertTrue(
            "expected at most ${PaymentMethodRepository.MAX_HIDDEN_PAYMENT_METHOD_TOKENS} hidden tokens, saw $tokenCount",
            tokenCount <= PaymentMethodRepository.MAX_HIDDEN_PAYMENT_METHOD_TOKENS,
        )
        assertTrue(hiddenJson.contains("tok_cap_${PaymentMethodRepository.MAX_HIDDEN_PAYMENT_METHOD_TOKENS + extra - 1}"))
        assertFalse(hiddenJson.contains("tok_cap_0"))
    }
}
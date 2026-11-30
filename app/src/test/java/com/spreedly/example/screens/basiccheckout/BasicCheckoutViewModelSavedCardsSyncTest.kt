package com.spreedly.example.screens.basiccheckout

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.spreedly.example.AuthService
import com.spreedly.example.SampleOwnerTestFixtures
import com.spreedly.example.models.BackendPaymentMethod
import com.spreedly.example.models.PaymentMethodListResponse
import com.spreedly.example.repository.PaymentMethodRepository
import com.spreedly.example.samplebackend.SampleAppOwnerSecret
import com.spreedly.sdk.Spreedly
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import com.spreedly.example.repository.PaymentMethodStoreScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BasicCheckoutViewModelSavedCardsSyncTest {
    private lateinit var context: Context
    private lateinit var authService: AuthService
    private lateinit var ownerSecret: SampleAppOwnerSecret

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        context.getSharedPreferences(PaymentMethodRepository.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
        Dispatchers.setMain(UnconfinedTestDispatcher())
        authService = mockk()
        ownerSecret = mockk(relaxed = true)
        every { ownerSecret.ownerSecret() } returns SampleOwnerTestFixtures.newHostedOwnerUuid()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `loadSavedPaymentMethods should show local cache before custom GET completes`() = runTest {
        val prefs = context.getSharedPreferences(PaymentMethodRepository.PREFS_NAME, Context.MODE_PRIVATE)
        val localJson =
            """[{"token":"local_tok","lastFourDigits":"1111","cardType":"visa"}]"""
        prefs
            .edit()
            .putString(PaymentMethodRepository.KEY_BACKEND_SCOPE, PaymentMethodStoreScope.currentScope())
            .putString("saved_payment_methods", localJson)
            .apply()
        val releaseGet = CompletableDeferred<Unit>()
        coEvery { authService.getPaymentMethods() } coAnswers {
            releaseGet.await()
            kotlin.Result.success(PaymentMethodListResponse(paymentMethods = emptyList()))
        }
        val repository =
            PaymentMethodRepository(
                authService,
                prefs,
                ownerSecret,
                hostedSampleBackend = false,
            )
        val viewModel =
            BasicCheckoutViewModel(
                context,
                Spreedly(),
                skipAutoInitializeSdk = true,
                repositoryOverride = repository,
            )

        viewModel.loadSavedPaymentMethods()
        advanceUntilIdle()

        assertEquals("local_tok", viewModel.savedPaymentMethods.value.single().token)
        releaseGet.complete(Unit)
        advanceUntilIdle()
        assertTrue(viewModel.savedPaymentMethods.value.isEmpty())
    }

    @Test
    fun `loadSavedPaymentMethods should GET custom backend list on open`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_remote",
                paymentMethodType = "credit_card",
                lastFourDigits = "4242",
                cardType = "visa",
            )
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(PaymentMethodListResponse(paymentMethods = listOf(pm)))
        val repository =
            PaymentMethodRepository(
                authService,
                context.getSharedPreferences(PaymentMethodRepository.PREFS_NAME, Context.MODE_PRIVATE),
                ownerSecret,
                hostedSampleBackend = false,
            )
        val viewModel =
            BasicCheckoutViewModel(
                context,
                Spreedly(),
                skipAutoInitializeSdk = true,
                repositoryOverride = repository,
            )

        viewModel.loadSavedPaymentMethods()

        assertEquals(1, viewModel.savedPaymentMethods.value.size)
        assertEquals("tok_remote", viewModel.savedPaymentMethods.value.first().token)
        coVerify(exactly = 1) { authService.getPaymentMethods() }
    }

    @Test
    fun `loadSavedPaymentMethods should not GET list on hosted sample backend`() = runTest {
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(PaymentMethodListResponse(paymentMethods = emptyList()))
        val repository =
            PaymentMethodRepository(
                authService,
                context.getSharedPreferences(PaymentMethodRepository.PREFS_NAME, Context.MODE_PRIVATE),
                ownerSecret,
                hostedSampleBackend = true,
            )
        val viewModel =
            BasicCheckoutViewModel(
                context,
                Spreedly(),
                skipAutoInitializeSdk = true,
                repositoryOverride = repository,
            )

        viewModel.loadSavedPaymentMethods()

        coVerify(exactly = 0) { authService.getPaymentMethods() }
    }

    @Test
    fun `loadSavedPaymentMethods should GET again after custom retain refresh`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_after_retain",
                paymentMethodType = "credit_card",
                lastFourDigits = "9999",
                cardType = "visa",
            )
        var calls = 0
        coEvery { authService.getPaymentMethods() } coAnswers {
            calls += 1
            if (calls == 1) {
                kotlin.Result.success(PaymentMethodListResponse(paymentMethods = emptyList()))
            } else {
                kotlin.Result.success(PaymentMethodListResponse(paymentMethods = listOf(pm)))
            }
        }
        val repository =
            PaymentMethodRepository(
                authService,
                context.getSharedPreferences(PaymentMethodRepository.PREFS_NAME, Context.MODE_PRIVATE),
                ownerSecret,
                hostedSampleBackend = false,
            )
        val viewModel =
            BasicCheckoutViewModel(
                context,
                Spreedly(),
                skipAutoInitializeSdk = true,
                repositoryOverride = repository,
            )

        viewModel.loadSavedPaymentMethods()
        assertEquals(0, viewModel.savedPaymentMethods.value.size)

        viewModel.loadSavedPaymentMethods()
        assertEquals("tok_after_retain", viewModel.savedPaymentMethods.value.single().token)
        coVerify(exactly = 2) { authService.getPaymentMethods() }
    }

    @Test
    fun `loadSavedPaymentMethods should unlock legacy awaiting sync on custom backend`() = runTest {
        val prefs = context.getSharedPreferences(PaymentMethodRepository.PREFS_NAME, Context.MODE_PRIVATE)
        val legacyJson =
            """[{"token":"legacy_tok","lastFourDigits":"1111","cardType":"visa"}]"""
        prefs.edit().putString("saved_payment_methods", legacyJson).apply()

        val pm =
            BackendPaymentMethod(
                token = "legacy_tok",
                paymentMethodType = "credit_card",
                lastFourDigits = "1111",
                cardType = "visa",
            )
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(PaymentMethodListResponse(paymentMethods = listOf(pm)))

        val repository =
            PaymentMethodRepository(
                authService,
                prefs,
                ownerSecret,
                hostedSampleBackend = false,
            )
        assertTrue(repository.getSavedPaymentMethods().isEmpty())

        val viewModel =
            BasicCheckoutViewModel(
                context,
                Spreedly(),
                skipAutoInitializeSdk = true,
                repositoryOverride = repository,
            )
        viewModel.loadSavedPaymentMethods()

        assertEquals("legacy_tok", viewModel.savedPaymentMethods.value.single().token)
        coVerify(exactly = 1) { authService.getPaymentMethods() }
    }

    @Test
    fun `loadSavedPaymentMethods after delete should not restore custom backend card`() = runTest {
        val pm =
            BackendPaymentMethod(
                token = "tok_remote",
                paymentMethodType = "credit_card",
                lastFourDigits = "4242",
                cardType = "visa",
            )
        coEvery { authService.getPaymentMethods() } returns
            kotlin.Result.success(PaymentMethodListResponse(paymentMethods = listOf(pm)))
        val repository =
            PaymentMethodRepository(
                authService,
                context.getSharedPreferences(PaymentMethodRepository.PREFS_NAME, Context.MODE_PRIVATE),
                ownerSecret,
                hostedSampleBackend = false,
            )
        val viewModel =
            BasicCheckoutViewModel(
                context,
                Spreedly(),
                skipAutoInitializeSdk = true,
                repositoryOverride = repository,
            )

        viewModel.loadSavedPaymentMethods()
        assertEquals(1, viewModel.savedPaymentMethods.value.size)

        viewModel.deleteSavedPaymentMethod("tok_remote")
        viewModel.loadSavedPaymentMethods()

        assertTrue(viewModel.savedPaymentMethods.value.isEmpty())
    }
}
package com.spreedly.example

import androidx.activity.ComponentActivity
import com.spreedly.example.models.SavedPaymentMethod
import com.spreedly.example.repository.PaymentMethodRepository
import io.mockk.coEvery
import kotlinx.coroutines.CancellationException
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class JavaSavedPaymentMethodsHelperTest {
    private val syncedCard =
        SavedPaymentMethod(
            token = "tok_sync",
            lastFourDigits = "4242",
            cardType = "visa",
        )

    @Test
    fun `refreshOnRecacheEntry should present local cache before network sync`() {
        val repository = mockk<PaymentMethodRepository>()
        val localOnly =
            SavedPaymentMethod(token = "local", lastFourDigits = "9999", cardType = "visa")
        var callbackCount = 0
        every { repository.getSavedPaymentMethods() } returnsMany
            listOf(
                listOf(localOnly),
                listOf(syncedCard),
            )
        coEvery { repository.fetchAndSyncPaymentMethods() } returns Result.success(listOf(syncedCard))

        val latch = CountDownLatch(2)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().start().resume().get()

        JavaSavedPaymentMethodsHelper.refreshOnRecacheEntry(
            activity,
            repository,
            { methods ->
                callbackCount++
                if (callbackCount == 1) {
                    assertEquals(localOnly, methods.single())
                }
                latch.countDown()
            },
            null,
        )

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        coVerify(exactly = 1) { repository.fetchAndSyncPaymentMethods() }
        verify(atLeast = 1) { repository.getSavedPaymentMethods() }
        verify(exactly = 0) { repository.initializeMockDataIfEmpty() }
    }

    @Test
    fun `refreshOnRecacheEntry should not seed mocks when sync fails while awaiting backend`() {
        val repository = mockk<PaymentMethodRepository>()
        coEvery { repository.fetchAndSyncPaymentMethods() } returns Result.failure(IllegalStateException("network"))
        every { repository.getSavedPaymentMethods() } returns emptyList()

        val latch = CountDownLatch(1)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().start().resume().get()

        JavaSavedPaymentMethodsHelper.refreshOnRecacheEntry(
            activity,
            repository,
            { latch.countDown() },
            null,
        )

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        verify(exactly = 0) { repository.initializeMockDataIfEmpty() }
    }

    @Test
    fun `refreshOnRecacheEntry should seed mocks only after successful empty sync`() {
        val repository = mockk<PaymentMethodRepository>()
        coEvery { repository.fetchAndSyncPaymentMethods() } returns Result.success(emptyList())
        every { repository.initializeMockDataIfEmpty() } returns Unit
        every { repository.getSavedPaymentMethods() } returns emptyList()

        val latch = CountDownLatch(1)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().start().resume().get()

        JavaSavedPaymentMethodsHelper.refreshOnRecacheEntry(
            activity,
            repository,
            { latch.countDown() },
            null,
        )

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        verify(exactly = 1) { repository.initializeMockDataIfEmpty() }
    }

    @Test
    fun `refreshOnRecacheEntry should surface sanitized error when sync throws`() {
        val repository = mockk<PaymentMethodRepository>()
        every { repository.getSavedPaymentMethods() } returns emptyList()
        coEvery { repository.fetchAndSyncPaymentMethods() } throws IllegalStateException("broken row")

        val syncErrors = mutableListOf<String>()
        val latch = CountDownLatch(1)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().start().resume().get()

        JavaSavedPaymentMethodsHelper.refreshOnRecacheEntry(
            activity,
            repository,
            { latch.countDown() },
            { syncErrors.add(it) },
        )

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertEquals(1, syncErrors.size)
        assertFalse(syncErrors.single().contains("broken row"))
    }

    @Test
    fun `refreshOnRecacheEntry should not expose raw backend errors on sync failure`() {
        val repository = mockk<PaymentMethodRepository>()
        val sensitive = "GET failed secret_token_xyz"
        coEvery { repository.fetchAndSyncPaymentMethods() } returns
            Result.failure(IllegalStateException(sensitive))
        every { repository.getSavedPaymentMethods() } returns emptyList()

        val syncErrors = mutableListOf<String>()
        val latch = CountDownLatch(1)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().start().resume().get()

        JavaSavedPaymentMethodsHelper.refreshOnRecacheEntry(
            activity,
            repository,
            { latch.countDown() },
            { syncErrors.add(it) },
        )

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertEquals(1, syncErrors.size)
        assertFalse(syncErrors.single().contains("secret_token_xyz"))
        assertTrue(syncErrors.single().contains("IllegalStateException"))
    }

    @Test
    fun `refreshOnRecacheEntry should not invoke sync failure callback on cancellation`() {
        val repository = mockk<PaymentMethodRepository>()
        every { repository.getSavedPaymentMethods() } returns emptyList()
        coEvery { repository.fetchAndSyncPaymentMethods() } throws CancellationException()

        val syncErrors = mutableListOf<String>()
        val latch = CountDownLatch(1)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().start().resume().get()

        JavaSavedPaymentMethodsHelper.refreshOnRecacheEntry(
            activity,
            repository,
            { latch.countDown() },
            { syncErrors.add(it) },
        )

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertTrue(syncErrors.isEmpty())
    }
}
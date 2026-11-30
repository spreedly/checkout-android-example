package com.spreedly.example.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.spreedly.example.AuthService
import com.spreedly.example.models.SavedPaymentMethod
import com.spreedly.example.samplebackend.SampleAppOwnerSecret
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class PaymentMethodRepositoryConcurrencyTest {
    private lateinit var context: Context
    private lateinit var repositoryA: PaymentMethodRepository
    private lateinit var repositoryB: PaymentMethodRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("spreedly_saved_payment_methods", Context.MODE_PRIVATE).edit().clear().apply()
        val owner = SampleAppOwnerSecret.from(context)
        repositoryA = PaymentMethodRepository(AuthService(), context.getSharedPreferences("spreedly_saved_payment_methods", Context.MODE_PRIVATE), owner)
        repositoryB = PaymentMethodRepository(AuthService(), context.getSharedPreferences("spreedly_saved_payment_methods", Context.MODE_PRIVATE), owner)
    }

    @Test(timeout = 15_000)
    fun `concurrent savePaymentMethod should keep both cards`() {
        // Given two repositories sharing the same prefs (as ViewModels might)
        val cardA =
            SavedPaymentMethod(token = "tok_a", lastFourDigits = "1111", cardType = "visa")
        val cardB =
            SavedPaymentMethod(token = "tok_b", lastFourDigits = "2222", cardType = "visa")
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)

        try {
            // When both saves start together
            val futureA =
                pool.submit {
                    start.await()
                    repositoryA.savePaymentMethod(cardA)
                }
            val futureB =
                pool.submit {
                    start.await()
                    repositoryB.savePaymentMethod(cardB)
                }
            start.countDown()
            futureA.get(5, TimeUnit.SECONDS)
            futureB.get(5, TimeUnit.SECONDS)

            // Then both tokens remain in the local list
            val saved = repositoryA.getSavedPaymentMethods()
            assertEquals(2, saved.size)
            assertEquals(setOf("tok_a", "tok_b"), saved.map { it.token }.toSet())
        } finally {
            pool.shutdownNow()
        }
    }
}
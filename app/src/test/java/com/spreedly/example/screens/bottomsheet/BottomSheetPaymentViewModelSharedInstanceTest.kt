package com.spreedly.example.screens.bottomsheet

import androidx.test.core.app.ApplicationProvider
import com.spreedly.sdk.Spreedly
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class BottomSheetPaymentViewModelSharedInstanceTest {
    private fun viewModel() = BottomSheetPaymentViewModel(ApplicationProvider.getApplicationContext())

    @Test
    fun `should keep its instance when it is still the shared one`() {
        // Given
        val viewModel = viewModel()
        val before = viewModel.sdk

        // When
        viewModel.onScreenEntered()

        // Then
        assertSame(before, viewModel.sdk)
        assertSame(before, Spreedly.getInstance())
    }

    @Test
    fun `should take back the shared instance when another screen created one`() {
        // Given
        val viewModel = viewModel()
        val before = viewModel.sdk
        val other = Spreedly()
        assertSame(other, Spreedly.getInstance())

        // When
        viewModel.onScreenEntered()

        // Then
        assertNotSame(before, viewModel.sdk)
        assertNotSame(other, viewModel.sdk)
        assertSame(viewModel.sdk, Spreedly.getInstance())
    }

    @Test
    fun `should publish the new instance to the screen when it replaces the old one`() {
        // Given
        val viewModel = viewModel()
        Spreedly()

        // When
        viewModel.onScreenEntered()

        // Then
        assertSame(viewModel.sdk, viewModel.sdkState.value)
    }

    @Test
    fun `should start with no token and no processing after entering the screen`() {
        // Given
        val viewModel = viewModel()
        Spreedly()

        // When
        viewModel.onScreenEntered()

        // Then
        assertEquals("", viewModel.token.value)
        assertEquals(false, viewModel.isProcessing.value)
    }
}

package com.spreedly.example.screens.bottomsheet

import org.junit.Assert.assertEquals
import org.junit.Test

class BottomSheetGooglePayOwnerWiringTest {
    @Test
    fun `demoGooglePayWalletConfig should merge sample_app_owner for staging retain`() {
        val ownerHash = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val config = demoGooglePayWalletConfig(mapOf("sample_app_owner" to ownerHash))

        assertEquals(ownerHash, config.metadata["sample_app_owner"])
    }
}
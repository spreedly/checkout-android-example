package com.spreedly.example.api

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DemoBackendOriginMatchTest {
    private val badEscapeHost = "https://" + "backend.example.test" + "/%zz"
    private val invalidPortHost = "https://" + "backend.example.test" + ":99999"

    @Test
    fun `toDemoBackendOriginHttpUrl should return null for malformed URL without throwing`() {
        assertNull(badEscapeHost.toDemoBackendOriginHttpUrl())
        assertNull(invalidPortHost.toDemoBackendOriginHttpUrl())
    }

    @Test
    fun `demoBackendBaseUrlMatchesConfiguredOrigin should return false for malformed URL`() {
        assertFalse(demoBackendBaseUrlMatchesConfiguredOrigin(badEscapeHost))
    }

    @Test
    fun `matchesConfiguredDemoBackendOrigin should accept bracketed IPv6 origin`() {
        val configured = "https://[2001:db8::1]"
        val request = "https://[2001:db8::1]/api/v1/payment_methods".toHttpUrl()
        assertTrue(request.matchesConfiguredDemoBackendOrigin(configured, debugBuild = true))
    }
}
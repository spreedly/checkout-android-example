package com.spreedly.example.api

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoBackendBasicAuthScopeTest {

    @Test
    fun `matchesConfiguredDemoBackendOrigin should accept exact configured https origin`() {
        val base = "https://backend.example.test"
        val url = "$base/api/v1/auth/params".toHttpUrlOrNull()!!
        assertTrue(url.matchesConfiguredDemoBackendOrigin(base, debugBuild = true))
    }

    @Test
    fun `matchesConfiguredDemoBackendOrigin should reject lookalike host`() {
        val base = "https://backend.example.test"
        val url = "https://backend.example.test.evil.example/api".toHttpUrlOrNull()!!
        assertFalse(url.matchesConfiguredDemoBackendOrigin(base, debugBuild = true))
    }

    @Test
    fun `matchesConfiguredDemoBackendOrigin should reject alternate merchant host`() {
        val url = "https://other-merchant.example/api".toHttpUrlOrNull()!!
        assertFalse(url.matchesConfiguredDemoBackendOrigin("https://backend.example.test", debugBuild = true))
    }

    @Test
    fun `matchesConfiguredDemoBackendOrigin should reject cleartext when configured base is https`() {
        val url = "http://backend.example.test/api".toHttpUrlOrNull()!!
        assertFalse(url.matchesConfiguredDemoBackendOrigin("https://backend.example.test", debugBuild = true))
    }

    @Test
    fun `matchesConfiguredDemoBackendOrigin should reject http even in debug builds`() {
        val base = "http://10.0.2.2:8080"
        val url = "$base/api".toHttpUrlOrNull()!!
        assertFalse(url.matchesConfiguredDemoBackendOrigin(base, debugBuild = true))
        assertFalse(url.matchesConfiguredDemoBackendOrigin(base, debugBuild = false))
    }
}
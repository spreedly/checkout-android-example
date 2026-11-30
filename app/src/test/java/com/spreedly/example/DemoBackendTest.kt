package com.spreedly.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoBackendTest {

    @Test
    fun `should return the URL unchanged when it has a scheme and host`() {
        assertEquals("https://backend.example.test", DemoBackend.validate("https://backend.example.test"))
    }

    @Test
    fun `should accept the value when the scheme is upper case`() {
        assertEquals("HTTPS://backend.example.test", DemoBackend.validate("HTTPS://backend.example.test/"))
        assertEquals("Http://10.0.2.2:8080/demo", DemoBackend.validate("Http://10.0.2.2:8080/demo"))
    }

    @Test
    fun `should drop a trailing slash and surrounding whitespace when the value has a path`() {
        assertEquals("http://10.0.2.2:8080/demo", DemoBackend.validate(" http://10.0.2.2:8080/demo/ "))
    }

    @Test
    fun `should reject the value with a hint to set demoBackendUrl when it is empty`() {
        val error = assertThrows(DemoBackendConfigurationException::class.java) { DemoBackend.validate("") }
        assertTrue(error.message.orEmpty().contains("demoBackendUrl"))
    }

    @Test
    fun `should reject the value when it has no scheme`() {
        assertThrows(DemoBackendConfigurationException::class.java) { DemoBackend.validate("backend.example.test") }
    }

    @Test
    fun `should reject the value when it has a scheme but no host`() {
        assertThrows(DemoBackendConfigurationException::class.java) { DemoBackend.validate("https://") }
    }

    @Test
    fun `should reject the value when it has user info`() {
        assertThrows(DemoBackendConfigurationException::class.java) {
            DemoBackend.validate("https://user:secret@backend.example.test")
        }
        assertThrows(DemoBackendConfigurationException::class.java) {
            DemoBackend.validate("https://user@backend.example.test/demo")
        }
    }

    @Test
    fun `should not echo the value in the error when it has user info`() {
        val error = assertThrows(DemoBackendConfigurationException::class.java) {
            DemoBackend.validate("https://user:secret@backend.example.test")
        }
        assertTrue(!error.message.orEmpty().contains("secret"))
    }

    @Test
    fun `should reject the value when the port is not a number`() {
        assertThrows(DemoBackendConfigurationException::class.java) { DemoBackend.validate("https://backend.example.test:abc") }
        assertThrows(DemoBackendConfigurationException::class.java) { DemoBackend.validate("https://backend.example.test:") }
        assertThrows(DemoBackendConfigurationException::class.java) { DemoBackend.validate("https://backend.example.test:123456") }
    }

    @Test
    fun `should accept the value when the host has a numeric port or is an address`() {
        assertEquals("http://10.0.2.2:8080", DemoBackend.validate("http://10.0.2.2:8080"))
        assertEquals("http://localhost:3000/demo", DemoBackend.validate("http://localhost:3000/demo/"))
        assertEquals("https://[::1]:8443/demo", DemoBackend.validate("https://[::1]:8443/demo"))
    }

    @Test
    fun `should accept plain http when the host is local and cleartext is allowed`() {
        listOf(
            "http://localhost:3000",
            "http://dev.localhost",
            "http://127.0.0.1:8080",
            "http://10.0.2.2:8080",
            "http://192.168.1.20:3000/demo",
            "http://172.16.0.5",
            "http://172.31.255.1",
            "http://[::1]:8080",
            "http://my-mac.local:3000",
            "HTTP://LOCALHOST:3000",
        ).forEach { url ->
            assertEquals(url, DemoBackend.validate(url, allowLocalCleartext = true))
        }
    }

    @Test
    fun `should reject plain http when the host is not local`() {
        listOf(
            "http://backend.example.test",
            "http://8.8.8.8",
            "http://172.32.0.1",
            "http://172.15.0.1",
            "http://192.169.1.1",
            "http://[2001:db8::1]",
            "http://localhost.example.test",
            "http://10.0.2.2.example.test",
            "http://10.0.2",
            "http://300.1.1.1",
        ).forEach { url ->
            val error = assertThrows(url, DemoBackendConfigurationException::class.java) {
                DemoBackend.validate(url, allowLocalCleartext = true)
            }
            assertTrue(error.message.orEmpty().contains("https"))
        }
    }

    @Test
    fun `should reject plain http for a local host when cleartext is not allowed`() {
        val error = assertThrows(DemoBackendConfigurationException::class.java) {
            DemoBackend.validate("http://10.0.2.2:8080", allowLocalCleartext = false)
        }
        assertTrue(error.message.orEmpty().contains("https"))
    }

    @Test
    fun `should accept https for any host whether or not cleartext is allowed`() {
        assertEquals("https://backend.example.test", DemoBackend.validate("https://backend.example.test", allowLocalCleartext = false))
        assertEquals("HTTPS://backend.example.test", DemoBackend.validate("HTTPS://backend.example.test", allowLocalCleartext = true))
    }

    @Test
    fun `should reject the value when it has a query or a fragment`() {
        assertThrows(DemoBackendConfigurationException::class.java) {
            DemoBackend.validate("https://backend.example.test?x=1")
        }
        assertThrows(DemoBackendConfigurationException::class.java) {
            DemoBackend.validate("https://backend.example.test#x")
        }
    }

    @Test
    fun `should append the path to the base URL when the base URL has a path prefix`() {
        assertEquals(
            "https://backend.example.test/demo/api/v1/auth/params",
            DemoBackend.url("/api/v1/auth/params", "https://backend.example.test/demo/"),
        )
    }

    @Test
    fun `should reject the path when it has no leading slash`() {
        assertThrows(IllegalArgumentException::class.java) {
            DemoBackend.url("api/v1/auth/params", "https://backend.example.test")
        }
    }

    @Test
    fun `should reject the endpoint URL when the base URL is malformed`() {
        assertThrows(DemoBackendConfigurationException::class.java) { DemoBackend.url("/api/v1/auth/params", "") }
    }

    @Test
    fun `demoBackendConfigurationMessage should return the hint when thrown directly`() {
        val error = DemoBackendConfigurationException("Set demoBackendUrl (scheme and host) in app/build.gradle.kts")

        assertEquals(error.message, error.demoBackendConfigurationMessage("fallback"))
    }

    @Test
    fun `demoBackendConfigurationMessage should return the hint when wrapped by another exception`() {
        val error = DemoBackendConfigurationException("Set demoBackendUrl (scheme and host) in app/build.gradle.kts")
        val wrapped = RuntimeException("wrapped", error)

        assertEquals(error.message, wrapped.demoBackendConfigurationMessage("fallback"))
    }

    @Test
    fun `demoBackendConfigurationMessage should return the fallback when the exception is unrelated`() {
        assertEquals("fallback", RuntimeException("network down").demoBackendConfigurationMessage("fallback"))
    }

    @Test
    fun `demoBackendConfigurationMessage should return the fallback when a cause chain cycles`() {
        val a = RuntimeException("a")
        val b = RuntimeException("b", a)
        a.initCause(b)

        assertEquals("fallback", b.demoBackendConfigurationMessage("fallback"))
    }
}

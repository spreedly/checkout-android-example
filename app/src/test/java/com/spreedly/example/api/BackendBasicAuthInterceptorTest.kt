package com.spreedly.example.api

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.nio.charset.StandardCharsets
import java.util.Base64
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendBasicAuthInterceptorTest {

    @Test
    fun `basicAuthHeader should return null when user or password is blank`() {
        assertNull(basicAuthHeader("", "secret"))
        assertNull(basicAuthHeader("user", ""))
        assertNull(basicAuthHeader("  ", "secret"))
    }

    @Test
    fun `basicAuthHeader should return Basic credentials when both are set`() {
        val header = basicAuthHeader("demo-user", "demo-pass")
        assertNotNull(header)
        assertTrue(header!!.startsWith("Basic "))
    }

    @Test
    fun `basicAuthHeader should preserve non Latin1 password bytes as utf8`() {
        val password = "päss✓"
        val header = basicAuthHeader("demo-user", password)
        assertNotNull(header)
        val decoded = decodeBasicCredentials(header!!)
        assertEquals("demo-user:$password", decoded)
    }

    @Test
    fun `intercept should proceed without Authorization when credentials are blank`() {
        val interceptor = BackendBasicAuthCredentialsInterceptor({ "" }, { "secret" }, includeAuth = { true })
        val request = Request.Builder().url("https://backend.example.test/api").build()
        val chain = mockk<Interceptor.Chain>()
        val captured = slot<Request>()
        every { chain.request() } returns request
        every { chain.proceed(capture(captured)) } returns emptyResponse(request)

        interceptor.intercept(chain)

        assertNull(captured.captured.header("Authorization"))
    }

    @Test
    fun `intercept should not add Authorization when request host does not match demo backend`() {
        val configured = "https://backend.example.test"
        val interceptor = BackendBasicAuthCredentialsInterceptor(
            user = { "demo-user" },
            password = { "demo-pass" },
            includeAuth = { url -> url.matchesConfiguredDemoBackendOrigin(configured, debugBuild = true) },
        )
        val request = Request.Builder().url("https://other-merchant.example/api").build()
        val chain = mockk<Interceptor.Chain>()
        val captured = slot<Request>()
        every { chain.request() } returns request
        every { chain.proceed(capture(captured)) } returns emptyResponse(request)

        interceptor.intercept(chain)

        assertNull(captured.captured.header("Authorization"))
    }

    @Test
    fun `intercept should not add Authorization for cleartext http even when origin would match`() {
        val configured = "http://10.0.2.2:8080"
        val interceptor = BackendBasicAuthCredentialsInterceptor(
            user = { "demo-user" },
            password = { "demo-pass" },
            includeAuth = { url -> url.matchesConfiguredDemoBackendOrigin(configured, debugBuild = true) },
        )
        val request = Request.Builder().url("http://10.0.2.2:8080/api/v1/auth/params").build()
        val chain = mockk<Interceptor.Chain>()
        val captured = slot<Request>()
        every { chain.request() } returns request
        every { chain.proceed(capture(captured)) } returns emptyResponse(request)

        interceptor.intercept(chain)

        assertNull(captured.captured.header("Authorization"))
    }

    @Test
    fun `intercept should add Authorization when credentials and request match configured demo origin`() {
        val configured = "https://backend.example.test"
        val interceptor = BackendBasicAuthCredentialsInterceptor(
            user = { "demo-user" },
            password = { "demo-pass" },
            includeAuth = { url -> url.matchesConfiguredDemoBackendOrigin(configured, debugBuild = true) },
        )
        val request = Request.Builder().url("https://backend.example.test/api/v1/auth/params").build()
        val chain = mockk<Interceptor.Chain>()
        val captured = slot<Request>()
        every { chain.request() } returns request
        every { chain.proceed(capture(captured)) } returns emptyResponse(request)

        interceptor.intercept(chain)

        assertEquals(basicAuthHeader("demo-user", "demo-pass"), captured.captured.header("Authorization"))
    }

    @Test
    fun `intercept should add Authorization when both credentials are set and origin matches`() {
        val interceptor = BackendBasicAuthCredentialsInterceptor(
            user = { "demo-user" },
            password = { "demo-pass" },
            includeAuth = { _ -> true },
        )
        val request = Request.Builder().url("https://backend.example.test/api").build()
        val chain = mockk<Interceptor.Chain>()
        val captured = slot<Request>()
        every { chain.request() } returns request
        every { chain.proceed(capture(captured)) } returns emptyResponse(request)

        interceptor.intercept(chain)

        assertEquals(basicAuthHeader("demo-user", "demo-pass"), captured.captured.header("Authorization"))
    }

    private fun decodeBasicCredentials(header: String): String {
        val encoded = header.removePrefix("Basic ").trim()
        val bytes = Base64.getDecoder().decode(encoded)
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun emptyResponse(request: Request): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .build()
}
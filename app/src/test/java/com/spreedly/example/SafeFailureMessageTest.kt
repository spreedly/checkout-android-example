package com.spreedly.example

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeFailureMessageTest {
    private suspend fun rejectedRequest(): Throwable {
        val client = HttpClient(MockEngine) {
            engine {
                addHandler { respond(content = "secret server text", status = HttpStatusCode.InternalServerError) }
            }
            expectSuccess = true
        }
        return runCatching { client.get("https://backend.example.test/api/v1/auth/params") }.exceptionOrNull()!!
    }

    @Test
    fun `should give only the status for a rejected request`() = runTest {
        // Given a request the backend rejected: the exception's own text carries the request URL and the response text
        val error = rejectedRequest()
        assertTrue(error.message!!.contains("secret server text"))
        assertTrue(error.message!!.contains("backend.example.test"))

        // When
        val message = error.safeFailureMessage("fallback")

        // Then neither reaches a log or a screen
        assertEquals("Request failed with status 500", message)
        assertFalse(message.contains("secret server text"))
        assertFalse(message.contains("backend.example.test"))
    }

    @Test
    fun `should give only the status when a caller wrapped the rejected request`() = runTest {
        // Given the wrapper the Java screens receive: the message is copied and the cause is kept
        val error = rejectedRequest()
        val wrapped = Exception(error.message, error)

        // Then the status still comes from the cause, not from the copied text
        assertEquals("Request failed with status 500", wrapped.safeFailureMessage("fallback"))
    }

    @Test
    fun `should not echo the message of a failure it does not know`() {
        // Given a failure whose message carries something that must not reach a screen or a log
        val error = IllegalStateException("auth failed for token tok_example_secret")

        // Then only its class name is shown, with the fallback
        val message = error.safeFailureMessage("fallback")
        assertEquals("fallback (IllegalStateException)", message)
        assertFalse(message.contains("tok_example_secret"))
    }

    @Test
    fun `should name the innermost cause of a wrapped failure and not copy the wrapper's message`() {
        // Given the wrapper the Java screens receive: it copies the message and keeps the cause
        val cause = IllegalArgumentException("inner tok_example_secret")
        val wrapped = Exception(cause.message, cause)

        // Then
        val message = wrapped.safeFailureMessage("fallback")
        assertEquals("fallback (IllegalArgumentException)", message)
        assertFalse(message.contains("tok_example_secret"))
    }

    @Test
    fun `should show the fallback and class name for a failure without a message`() {
        assertEquals("fallback (IllegalStateException)", IllegalStateException().safeFailureMessage("fallback"))
    }

    private suspend fun authParamsFailure(body: String): Throwable {
        val client = HttpClient(MockEngine) {
            engine {
                addHandler {
                    respond(
                        content = body,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            expectSuccess = true
        }
        return AuthService(client, "https://backend.example.test").getAuthParams().exceptionOrNull()!!
    }

    @Test
    fun `should not show the signing values that a decode failure of the auth answer quotes`() = runTest {
        // Given a 200 answer with a wrong-typed field, and an HTML page: kotlinx.serialization quotes the input
        val wrongType = authParamsFailure(
            """{"nonce":"NONCE-VALUE-123","signature":"SIGNATURE-VALUE-456","timestamp":"x","certificateToken":"c"}""",
        )
        val html = authParamsFailure("<html>NONCE-VALUE-123 gateway error</html>")
        assertTrue(wrongType.message!!.contains("NONCE-VALUE-123"))
        assertTrue(html.message!!.contains("NONCE-VALUE-123"))

        // Then neither the nonce nor the signature reaches a screen or a log
        listOf(wrongType, html).forEach { error ->
            val message = error.safeFailureMessage("fallback")
            assertFalse(message.contains("NONCE-VALUE-123"))
            assertFalse(message.contains("SIGNATURE-VALUE-456"))
            assertTrue(message.startsWith("fallback ("))
        }
    }

    @Test
    fun `should keep the setup hint of a demo backend configuration failure`() {
        val hint = DemoBackendConfigurationException("Set demoBackendUrl")

        assertEquals("Set demoBackendUrl", Exception(hint.message, hint).safeFailureMessage("fallback"))
    }
}

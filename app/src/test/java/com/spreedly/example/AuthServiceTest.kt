package com.spreedly.example

import com.spreedly.example.models.SpreedlyRetainTransactionResponse
import com.spreedly.sdk.models.AuthParamsResponse
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthServiceTest {
    private fun mockClient(respondJson: String, status: HttpStatusCode = HttpStatusCode.OK): HttpClient =
        HttpClient(MockEngine) {
            engine {
                addHandler {
                    respond(
                        content = respondJson,
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            with(AuthService) { configureDemoClient() }
        }

    @Test
    fun `getAuthParams should parse successful response`() = runTest {
        val json = """{"nonce":"abc","signature":"sig","certificateToken":"cert","timestamp":123}"""
        val service = AuthService(mockClient(json), BASE_URL)

        val result = service.getAuthParams()

        assertTrue(result.isSuccess)
        val data = result.getOrThrow()
        assertEquals("abc", data.nonce)
        assertEquals("sig", data.signature)
        assertEquals("cert", data.certificateToken)
        assertEquals(123L, data.timestamp)
    }

    @Test
    fun `getAuthParams should return failure on server error`() = runTest {
        val service = AuthService(mockClient("{}", HttpStatusCode.InternalServerError), BASE_URL)

        val result = service.getAuthParams()

        assertTrue(result.isFailure)
        assertNotNull(result.exceptionOrNull())
    }

    @Test
    fun `getPaymentMethods should parse successful response for custom backends`() = runTest {
        val json = """{"payment_methods":[],"count":0}"""
        val service = AuthService(mockClient(json), BASE_URL)

        val result = service.getPaymentMethods()

        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().paymentMethods.isEmpty())
    }

    @Test
    fun `retainPaymentMethod should send owner_secret in PUT body`() = runTest {
        val ownerUuid = SampleOwnerTestFixtures.newHostedOwnerUuid()
        var capturedBody: String? = null
        val client = HttpClient(MockEngine) {
            engine {
                addHandler { request ->
                    if (request.method == HttpMethod.Put) {
                        capturedBody = (request.body as TextContent).text
                    }
                    respond(
                        content = """{"transaction":{"payment_method":{"token":"tok_123","payment_method_type":"credit_card"}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            with(AuthService) { configureDemoClient() }
        }
        val service = AuthService(client, BASE_URL)

        val result = service.retainPaymentMethod("tok_123", ownerUuid)

        assertTrue(result.isSuccess)
        assertTrue(capturedBody?.contains("\"owner_secret\"") == true)
        assertTrue(capturedBody?.contains(ownerUuid) == true)
    }

    @Test
    fun `retainPaymentMethodLegacy should PUT without owner secret body`() = runTest {
        var capturedBody: String? = null
        val client = HttpClient(MockEngine) {
            engine {
                addHandler { request ->
                    if (request.method == HttpMethod.Put) {
                        capturedBody = request.body.toString()
                    }
                    respond(
                        content = """{"success":true}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            with(AuthService) { configureDemoClient() }
        }
        val service = AuthService(client, BASE_URL)

        val result = service.retainPaymentMethodLegacy("tok_123")

        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().success)
        assertTrue(capturedBody == null || !capturedBody!!.contains("owner_secret"))
    }

    @Test
    fun `retainPaymentMethod should parse Spreedly transaction response`() = runTest {
        val json =
            """
            {
              "transaction": {
                "payment_method": {
                  "token": "tok_123",
                  "payment_method_type": "credit_card",
                  "last_four_digits": "4242",
                  "card_type": "visa"
                }
              }
            }
            """.trimIndent()
        val service = AuthService(mockClient(json), BASE_URL)

        val result = service.retainPaymentMethod("tok_123", SampleOwnerTestFixtures.newHostedOwnerUuid())

        assertTrue(result.isSuccess)
        assertEquals("tok_123", result.getOrThrow().transaction?.paymentMethod?.token)
    }

    @Test
    fun `the app client setup should turn an error status into a failure even when the body decodes`() = runTest {
        // Given the setup the app's client uses, on a mock engine that answers 500 with a body that would decode as a
        // retained payment method, so only the status check can make this a failure
        val client = HttpClient(MockEngine) {
            engine {
                addHandler {
                    respond(
                        content = """{"success":true}""",
                        status = HttpStatusCode.InternalServerError,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            with(AuthService) { configureDemoClient() }
        }

        // When
        val result = AuthService(client, BASE_URL).retainPaymentMethod("tok_1", "secret")

        // Then the call fails on the status instead of reading the error body as a successful retain
        val failure = result.exceptionOrNull()
        assertTrue(failure is ResponseException)
        assertEquals(HttpStatusCode.InternalServerError, (failure as ResponseException).response.status)
    }

    @Test
    fun `retainPaymentMethod should succeed when transaction is absent but decodes`() = runTest {
        val service = AuthService(mockClient("{}"), BASE_URL)

        val result = service.retainPaymentMethod("tok_123", "secret")

        assertTrue(result.isSuccess)
        assertEquals(null, result.getOrThrow().transaction)
    }

    @Test
    fun `retainPaymentMethod should return failure on server error`() = runTest {
        val service = AuthService(mockClient("{}", HttpStatusCode.BadRequest), BASE_URL)

        val result = service.retainPaymentMethod("tok_bad", "secret")

        assertTrue(result.isFailure)
    }

    @Test
    fun `AuthService should be instantiable with default client`() {
        val authService = AuthService()
        assertNotNull(authService)
    }

    @Test
    fun `should keep a path prefix in the base URL for every endpoint`() = runTest {
        // Given
        val urls = mutableListOf<String>()
        val service = AuthService(recordingClient(urls), "https://backend.example.test/demo/")

        // When
        service.getAuthParams()
        service.getPaymentMethods()
        service.retainPaymentMethod("tok_1", "secret")

        // Then
        assertEquals(
            listOf(
                "https://backend.example.test/demo/api/v1/auth/params",
                "https://backend.example.test/demo/api/v1/payment_methods",
                "https://backend.example.test/demo/api/v1/payment_methods/tok_1/retain",
            ),
            urls,
        )
    }

    @Test
    fun `should send over https when the base URL scheme is upper case`() = runTest {
        // Given
        val urls = mutableListOf<String>()
        val service = AuthService(recordingClient(urls), "HTTPS://backend.example.test/demo")

        // When
        val result = service.getAuthParams()

        // Then
        assertTrue(result.isSuccess)
        assertEquals(listOf("https://backend.example.test/demo/api/v1/auth/params"), urls)
    }

    @Test
    fun `should fail without sending when the base URL is not configured`() = runTest {
        // Given
        val urls = mutableListOf<String>()
        val service = AuthService(recordingClient(urls), "")

        // When
        val result = service.getAuthParams()

        // Then
        val error = result.exceptionOrNull()
        assertTrue(error is DemoBackendConfigurationException)
        assertTrue(error?.message.orEmpty().contains("demoBackendUrl"))
        assertEquals(error?.message, error?.demoBackendConfigurationMessage("fallback"))
        assertTrue(urls.isEmpty())
    }

    @Test(expected = CancellationException::class)
    fun `getPaymentMethods should rethrow coroutine cancellation`() = runTest {
        val client =
            HttpClient(MockEngine) {
                engine { addHandler { throw CancellationException("cancelled") } }
                with(AuthService) { configureDemoClient() }
            }
        AuthService(client, BASE_URL).getPaymentMethods()
    }

    private fun recordingClient(urls: MutableList<String>): HttpClient = HttpClient(MockEngine) {
        engine {
            addHandler { request -> record(request, urls) }
        }
        with(AuthService) { configureDemoClient() }
    }

    private fun MockRequestHandleScope.record(request: HttpRequestData, urls: MutableList<String>): HttpResponseData {
        urls += request.url.toString()
        val body = when {
            request.url.encodedPath.endsWith("/auth/params") ->
                """{"nonce":"n","signature":"s","certificateToken":"c","timestamp":1}"""
            request.url.encodedPath.contains("/retain") ->
                """{"transaction":{"payment_method":{"token":"tok_1","payment_method_type":"credit_card","last_four_digits":"4242","card_type":"visa"}}}"""
            else -> "{}"
        }
        return respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
    }

    private companion object {
        const val BASE_URL = "https://backend.example.test"
    }
}

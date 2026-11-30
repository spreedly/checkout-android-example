package com.spreedly.example

import com.spreedly.example.api.installDemoBackendOkHttpEngine
import com.spreedly.example.models.PaymentMethodListResponse
import com.spreedly.example.models.RetainPaymentMethodRequest
import com.spreedly.example.models.RetainPaymentMethodResponse
import com.spreedly.example.models.SpreedlyRetainTransactionResponse
import com.spreedly.sdk.models.AuthParamsResponse
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

/**
 * Service for backend API calls (auth params, payment methods, retention).
 *
 * Accepts [HttpClient] via constructor for testability -- pass a client
 * backed by `MockEngine` in unit tests.
 *
 * @param httpClient Ktor HTTP client; defaults to [createDefaultClient] (OkHttp + HTTPS origin-scoped Basic auth).
 * @param baseUrl Backend base URL; `null` uses `demoBackendUrl` from app/build.gradle.kts.
 *
 * Suspend helpers return [kotlin.Result] for ordinary failures but **rethrow** [CancellationException]
 * so lifecycle cancellation is not reported as a failed backend call.
 */
class AuthService(
    private val httpClient: HttpClient = createDefaultClient(),
    private val baseUrl: String? = null,
) {
    suspend fun getAuthParams(): kotlin.Result<AuthParamsResponse> =
        suspendBackendResult {
            httpClient.get(DemoBackend.url("/api/v1/auth/params", baseUrl)).body<AuthParamsResponse>()
        }

    /**
     * Legacy list endpoint removed from the Spreedly-hosted sample backend; kept for custom merchant backends.
     */
    suspend fun getPaymentMethods(): kotlin.Result<PaymentMethodListResponse> =
        suspendBackendResult {
            httpClient.get(DemoBackend.url("/api/v1/payment_methods", baseUrl)).body<PaymentMethodListResponse>()
        }

    suspend fun retainPaymentMethod(
        paymentMethodToken: String,
        ownerSecret: String,
    ): kotlin.Result<SpreedlyRetainTransactionResponse> =
        suspendBackendResult {
            httpClient.put(DemoBackend.url("/api/v1/payment_methods/$paymentMethodToken/retain", baseUrl)) {
                setBody(RetainPaymentMethodRequest(ownerSecret = ownerSecret))
            }.body<SpreedlyRetainTransactionResponse>()
        }

    /**
     * Legacy retain for custom merchant demo backends (`success` / optional `payment_method` body).
     */
    suspend fun retainPaymentMethodLegacy(
        paymentMethodToken: String,
    ): kotlin.Result<RetainPaymentMethodResponse> =
        suspendBackendResult {
            httpClient.put(DemoBackend.url("/api/v1/payment_methods/$paymentMethodToken/retain", baseUrl))
                .body<RetainPaymentMethodResponse>()
        }

    companion object {
        private suspend inline fun <T> suspendBackendResult(
            crossinline block: suspend () -> T,
        ): kotlin.Result<T> =
            try {
                kotlin.Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                kotlin.Result.failure(e)
            }
        fun createDefaultClient(): HttpClient = HttpClient(OkHttp) {
            installDemoBackendOkHttpEngine()
            configureDemoClient()
        }

        /**
         * JSON and default-request setup shared with unit tests. Does not install Basic auth;
         * [createDefaultClient] and the purchase HTTP clients call [installDemoBackendOkHttpEngine].
         */
        internal fun <T : HttpClientEngineConfig> HttpClientConfig<T>.configureDemoClient() {
            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        isLenient = true
                    },
                )
            }
            defaultRequest {
                contentType(ContentType.Application.Json)
            }
            expectSuccess = true
        }
    }
}

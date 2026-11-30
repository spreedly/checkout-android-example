package com.spreedly.example.api

import android.util.Log
import com.spreedly.sdk.models.TransactionStatusResponse
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess

/**
 * API client for the merchant backend purchase API.
 *
 * Calls the merchant backend which proxies requests to Spreedly Core.
 * Used for 3DS purchase flows and offsite payment purchases.
 *
 * Sample app: [DemoBackendRedirectPolicy] may omit `redirect_url` on `/api/v1/purchase`
 * and legacy `/offsite-purchase` when the omit flag is on and [ServerConfig.baseURL] is the
 * Spreedly-hosted demo host.
 */
class PurchaseAPIClient(
    private val config: ServerConfig,
    private val client: HttpClient = createPurchaseHttpClient("PurchaseAPI"),
) {
    data class ServerConfig(
        val baseURL: String,
    )

    companion object {
        private const val TAG = "PurchaseAPI"
    }

    /**
     * Execute a 3DS purchase through the merchant backend.
     *
     * **Endpoint:** `POST {baseURL}/api/v1/purchase`
     *
     * @param paymentMethodToken The payment method token from SDK tokenization
     * @param amount The amount in cents
     * @param currencyCode The 3-letter currency code (default: "USD")
     * @param redirectUrl The deep link URL for app return after 3DS
     * @param attempt3dsecure Gateway-specific: true, Global: null (omitted from request)
     * @return [PurchaseResponse] containing the transaction details
     * @throws PurchaseException on error
     */
    suspend fun purchase(
        paymentMethodToken: String,
        amount: Int,
        currencyCode: String = "USD",
        redirectUrl: String,
        attempt3dsecure: Boolean? = null,
    ): PurchaseResponse {
        val url = "${config.baseURL}/api/v1/purchase"
        val request = TransactionData(
            amount = amount,
            currencyCode = currencyCode,
            paymentMethodToken = paymentMethodToken,
            redirectUrl = DemoBackendRedirectPolicy.redirectUrlForBackend(redirectUrl, config.baseURL),
            attempt3dsecure = attempt3dsecure,
        )

        return execute(
            label = "Purchase",
            errorMessage = ::parseErrorMessage,
            send = { client.post(url) { jsonBody(request) } },
        ) { purchaseJson.decodeFromString<PurchaseResponse>(it) }
    }

    /**
     * Execute an offsite purchase through the merchant backend.
     *
     * **Endpoint:** `POST {baseURL}/offsite-purchase`
     *
     * @param gateway The Spreedly gateway token for the offsite gateway
     * @param paymentMethodToken The payment method token from SDK tokenization
     * @param amount The amount in smallest currency unit (e.g. cents)
     * @param currencyCode ISO 4217 currency code (e.g. "USD")
     * @param redirectUrl URL to return to app after checkout
     * @param callbackUrl Webhook URL for server-side callback
     * @param channel Typically "app" for mobile
     * @return [SpreedlyPurchaseResponse] containing the transaction token and checkout_url
     * @throws PurchaseException on error
     */
    suspend fun offsitePurchase(
        gateway: String,
        paymentMethodToken: String,
        amount: Int,
        currencyCode: String = "USD",
        redirectUrl: String,
        callbackUrl: String = DEFAULT_CALLBACK_URL,
        channel: String = DEFAULT_CHANNEL,
    ): SpreedlyPurchaseResponse {
        val url = "${config.baseURL}/offsite-purchase"
        val request = MerchantOffsitePurchaseRequest(
            gateway = gateway,
            paymentMethodToken = paymentMethodToken,
            amount = amount,
            currencyCode = currencyCode,
            redirectUrl = DemoBackendRedirectPolicy.redirectUrlForBackend(redirectUrl, config.baseURL),
            callbackUrl = callbackUrl,
            channel = channel,
        )

        return execute(
            label = "Offsite purchase",
            errorMessage = ::parseSpreedlyErrorMessage,
            send = { client.post(url) { jsonBody(request) } },
        ) { purchaseJson.decodeFromString<SpreedlyPurchaseResponse>(it) }
    }

    /**
     * Complete a gateway-specific 3DS transaction after device fingerprint phase.
     *
     * This endpoint returns the same format as /status.json (TransactionStatusResponse)
     * which can be directly passed to GatewaySpecific3DSIntegration.finalizeTransaction().
     *
     * **Endpoint:** `POST {baseURL}/api/v1/transactions/{token}/complete`
     *
     * @param transactionToken Transaction token from purchase response
     * @return TransactionStatusResponse from Spreedly Core API
     * @throws PurchaseException on error
     */
    suspend fun complete(transactionToken: String): TransactionStatusResponse {
        val url = "${config.baseURL}/api/v1/transactions/$transactionToken/complete"

        return execute(
            label = "Complete",
            errorMessage = ::parseErrorMessage,
            send = { client.post(url) { jsonBody(emptyMap<String, String>()) } },
        ) { purchaseJson.decodeFromString<TransactionStatusResponse>(it) }
    }

    private inline fun <reified T : Any> HttpRequestBuilder.jsonBody(body: T) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    /**
     * Sends one request and maps the answer: a non-success status becomes [PurchaseException.ServerError] with the
     * message [errorMessage] reads from the body, any other failure becomes [PurchaseException.NetworkError].
     */
    private suspend fun <T> execute(
        label: String,
        errorMessage: (body: String, statusCode: Int, context: String) -> String,
        send: suspend () -> HttpResponse,
        parse: (String) -> T,
    ): T =
        try {
            val response = send()
            val responseBody = response.bodyAsText()
            if (!response.status.isSuccess()) {
                throw PurchaseException.ServerError(
                    statusCode = response.status.value,
                    message = errorMessage(responseBody, response.status.value, label),
                    rawResponse = responseBody,
                )
            }
            parse(responseBody)
        } catch (e: PurchaseException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$label network error: ${e::class.simpleName}")
            throw PurchaseException.NetworkError(e)
        }

    /**
     * Parse error message from the merchant backend's error response formats.
     * Tries `PurchaseErrorResponse` first, then falls back to `PurchaseResponse`.
     */
    private fun parseErrorMessage(responseBody: String, statusCode: Int, context: String): String = try {
        val errorResponse = purchaseJson.decodeFromString<PurchaseErrorResponse>(responseBody)
        errorResponse.details?.transaction?.message
            ?: errorResponse.error
            ?: "$context failed with status $statusCode"
    } catch (_: Exception) {
        try {
            val response = purchaseJson.decodeFromString<PurchaseResponse>(responseBody)
            response.transaction?.message
                ?: response.errors?.firstOrNull()?.message
                ?: "$context failed with status $statusCode"
        } catch (_: Exception) {
            "$context failed with status $statusCode"
        }
    }

    /**
     * Parse error message from a Spreedly Core-shaped error response.
     */
    private fun parseSpreedlyErrorMessage(responseBody: String, statusCode: Int, context: String): String = try {
        val response = purchaseJson.decodeFromString<SpreedlyPurchaseResponse>(responseBody)
        response.errors?.firstOrNull()?.message
            ?: response.transaction?.message
            ?: "$context failed with status $statusCode"
    } catch (_: Exception) {
        "$context failed with status $statusCode"
    }

    fun close() {
        client.close()
    }
}

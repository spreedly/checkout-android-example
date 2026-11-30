package com.spreedly.example.api

import com.spreedly.app.BuildConfig
import java.nio.charset.StandardCharsets
import okhttp3.Credentials
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Adds HTTP Basic auth when [includeAuth] accepts the request URL and both credentials are
 * non-blank. The production [BackendBasicAuthInterceptor] authorizes only matching HTTPS requests
 * to the configured [com.spreedly.app.BuildConfig.DEMO_BACKEND_URL] origin.
 */
internal class BackendBasicAuthCredentialsInterceptor(
    private val user: () -> String,
    private val password: () -> String,
    private val includeAuth: (okhttp3.HttpUrl) -> Boolean = { it.matchesConfiguredDemoBackendOrigin() },
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!includeAuth(request.url)) {
            return chain.proceed(request)
        }
        val header = basicAuthHeader(user(), password())
            ?: return chain.proceed(request)
        return chain.proceed(
            request.newBuilder()
                .header("Authorization", header)
                .build(),
        )
    }
}

/**
 * Adds HTTP Basic auth to demo-backend HTTPS requests when both credentials are set in
 * `apikeys.properties` and the request URL matches `demoBackendUrl` (UTF-8 via [basicAuthHeader]).
 * No-op for other origins, cleartext HTTP, or when either credential is blank.
 */
internal object BackendBasicAuthInterceptor : Interceptor by BackendBasicAuthCredentialsInterceptor(
    user = { BuildConfig.BACKEND_BASIC_AUTH_USER },
    password = { BuildConfig.BACKEND_BASIC_AUTH_PASSWORD },
)

/**
 * @return RFC 7617 Basic header value encoded as UTF-8, or null when either credential is blank.
 */
internal fun basicAuthHeader(user: String, password: String): String? {
    if (user.isBlank() || password.isBlank()) {
        return null
    }
    return Credentials.basic(user, password, StandardCharsets.UTF_8)
}
package com.spreedly.example.api

import com.spreedly.app.BuildConfig
import okhttp3.HttpUrl

/**
 * Whether [url] is the same origin as [BuildConfig.DEMO_BACKEND_URL]. Basic auth is attached only
 * for matching HTTPS origins so alternate client `baseUrl` values never receive the sample-backend
 * gate. Plain HTTP never receives Basic auth (local cleartext debugging stays without shared gate
 * credentials). The application interceptor runs on the initial request; OkHttp removes
 * `Authorization` on cross-origin redirects per its redirect rules.
 */
internal fun HttpUrl.matchesConfiguredDemoBackendOrigin(): Boolean =
    matchesConfiguredDemoBackendOrigin(BuildConfig.DEMO_BACKEND_URL, BuildConfig.DEBUG)

internal fun HttpUrl.matchesConfiguredDemoBackendOrigin(configuredBaseUrl: String, debugBuild: Boolean): Boolean {
    val configuredOrigin = configuredBaseUrl.toDemoBackendOriginHttpUrl(debugBuild) ?: return false
    if (!scheme.equals("https", ignoreCase = true) || !configuredOrigin.scheme.equals("https", ignoreCase = true)) {
        return false
    }
    if (port != configuredOrigin.port) {
        return false
    }
    return host.equals(configuredOrigin.host, ignoreCase = true)
}
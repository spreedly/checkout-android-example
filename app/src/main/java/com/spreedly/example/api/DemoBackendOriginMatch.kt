package com.spreedly.example.api

import com.spreedly.app.BuildConfig
import com.spreedly.example.DemoBackend
import java.net.URI
import okhttp3.HttpUrl

/**
 * Whether [requestBaseUrl] is the same origin as [configuredBaseUrl] under [DemoBackend] rules.
 * Used for redirect omission parity with Basic auth origin scoping.
 */
internal fun demoBackendBaseUrlMatchesConfiguredOrigin(
    requestBaseUrl: String,
    configuredBaseUrl: String = BuildConfig.DEMO_BACKEND_URL,
    debugBuild: Boolean = BuildConfig.DEBUG,
): Boolean {
    val requestOrigin = requestBaseUrl.toDemoBackendOriginHttpUrl(debugBuild) ?: return false
    return requestOrigin.matchesConfiguredDemoBackendOrigin(configuredBaseUrl, debugBuild)
}

internal fun String.toDemoBackendOriginHttpUrl(debugBuild: Boolean = BuildConfig.DEBUG): HttpUrl? =
    runCatching {
        val normalized = DemoBackend.validate(this, debugBuild)
        val uri = URI(normalized)
        val scheme = uri.scheme ?: return@runCatching null
        val host = uri.host ?: return@runCatching null
        val builder = HttpUrl.Builder().scheme(scheme).host(host)
        if (uri.port > 0) {
            builder.port(uri.port)
        }
        builder.build()
    }.getOrNull()
package com.spreedly.example.api

import com.spreedly.app.BuildConfig

/**
 * Omits app deep-link `redirect_url` on sample-backend purchase calls when the omit flag is on,
 * the app is configured for the Spreedly-hosted sample backend (`demoBackendUrl` in
 * `app/build.gradle.kts`), and the request targets that same HTTPS origin (scheme, host, port).
 */
object DemoBackendRedirectPolicy {
    fun redirectUrlForBackend(
        appRedirectUrl: String,
        requestBackendBaseUrl: String = BuildConfig.DEMO_BACKEND_URL,
    ): String? = if (shouldOmitRedirectForBackend(requestBackendBaseUrl)) null else appRedirectUrl

    fun shouldOmitRedirectForBackend(requestBackendBaseUrl: String): Boolean =
        omitsRedirectUrl() && isSpreedlyHostedSampleBackend(requestBackendBaseUrl)

    fun omitsRedirectUrl(): Boolean = isTruthyConfigFlag(BuildConfig.SPREEDLY_OMIT_REDIRECT_URL)

    internal fun isTruthyConfigFlag(raw: String): Boolean =
        raw.equals("true", ignoreCase = true) || raw.equals("yes", ignoreCase = true) || raw == "1"

    internal fun isSpreedlyHostedSampleBackend(backendBaseUrl: String): Boolean {
        if (!BuildConfig.SPREEDLY_HOSTED_SAMPLE_REDIRECT_OMIT_ELIGIBLE) return false
        return demoBackendBaseUrlMatchesConfiguredOrigin(backendBaseUrl)
    }
}
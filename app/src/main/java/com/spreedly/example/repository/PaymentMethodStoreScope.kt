package com.spreedly.example.repository

import com.spreedly.app.BuildConfig
import com.spreedly.example.DemoBackend

/**
 * Partitions the local saved-card cache by demo backend URL and Spreedly environment key
 * ([BuildConfig.ENVIRONMENT_KEY] is a public merchant identifier, not a secret).
 */
internal object PaymentMethodStoreScope {
    internal const val SCOPE_SEPARATOR = '|'

    fun currentScope(): String {
        val url =
            runCatching {
                DemoBackend.validate(BuildConfig.DEMO_BACKEND_URL)
            }.getOrElse {
                BuildConfig.DEMO_BACKEND_URL.trim().trimEnd('/')
            }
        val environmentKey = BuildConfig.ENVIRONMENT_KEY.trim()
        return "$url$SCOPE_SEPARATOR$environmentKey"
    }

    fun backendUrlPart(scope: String): String = scope.substringBefore(SCOPE_SEPARATOR)
}
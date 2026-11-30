package com.spreedly.example.api

import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttpConfig

/**
 * Shared OkHttp engine setup for clients that call [com.spreedly.example.DemoBackend] only.
 * Installs [BackendBasicAuthInterceptor] so demo-backend Basic auth stays in one place (HTTPS
 * origin scoped to `demoBackendUrl` — see [matchesConfiguredDemoBackendOrigin]).
 */
internal fun HttpClientConfig<OkHttpConfig>.installDemoBackendOkHttpEngine() {
    engine {
        config {
            addInterceptor(BackendBasicAuthInterceptor)
        }
    }
}
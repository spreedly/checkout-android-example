package com.spreedly.example.samplebackend

import com.spreedly.app.BuildConfig

/**
 * Whether the sample app uses the **canonical** Spreedly-hosted demo backend contract (local saved
 * cards, `owner_secret` retain, `sample_app_owner` on tokenization — same as the Web sample).
 *
 * Custom `demoBackendUrl` values (other hosts, alternate ports, or path prefixes on the demo host)
 * use the legacy list + retain APIs and omit ownership metadata.
 */
object SampleBackendMode {
    fun usesHostedSampleBackend(): Boolean = BuildConfig.SPREEDLY_HOSTED_SAMPLE_REDIRECT_OMIT_ELIGIBLE
}
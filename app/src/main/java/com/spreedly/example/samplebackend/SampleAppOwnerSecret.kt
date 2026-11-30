package com.spreedly.example.samplebackend

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import java.util.UUID

/**
 * Per-installation secret for the Spreedly-hosted sample backend retain ownership check.
 *
 * The Web sample stores the secret in `sessionStorage` (`spreedlySampleApp.ownerSecret`) per tab;
 * this app persists it per install in [PREFS_NAME], excluded from backup and device transfer via
 * `data_extraction_rules.xml` so another device does not inherit the same owner boundary.
 *
 * Metadata key `sample_app_owner` (SHA-256 hex of [ownerSecret]) is attached only on the hosted
 * sample contract ([SampleBackendMode]); custom demo backends omit it.
 */
class SampleAppOwnerSecret private constructor(
    private val prefs: SharedPreferences,
) {
    fun ownerSecret(): String {
        synchronized(lock) {
            val existing = prefs.getString(KEY_OWNER_SECRET, null)
            if (!existing.isNullOrBlank()) {
                return existing
            }
            val generated = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_OWNER_SECRET, generated).apply()
            return generated
        }
    }

    fun ownerMetadata(): Map<String, String> {
        if (!SampleBackendMode.usesHostedSampleBackend()) {
            return emptyMap()
        }
        return mapOf(OWNER_METADATA_KEY to sha256Hex(ownerSecret()))
    }

    fun ownerMetadataAsAny(): Map<String, Any> = ownerMetadata()

    companion object {
        const val OWNER_METADATA_KEY = "sample_app_owner"
        internal const val PREFS_NAME = "spreedly_sample_app"
        private const val KEY_OWNER_SECRET = "spreedlySampleApp.ownerSecret"
        private val lock = Any()

        fun from(context: Context): SampleAppOwnerSecret =
            SampleAppOwnerSecret(
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
            )

        fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString(separator = "") { byte ->
                "%02x".format(byte)
            }
        }

        /** Test-only: isolated prefs without Android storage. */
        internal fun forSharedPreferences(prefs: SharedPreferences): SampleAppOwnerSecret =
            SampleAppOwnerSecret(prefs)
    }
}

fun Map<String, Any>.withSampleAppOwner(owner: SampleAppOwnerSecret): Map<String, Any> =
    if (owner.ownerMetadataAsAny().isEmpty()) this else this + owner.ownerMetadataAsAny()
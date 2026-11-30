package com.spreedly.example.api

import com.spreedly.app.BuildConfig
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoBackendRedirectPolicyTest {
    private val appRedirect = "com.test.app.spreedlyoffsite://checkout"
    private val spreedlyDemo = BuildConfig.DEMO_BACKEND_URL
    private val merchant = "https://merchant.example.com"

    @Test
    fun `isTruthyConfigFlag should accept true YES and 1 case-insensitively`() {
        assertTrue(DemoBackendRedirectPolicy.isTruthyConfigFlag("true"))
        assertTrue(DemoBackendRedirectPolicy.isTruthyConfigFlag("TRUE"))
        assertTrue(DemoBackendRedirectPolicy.isTruthyConfigFlag("yes"))
        assertTrue(DemoBackendRedirectPolicy.isTruthyConfigFlag("YES"))
        assertTrue(DemoBackendRedirectPolicy.isTruthyConfigFlag("1"))
    }

    @Test
    fun `isTruthyConfigFlag should reject blank false and anything else`() {
        assertFalse(DemoBackendRedirectPolicy.isTruthyConfigFlag(""))
        assertFalse(DemoBackendRedirectPolicy.isTruthyConfigFlag("false"))
        assertFalse(DemoBackendRedirectPolicy.isTruthyConfigFlag("FALSE"))
        assertFalse(DemoBackendRedirectPolicy.isTruthyConfigFlag("no"))
        assertFalse(DemoBackendRedirectPolicy.isTruthyConfigFlag("0"))
        assertFalse(DemoBackendRedirectPolicy.isTruthyConfigFlag(" true"))
    }

    @Test
    fun `isSpreedlyHostedSampleBackend should match demo host only`() {
        assertTrue(DemoBackendRedirectPolicy.isSpreedlyHostedSampleBackend(spreedlyDemo))
        assertTrue(DemoBackendRedirectPolicy.isSpreedlyHostedSampleBackend("$spreedlyDemo/api"))
        assertFalse(DemoBackendRedirectPolicy.isSpreedlyHostedSampleBackend(merchant))
        assertFalse(DemoBackendRedirectPolicy.isSpreedlyHostedSampleBackend("https://backend.example.test"))
        assertFalse(DemoBackendRedirectPolicy.isSpreedlyHostedSampleBackend("http://10.0.2.2:8080"))
        assertFalse(DemoBackendRedirectPolicy.isSpreedlyHostedSampleBackend("not-a-url"))
    }

    @Test
    fun `shouldOmitRedirectForBackend requires flag and Spreedly demo host`() {
        if (DemoBackendRedirectPolicy.omitsRedirectUrl()) {
            assertTrue(DemoBackendRedirectPolicy.shouldOmitRedirectForBackend(spreedlyDemo))
            assertFalse(DemoBackendRedirectPolicy.shouldOmitRedirectForBackend(merchant))
        } else {
            assertFalse(DemoBackendRedirectPolicy.shouldOmitRedirectForBackend(spreedlyDemo))
        }
    }

    @Test
    fun `shouldOmitRedirectForBackend should reject http and alternate port on demo host`() {
        if (!BuildConfig.SPREEDLY_HOSTED_SAMPLE_REDIRECT_OMIT_ELIGIBLE || !DemoBackendRedirectPolicy.omitsRedirectUrl()) {
            return
        }
        val configured = URI(BuildConfig.DEMO_BACKEND_URL.trim().trimEnd('/'))
        val host = configured.host ?: return
        val httpVariant = "http://$host"
        val altPort = "https://$host:9443"
        assertFalse(DemoBackendRedirectPolicy.shouldOmitRedirectForBackend(httpVariant))
        assertFalse(DemoBackendRedirectPolicy.shouldOmitRedirectForBackend(altPort))
    }

    @Test
    fun `redirectUrlForBackend should preserve redirect for merchant host when omit flag is on`() {
        if (DemoBackendRedirectPolicy.omitsRedirectUrl()) {
            assertEquals(appRedirect, DemoBackendRedirectPolicy.redirectUrlForBackend(appRedirect, merchant))
            assertNull(DemoBackendRedirectPolicy.redirectUrlForBackend(appRedirect, spreedlyDemo))
        } else {
            assertEquals(appRedirect, DemoBackendRedirectPolicy.redirectUrlForBackend(appRedirect, spreedlyDemo))
        }
    }
}
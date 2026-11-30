package com.spreedly.example.samplebackend

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SampleAppOwnerSecretTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `owner metadata should be empty when not on hosted sample backend`() {
        mockkObject(SampleBackendMode)
        every { SampleBackendMode.usesHostedSampleBackend() } returns false
        val owner = SampleAppOwnerSecret.from(context)

        assertTrue(owner.ownerMetadata().isEmpty())
        assertEquals(emptyMap<String, Any>(), emptyMap<String, Any>().withSampleAppOwner(owner))
    }

    @Test
    fun `owner secret should be stable across calls`() {
        val owner = SampleAppOwnerSecret.from(context)
        val first = owner.ownerSecret()
        val second = owner.ownerSecret()
        assertEquals(first, second)
        assertTrue(first.matches(Regex("^[0-9a-fA-F-]{36}$")))
    }

    @Test
    fun `owner metadata hex should match sha256 of secret`() {
        val owner = SampleAppOwnerSecret.from(context)
        val secret = owner.ownerSecret()
        val expectedTag = SampleAppOwnerSecret.sha256Hex(secret)
        assertEquals(expectedTag, owner.ownerMetadata()[SampleAppOwnerSecret.OWNER_METADATA_KEY])
        assertEquals(64, expectedTag.length)
    }
}
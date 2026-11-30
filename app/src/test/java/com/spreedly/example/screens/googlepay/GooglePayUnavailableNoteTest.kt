package com.spreedly.example.screens.googlepay

import com.spreedly.googlepay.ui.GooglePayUnavailableReason
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GooglePayUnavailableNoteTest {
    @Test
    fun `should name the reason the SDK gave`() {
        // Then
        GooglePayUnavailableReason.entries.forEach {
            assertTrue(it.name, buttonUnavailableNote(it).contains("(${it.name})"))
        }
    }

    @Test
    fun `should still explain the missing button when no reason arrived`() {
        // When
        val note = buttonUnavailableNote(null)

        // Then
        assertTrue(note.startsWith("Google Pay is not available:"))
        assertFalse(note.contains("("))
    }
}

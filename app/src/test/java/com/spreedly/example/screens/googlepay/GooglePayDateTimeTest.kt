package com.spreedly.example.screens.googlepay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class GooglePayDateTimeTest {
    private val newYork = ZoneId.of("America/New_York")

    @Test
    fun `should convert a picked local date and time to a UTC RFC 3339 string`() {
        val value = GooglePayDateTime.toRfc3339(LocalDate.of(2026, 11, 13), 10, 30, newYork)

        assertEquals("2026-11-13T15:30:00Z", value)
    }

    @Test
    fun `should show a valid value in local words and nothing for text that is not a date`() {
        assertNotNull(GooglePayDateTime.readable("2026-11-13T15:30:00Z", newYork, Locale.US))
        assertNull(GooglePayDateTime.readable("tomorrow", newYork, Locale.US))
        assertNull(GooglePayDateTime.readable("", newYork, Locale.US))
    }

    @Test
    fun `should start the pickers on the current value when it parses`() {
        val start = GooglePayDateTime.pickerStart(
            "2026-11-13T15:30:00Z",
            Instant.parse("2026-01-01T00:00:00Z"),
            newYork,
        )

        assertEquals(LocalDate.of(2026, 11, 13), start.toLocalDate())
        assertEquals(10, start.hour)
    }

    @Test
    fun `should start the pickers tomorrow when the field is empty or invalid`() {
        val now = Instant.parse("2026-01-01T12:00:00Z")

        assertEquals(LocalDate.of(2026, 1, 2), GooglePayDateTime.pickerStart("", now, ZoneId.of("UTC")).toLocalDate())
        assertEquals(
            LocalDate.of(2026, 1, 2),
            GooglePayDateTime.pickerStart("oops", now, ZoneId.of("UTC")).toLocalDate(),
        )
    }
}

package com.spreedly.example.screens.googlepay

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Date and time conversions for the sample's date pickers; Google wants an RFC 3339 date-time in UTC. */
internal object GooglePayDateTime {
    /** The picked local [date] and time as an RFC 3339 UTC string, e.g. `2026-11-13T10:00:00Z`. */
    fun toRfc3339(date: LocalDate, hour: Int, minute: Int, zone: ZoneId): String =
        date.atTime(hour, minute).atZone(zone).toInstant().truncatedTo(ChronoUnit.SECONDS).toString()

    /** The same value in the shopper's own time zone and language, or `null` if [value] is not a date-time. */
    fun readable(value: String, zone: ZoneId, locale: Locale): String? =
        parse(
            value,
            zone,
        )?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale))

    /** What the pickers start on: the current [value] if it parses, else tomorrow at the same time of day. */
    fun pickerStart(value: String, now: Instant, zone: ZoneId): ZonedDateTime =
        parse(value, zone) ?: now.plus(1, ChronoUnit.DAYS).atZone(zone)

    private fun parse(value: String, zone: ZoneId): ZonedDateTime? =
        runCatching { Instant.parse(value.trim()).atZone(zone) }.getOrNull()
}

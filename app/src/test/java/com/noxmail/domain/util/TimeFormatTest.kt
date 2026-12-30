package com.noxmail.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class TimeFormatTest {

    private val zone = ZoneId.of("UTC")
    private val locale = Locale.US
    private val now: Long = ZonedDateTime.of(2026, 12, 30, 15, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun epoch(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochSecond()

    @Test
    fun `list time shows time today, yesterday, month day and year`() {
        assertEquals("2:30 PM", TimeFormat.formatListTime(epoch(2026, 12, 30, 14, 30), now, zone, locale))
        assertEquals("Yesterday", TimeFormat.formatListTime(epoch(2026, 12, 29, 23, 59), now, zone, locale))
        assertEquals("Dec 24", TimeFormat.formatListTime(epoch(2026, 12, 24, 9, 0), now, zone, locale))
        assertEquals("Dec 24, 2025", TimeFormat.formatListTime(epoch(2025, 12, 24, 9, 0), now, zone, locale))
        assertEquals("", TimeFormat.formatListTime(null, now, zone, locale))
    }

    @Test
    fun `full date time formats timestamps`() {
        assertEquals("Dec 30, 2026 · 2:32 PM", TimeFormat.formatFullDateTime(epoch(2026, 12, 30, 14, 32), zone, locale))
        assertEquals("Unknown time", TimeFormat.formatFullDateTime(null, zone, locale))
        assertEquals(
            "Dec 30, 2026 · 3:00 PM",
            TimeFormat.formatFullDateTimeFromMillis(now, zone, locale),
        )
    }

    @Test
    fun `countdown formats minutes and hours without going negative`() {
        assertEquals("00:00", TimeFormat.formatCountdown(0))
        assertEquals("00:00", TimeFormat.formatCountdown(-5))
        assertEquals("00:09", TimeFormat.formatCountdown(9))
        assertEquals("29:58", TimeFormat.formatCountdown(1798))
        assertEquals("59:59", TimeFormat.formatCountdown(3599))
        assertEquals("1:00:00", TimeFormat.formatCountdown(3600))
        assertEquals("2:03:04", TimeFormat.formatCountdown(7384))
    }

    @Test
    fun `elapsed time buckets`() {
        val base = 1_700_000_000_000L
        assertEquals("just now", TimeFormat.formatElapsed(base, base + 44_000))
        assertEquals("just now", TimeFormat.formatElapsed(base, base - 5_000))
        assertEquals("1m ago", TimeFormat.formatElapsed(base, base + 45_000))
        assertEquals("5m ago", TimeFormat.formatElapsed(base, base + 5 * 60_000L))
        assertEquals("3h ago", TimeFormat.formatElapsed(base, base + 3 * 3_600_000L))
        assertEquals("2d ago", TimeFormat.formatElapsed(base, base + 2 * 86_400_000L))
    }

    @Test
    fun `updated label`() {
        val base = 1_700_000_000_000L
        assertEquals("Updated just now", TimeFormat.formatUpdated(base, base + 10_000))
        assertEquals("Updated 2m ago", TimeFormat.formatUpdated(base, base + 120_000))
    }

    @Test
    fun `expiry label rounds up remaining time and describes expired addresses`() {
        assertEquals("Expires in 00:30", TimeFormat.formatExpiry(now / 1000L + 30, now))
        assertEquals("Expires in 01:00", TimeFormat.formatExpiry(now / 1000L + 60, now))
        assertEquals("Expires in 00:01", TimeFormat.formatExpiry(now / 1000L + 1, now))
        assertEquals("Expired 5m ago", TimeFormat.formatExpiry(now / 1000L - 300, now))
        assertEquals("Expiry unknown", TimeFormat.formatExpiry(null, now))
    }

    @Test
    fun `reset time shows time today, date and time this year, full date other years`() {
        assertEquals("4:42 PM", TimeFormat.formatResetAt(epoch(2026, 12, 30, 16, 42), now, zone, locale))
        assertEquals("Dec 31, 12:05 AM", TimeFormat.formatResetAt(epoch(2026, 12, 31, 0, 5), now, zone, locale))
        assertEquals(
            "Dec 31, 2027, 12:05 AM",
            TimeFormat.formatResetAt(epoch(2027, 12, 31, 0, 5), now, zone, locale),
        )
        assertNull(TimeFormat.formatResetAt(null, now, zone, locale))
    }
}

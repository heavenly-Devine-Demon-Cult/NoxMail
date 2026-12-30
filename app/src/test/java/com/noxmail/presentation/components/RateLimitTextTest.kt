package com.noxmail.presentation.components

import com.noxmail.domain.model.RateLimitState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class RateLimitTextTest {

    private val zone = ZoneId.of("UTC")
    private val locale = Locale.US
    private val now: Long = ZonedDateTime.of(2026, 12, 30, 15, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val resetToday: Long = ZonedDateTime.of(2026, 12, 30, 16, 42, 0, 0, zone).toInstant().toEpochSecond()

    @Test
    fun `unknown budget has no summary`() {
        assertNull(rateLimitSummary(RateLimitState.Unknown, now, zone, locale))
        assertNull(rateLimitSummary(RateLimitState(limit = 60, remaining = null), now, zone, locale))
    }

    @Test
    fun `reports remaining and limit when known`() {
        assertEquals(
            "42 of 60 requests left this hour",
            rateLimitSummary(RateLimitState(limit = 60, remaining = 42), now, zone, locale),
        )
        assertEquals(
            "7 of 60 requests left this hour",
            rateLimitSummary(RateLimitState(limit = null, remaining = 7), now, zone, locale),
        )
    }

    @Test
    fun `reports limit reached with reset time while blocked`() {
        val blocked = RateLimitState(limit = 60, remaining = 0, resetAtEpochSeconds = resetToday)
        assertEquals(
            "Hourly limit reached · resets at 4:42 PM",
            rateLimitSummary(blocked, now, zone, locale),
        )
    }

    @Test
    fun `reports limit reached without time when reset is unknown`() {
        val blocked = RateLimitState(limit = 60, remaining = 0, resetAtEpochSeconds = null)
        assertEquals("Hourly limit reached", rateLimitSummary(blocked, now, zone, locale))
    }

    @Test
    fun `stale exhausted snapshot is normalised once reset time has passed`() {
        val stale = RateLimitState(
            limit = 60,
            remaining = 0,
            resetAtEpochSeconds = now / 1000L - 60L,
        )
        assertEquals(
            "60 of 60 requests left this hour",
            rateLimitSummary(stale, now, zone, locale),
        )
        assertEquals(
            "Hourly limit reached · resets at 2:59 PM",
            rateLimitSummary(stale, now - 120_000L, zone, locale),
        )
    }
}

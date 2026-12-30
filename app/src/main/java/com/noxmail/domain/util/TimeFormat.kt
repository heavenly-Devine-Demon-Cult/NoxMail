package com.noxmail.domain.util

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Date, expiry and countdown formatting. All functions are pure and accept the clock/zone/locale
 * so they can be unit-tested deterministically.
 *
 * NoxFake timestamps (`date`, `expires_at`, `X-RateLimit-Reset`) are Unix epoch **seconds**.
 */
object TimeFormat {

    private fun zoned(epochSeconds: Long, zone: ZoneId): ZonedDateTime =
        Instant.ofEpochSecond(epochSeconds).atZone(zone)

    private fun timeText(t: ZonedDateTime, locale: Locale): String =
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(t)
            // CLDR on newer JDKs uses a narrow no-break space before AM/PM; keep plain spaces so
            // the same string renders and reads consistently on every device and in tests.
            .replace('\u202F', ' ')

    private fun monthDay(t: ZonedDateTime, locale: Locale): String =
        t.format(DateTimeFormatter.ofPattern("MMM d", locale))

    private fun monthDayYear(t: ZonedDateTime, locale: Locale): String =
        t.format(DateTimeFormatter.ofPattern("MMM d, yyyy", locale))

    /** Compact timestamp for lists: time today, "Yesterday", "Dec 24", or "Dec 24, 2025". */
    fun formatListTime(
        epochSeconds: Long?,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        if (epochSeconds == null) return ""
        val t = zoned(epochSeconds, zone)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val date = t.toLocalDate()
        return when {
            date == today -> timeText(t, locale)
            date == today.minusDays(1) -> "Yesterday"
            date.year == today.year -> monthDay(t, locale)
            else -> monthDayYear(t, locale)
        }
    }

    /** Full timestamp for the reader: "Dec 30, 2026 · 2:32 PM". */
    fun formatFullDateTime(
        epochSeconds: Long?,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        if (epochSeconds == null) return "Unknown time"
        val t = zoned(epochSeconds, zone)
        return "${monthDayYear(t, locale)} · ${timeText(t, locale)}"
    }

    /** Full timestamp from epoch milliseconds (e.g. the moment an address was generated). */
    fun formatFullDateTimeFromMillis(
        epochMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val t = Instant.ofEpochMilli(epochMillis).atZone(zone)
        return "${monthDayYear(t, locale)} · ${timeText(t, locale)}"
    }

    /** "mm:ss" below one hour, "h:mm:ss" above it. Never negative. */
    fun formatCountdown(totalSeconds: Long): String {
        val seconds = totalSeconds.coerceAtLeast(0)
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", m, s)
        }
    }

    /** "just now", "5m ago", "3h ago", "2d ago". */
    fun formatElapsed(sinceMillis: Long, nowMillis: Long): String {
        val diff = (nowMillis - sinceMillis).coerceAtLeast(0)
        return when {
            diff < 45_000L -> "just now"
            diff < 3_600_000L -> "${(diff / 60_000L).coerceAtLeast(1)}m ago"
            diff < 86_400_000L -> "${diff / 3_600_000L}h ago"
            else -> "${diff / 86_400_000L}d ago"
        }
    }

    /** "Updated just now" / "Updated 2m ago". */
    fun formatUpdated(updatedAtMillis: Long, nowMillis: Long): String {
        val elapsed = formatElapsed(updatedAtMillis, nowMillis)
        return if (elapsed == "just now") "Updated just now" else "Updated $elapsed"
    }

    /** "Expires in 29:58", "Expired 5m ago" or "Expiry unknown" when the API gave no expiry. */
    fun formatExpiry(expiresAtSeconds: Long?, nowMillis: Long): String {
        if (expiresAtSeconds == null) return "Expiry unknown"
        val remainingMillis = expiresAtSeconds * 1000L - nowMillis
        return if (remainingMillis > 0) {
            val remainingSeconds = (remainingMillis + 999L) / 1000L
            "Expires in ${formatCountdown(remainingSeconds)}"
        } else {
            "Expired ${formatElapsed(expiresAtSeconds * 1000L, nowMillis)}"
        }
    }

    /**
     * When the rate-limit window resets: "4:42 PM" today, "Dec 31, 12:05 AM" on another day,
     * or "Dec 31, 2026, 12:05 AM" in another year. Returns `null` when no reset moment is known.
     */
    fun formatResetAt(
        resetAtEpochSeconds: Long?,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String? {
        if (resetAtEpochSeconds == null) return null
        val t = zoned(resetAtEpochSeconds, zone)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val date = t.toLocalDate()
        return when {
            date == today -> timeText(t, locale)
            date.year == today.year -> "${monthDay(t, locale)}, ${timeText(t, locale)}"
            else -> "${monthDayYear(t, locale)}, ${timeText(t, locale)}"
        }
    }
}

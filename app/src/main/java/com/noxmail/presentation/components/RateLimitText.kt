package com.noxmail.presentation.components

import com.noxmail.domain.model.RateLimitState
import com.noxmail.domain.util.TimeFormat
import java.time.ZoneId
import java.util.Locale

/**
 * One-line summary of the shared hourly budget for compact places (Inbox address card, Addresses
 * footnote), or `null` when nothing is known about the budget yet.
 */
fun rateLimitSummary(
    rateLimit: RateLimitState,
    nowMillis: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String? {
    val state = rateLimit.normalizedAt(nowMillis)
    val remaining = state.remaining ?: return null
    val limit = state.limit ?: RateLimitState.DEFAULT_HOURLY_LIMIT
    return if (state.isBlockedAt(nowMillis)) {
        val reset = TimeFormat.formatResetAt(state.resetAtEpochSeconds, nowMillis, zone, locale)
        if (reset != null) "Hourly limit reached · resets at $reset" else "Hourly limit reached"
    } else {
        "$remaining of $limit requests left this hour"
    }
}

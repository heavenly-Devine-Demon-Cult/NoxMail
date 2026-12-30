package com.noxmail.domain.model

/**
 * Last known state of the hourly NoxFake request budget for the current API key.
 *
 * NoxFake allows 60 requests per hour per key and reports the live values through the
 * `X-RateLimit-Limit`, `X-RateLimit-Remaining` and `X-RateLimit-Reset` response headers.
 * The budget is shared by every address managed with that key.
 */
data class RateLimitState(
    val limit: Int? = null,
    val remaining: Int? = null,
    /** Unix epoch seconds at which the current hourly window resets. */
    val resetAtEpochSeconds: Long? = null,
    /** Wall-clock time of the last update, for "updated x ago" captions. */
    val updatedAtMillis: Long? = null,
) {
    /** True when no further request may be sent before the window resets. */
    fun isBlockedAt(nowMillis: Long): Boolean {
        val left = remaining ?: return false
        if (left > 0) return false
        val reset = resetAtEpochSeconds ?: return true
        return nowMillis < reset * 1000L
    }

    /**
     * The same state, with an exhausted window reopened once its reset moment has passed.
     * Used before deciding whether a request may be sent.
     */
    fun normalizedAt(nowMillis: Long): RateLimitState {
        val left = remaining ?: return this
        val reset = resetAtEpochSeconds ?: return this
        if (left <= 0 && nowMillis >= reset * 1000L) {
            return copy(remaining = limit ?: DEFAULT_HOURLY_LIMIT, resetAtEpochSeconds = null)
        }
        return this
    }

    companion object {
        /** Documented limit for NoxFake API keys: 60 requests per hour. */
        const val DEFAULT_HOURLY_LIMIT = 60

        val Unknown = RateLimitState()
    }
}

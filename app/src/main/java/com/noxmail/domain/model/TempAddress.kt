package com.noxmail.domain.model

/** Freshly generated address, straight from the documented `generate` response. */
data class GeneratedAddress(
    val email: String,
    val expiresAtSeconds: Long?,
    val sessionTtlSeconds: Long?,
)

/**
 * A temporary NoxFake address that this device knows about.
 *
 * [expiresAtSeconds] is the `expires_at` value returned by the API (Unix epoch seconds), or `null`
 * when the API did not supply one. [apiExpired] is only set when NoxFake explicitly reported the
 * address as expired; [isExpiredAt] also accounts for a locally observed expiry moment.
 */
data class TempAddress(
    val email: String,
    val createdAtMillis: Long,
    val expiresAtSeconds: Long?,
    val sessionTtlSeconds: Long?,
    val isActive: Boolean,
    val apiExpired: Boolean,
    val tgOwned: Boolean,
    val lastCheckedAtMillis: Long?,
    val lastSelectedAtMillis: Long?,
) {
    fun isExpiredAt(nowMillis: Long): Boolean {
        if (apiExpired) return true
        val expiresAt = expiresAtSeconds ?: return false
        return nowMillis >= expiresAt * 1000L
    }

    /** True when the expiry is known but has not passed yet. */
    fun isActiveAt(nowMillis: Long): Boolean = !isExpiredAt(nowMillis)
}

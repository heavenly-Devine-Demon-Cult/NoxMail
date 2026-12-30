package com.noxmail.data.api

import com.noxmail.domain.model.RateLimitState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Persistence hook for the shared request budget so it survives app restarts. */
interface RateLimitStore {
    fun loadRateLimit(): RateLimitState
    fun saveRateLimit(state: RateLimitState)
}

/** Rate-limit header values supplied by a NoxFake response. */
data class RateLimitHeaders(
    val limit: Int?,
    val remaining: Int?,
    val resetAtEpochSeconds: Long?,
)

/**
 * Centralised manager for the hourly NoxFake request budget.
 *
 * NoxFake allows 60 requests per hour per API key and reports live usage through
 * `X-RateLimit-Limit`, `X-RateLimit-Remaining` and `X-RateLimit-Reset`. The budget is shared by
 * every address managed with that key, so every request in the app goes through this single
 * manager:
 *
 *  - [acquire] reserves one request before the network call and refuses to send anything while the
 *    window is exhausted, so an HTTP 429 is never provoked by this client.
 *  - [onResponse] reconciles the reservation with the server's headers, or with the 429 body/headers.
 *  - When the server sends no headers, a conservative local countdown is kept instead.
 *
 * There is deliberately no automatic retry: a 429 blocks requests until the reset moment.
 */
class RateLimitManager(
    private val store: RateLimitStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val defaultLimit: Int = RateLimitState.DEFAULT_HOURLY_LIMIT,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(store.loadRateLimit().normalizedAt(clock()))
    val state: StateFlow<RateLimitState> = _state.asStateFlow()

    /** Thrown by [acquire] when no request may be sent before the current window resets. */
    class ExhaustedException(val resetAtEpochSeconds: Long?) :
        Exception("Hourly request budget exhausted")

    /**
     * Reserves one request from the shared budget.
     *
     * @throws ExhaustedException when the budget is used up; no network call must be made then.
     */
    suspend fun acquire() {
        mutex.withLock {
            val now = clock()
            val current = _state.value.normalizedAt(now)
            if (current.isBlockedAt(now)) {
                publish(current)
                throw ExhaustedException(current.resetAtEpochSeconds)
            }
            val reserved = if (current.remaining == null) {
                current
            } else {
                current.copy(remaining = (current.remaining - 1).coerceAtLeast(0), updatedAtMillis = now)
            }
            publish(reserved)
        }
    }

    /**
     * Reconciles the reserved request with the server's answer.
     *
     * @param httpCode HTTP status of the response.
     * @param limitHeader `X-RateLimit-Limit`, if present.
     * @param remainingHeader `X-RateLimit-Remaining`, if present.
     * @param resetHeaderSeconds `X-RateLimit-Reset` (Unix seconds), if present.
     * @param bodyResetAtSeconds `reset_at` from a 429 JSON body, if present.
     */
    suspend fun onResponse(
        httpCode: Int,
        limitHeader: Int?,
        remainingHeader: Int?,
        resetHeaderSeconds: Long?,
        bodyResetAtSeconds: Long?,
    ) {
        mutex.withLock {
            val now = clock()
            val current = _state.value.normalizedAt(now)
            val serverReported = limitHeader != null || remainingHeader != null || resetHeaderSeconds != null

            val next = when {
                httpCode == 429 -> {
                    val reset = bodyResetAtSeconds
                        ?: resetHeaderSeconds
                        ?: (now / 1000L + FALLBACK_COOLDOWN_SECONDS)
                    current.copy(
                        limit = limitHeader ?: current.limit ?: defaultLimit,
                        remaining = 0,
                        resetAtEpochSeconds = reset,
                        updatedAtMillis = now,
                    )
                }

                serverReported -> current.copy(
                    limit = limitHeader ?: current.limit ?: defaultLimit,
                    remaining = remainingHeader ?: current.remaining,
                    resetAtEpochSeconds = resetHeaderSeconds ?: current.resetAtEpochSeconds,
                    updatedAtMillis = now,
                )

                current.remaining == null -> current.copy(
                    // No server headers yet: start a conservative local countdown.
                    limit = current.limit ?: defaultLimit,
                    remaining = (current.limit ?: defaultLimit) - 1,
                    resetAtEpochSeconds = now / 1000L + WINDOW_SECONDS,
                    updatedAtMillis = now,
                )

                else -> current.copy(updatedAtMillis = now)
            }
            publish(next)
        }
    }

    /** Forgets everything known about the budget. Used when the API key is removed or replaced. */
    suspend fun reset() {
        mutex.withLock {
            _state.value = RateLimitState.Unknown
            store.saveRateLimit(RateLimitState.Unknown)
        }
    }

    private fun publish(state: RateLimitState) {
        _state.value = state
        store.saveRateLimit(state)
    }

    companion object {
        const val WINDOW_SECONDS = 3600L

        /** Cooldown used only when a 429 arrives without any reset information at all. */
        const val FALLBACK_COOLDOWN_SECONDS = 60L
    }
}

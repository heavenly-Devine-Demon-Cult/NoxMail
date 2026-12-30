package com.noxmail.data.api

import com.noxmail.domain.model.RateLimitState
import com.noxmail.testutil.InMemoryRateLimitStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RateLimitManagerTest {

    private var now = 1_700_000_000_000L
    private var store = InMemoryRateLimitStore()
    private var manager = RateLimitManager(store, clock = { now })

    /** Simulates a previous session that persisted [state]; rebuilds the manager from that store. */
    private fun seed(limit: Int, remaining: Int, reset: Long) {
        val state = RateLimitState(
            limit = limit,
            remaining = remaining,
            resetAtEpochSeconds = reset,
            updatedAtMillis = now,
        )
        store = InMemoryRateLimitStore(state)
        manager = RateLimitManager(store, clock = { now })
    }

    @Test
    fun `starts unknown and persists nothing invented`() {
        assertEquals(RateLimitState.Unknown, manager.state.value)
        assertEquals(RateLimitState.Unknown, store.stored)
    }

    @Test
    fun `acquire without any knowledge keeps remaining unknown`() = runTest {
        manager.acquire()
        assertEquals(RateLimitState.Unknown, manager.state.value)
    }

    @Test
    fun `response headers are reconciled and persisted`() = runTest {
        manager.acquire()
        manager.onResponse(
            httpCode = 200,
            limitHeader = 60,
            remainingHeader = 59,
            resetHeaderSeconds = 1_700_003_600L,
            bodyResetAtSeconds = null,
        )

        val state = manager.state.value
        assertEquals(60, state.limit)
        assertEquals(59, state.remaining)
        assertEquals(1_700_003_600L, state.resetAtEpochSeconds)
        assertEquals(now, state.updatedAtMillis)
        assertEquals(state, store.stored)
    }

    @Test
    fun `acquire decrements a known budget before the response arrives`() = runTest {
        seed(limit = 60, remaining = 10, reset = now / 1000L + 1000L)

        manager.acquire()
        assertEquals(9, manager.state.value.remaining)
        manager.acquire()
        assertEquals(8, manager.state.value.remaining)
        assertEquals(now, manager.state.value.updatedAtMillis)
        assertEquals(8, store.stored.remaining)
    }

    @Test
    fun `responses without headers keep remaining and refresh timestamp`() = runTest {
        val reset = now / 1000L + 10_000L
        seed(limit = 60, remaining = 10, reset = reset)
        manager.acquire()
        now += 5_000L

        manager.onResponse(200, limitHeader = null, remainingHeader = null, resetHeaderSeconds = null, bodyResetAtSeconds = null)

        val state = manager.state.value
        assertEquals(60, state.limit)
        assertEquals(9, state.remaining)
        assertEquals(reset, state.resetAtEpochSeconds)
        assertEquals(now, state.updatedAtMillis)
    }

    @Test
    fun `first response without headers starts conservative local countdown`() = runTest {
        manager.acquire()
        manager.onResponse(200, null, null, null, null)

        val state = manager.state.value
        assertEquals(60, state.limit)
        assertEquals(59, state.remaining)
        assertEquals(now / 1000L + RateLimitManager.WINDOW_SECONDS, state.resetAtEpochSeconds)
        assertEquals(now, state.updatedAtMillis)
    }

    @Test
    fun `exhausted budget refuses acquire until reset`() = runTest {
        val reset = now / 1000L + 120L
        seed(limit = 60, remaining = 1, reset = reset)

        manager.acquire()
        assertEquals(0, manager.state.value.remaining)
        assertTrue(manager.state.value.isBlockedAt(now))

        try {
            manager.acquire()
            fail("Expected ExhaustedException")
        } catch (e: RateLimitManager.ExhaustedException) {
            assertEquals(reset, e.resetAtEpochSeconds)
        }
        assertEquals(0, manager.state.value.remaining)
    }

    @Test
    fun `window reopens after reset and restores full limit`() = runTest {
        seed(limit = 60, remaining = 0, reset = now / 1000L + 60L)

        now += 60_000L
        manager.acquire()

        val state = manager.state.value
        assertEquals(59, state.remaining)
        assertNull(state.resetAtEpochSeconds)
        assertFalse(state.isBlockedAt(now))
    }

    @Test
    fun `429 body reset wins and zeroes remaining`() = runTest {
        seed(limit = 60, remaining = 25, reset = now / 1000L + 1000L)
        val bodyReset = now / 1000L + 300L

        manager.onResponse(
            httpCode = 429,
            limitHeader = 60,
            remainingHeader = null,
            resetHeaderSeconds = now / 1000L + 1000L,
            bodyResetAtSeconds = bodyReset,
        )

        val state = manager.state.value
        assertEquals(0, state.remaining)
        assertEquals(bodyReset, state.resetAtEpochSeconds)
        assertTrue(state.isBlockedAt(now))
    }

    @Test
    fun `429 uses header reset when body lacks one`() = runTest {
        val headerReset = now / 1000L + 400L
        manager.onResponse(429, 60, null, headerReset, null)
        assertEquals(headerReset, manager.state.value.resetAtEpochSeconds)
        assertEquals(0, manager.state.value.remaining)
    }

    @Test
    fun `429 without reset information falls back to a short cooldown`() = runTest {
        manager.onResponse(429, null, null, null, null)

        val state = manager.state.value
        assertEquals(0, state.remaining)
        assertEquals(60, state.limit)
        assertEquals(now / 1000L + RateLimitManager.FALLBACK_COOLDOWN_SECONDS, state.resetAtEpochSeconds)
        assertTrue(state.isBlockedAt(now))
        assertFalse(state.isBlockedAt(now + RateLimitManager.FALLBACK_COOLDOWN_SECONDS * 1000L))
    }

    @Test
    fun `reset forgets the budget and persists unknown`() = runTest {
        seed(limit = 60, remaining = 12, reset = now / 1000L + 100L)
        manager.reset()
        assertEquals(RateLimitState.Unknown, manager.state.value)
        assertEquals(RateLimitState.Unknown, store.stored)
    }

    @Test
    fun `state is restored from persistent store on startup`() {
        val stored = RateLimitState(
            limit = 60,
            remaining = 12,
            resetAtEpochSeconds = now / 1000L + 500L,
            updatedAtMillis = now - 10_000L,
        )
        val reloaded = RateLimitManager(InMemoryRateLimitStore(stored), clock = { now })
        assertEquals(stored, reloaded.state.value)
    }

    @Test
    fun `expired snapshot is normalised when loaded`() {
        val stale = RateLimitState(
            limit = 60,
            remaining = 0,
            resetAtEpochSeconds = now / 1000L - 5L,
            updatedAtMillis = now - 1_000_000L,
        )
        val reloaded = RateLimitManager(InMemoryRateLimitStore(stale), clock = { now })
        assertEquals(60, reloaded.state.value.remaining)
        assertNull(reloaded.state.value.resetAtEpochSeconds)
    }
}

package com.noxmail.presentation.inbox

import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.GeneratedAddress
import com.noxmail.domain.model.InboxPage
import com.noxmail.testutil.MainDispatcherRule
import com.noxmail.testutil.RepositoryHarness
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InboxViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val harness = RepositoryHarness()

    private fun TestScope.observe(flow: StateFlow<*>): Job =
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.collect {} }

    private fun TestScope.recordMessages(flow: kotlinx.coroutines.flow.Flow<String>): MutableList<String> {
        val out = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.collect { out += it } }
        return out
    }

    private fun inboxTest(block: suspend TestScope.(InboxViewModel) -> Unit) =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            harness.secure.saveApiKey("key-1")
            val repo = harness.repository(UnconfinedTestDispatcher(testScheduler))
            val viewModel = InboxViewModel(repo)
            val job = observe(viewModel.state)
            block(viewModel)
            job.cancel()
        }

    @Test
    fun `initial load fetches uncached selected address exactly once`() = inboxTest { vm ->
        harness.seedAddress("a@nox.test")

        advanceUntilIdle()

        assertEquals(listOf("key-1" to "a@nox.test"), harness.api.inboxCalls)
        val state = vm.state.value
        assertTrue(state.isReady)
        assertEquals("a@nox.test", state.selectedAddress?.email)
        assertEquals(1, state.snapshot?.messages?.size)
        assertFalse(state.isRefreshing)
        assertNull(state.error)
        assertFalse(state.awaitingFirstLoad)

        // The screen calling onInboxOpened after the selection was already loaded adds no request.
        vm.onInboxOpened()
        advanceUntilIdle()
        assertEquals(1, harness.api.inboxCalls.size)
    }

    @Test
    fun `reopening inbox skips refresh by default and refreshes when preference is enabled`() = inboxTest { vm ->
        harness.seedAddress("a@nox.test")
        advanceUntilIdle()
        assertEquals(1, harness.api.inboxCalls.size)

        vm.onInboxOpened()
        advanceUntilIdle()
        assertEquals(1, harness.api.inboxCalls.size)

        harness.prefs.setRefreshOnOpen(true)
        vm.onInboxOpened()
        advanceUntilIdle()
        assertEquals(2, harness.api.inboxCalls.size)
    }

    @Test
    fun `no selected address performs no request`() = inboxTest { vm ->
        advanceUntilIdle()

        vm.refresh()
        vm.onInboxOpened()
        vm.onAutoRefreshTick()
        advanceUntilIdle()

        assertTrue(harness.api.inboxCalls.isEmpty())
        assertTrue(vm.state.value.isReady)
        assertNull(vm.state.value.selectedAddress)
    }

    @Test
    fun `double refresh while a request is in flight sends one request`() = inboxTest { vm ->
        harness.seedAddress("a@nox.test")
        advanceUntilIdle()
        assertEquals(1, harness.api.inboxCalls.size)

        val gate = CompletableDeferred<Unit>()
        harness.api.inboxGate = gate
        vm.refresh()
        vm.refresh()
        advanceUntilIdle()

        assertEquals(2, harness.api.inboxCalls.size)
        assertTrue(vm.state.value.isRefreshing)

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(2, harness.api.inboxCalls.size)
        assertFalse(vm.state.value.isRefreshing)
    }

    @Test
    fun `auto refresh tick refreshes active address`() = inboxTest { vm ->
        harness.seedAddress("a@nox.test")
        advanceUntilIdle()
        assertEquals(1, harness.api.inboxCalls.size)

        vm.onAutoRefreshTick()
        advanceUntilIdle()

        assertEquals(2, harness.api.inboxCalls.size)
    }

    @Test
    fun `auto refresh tick skips when budget is exhausted`() = inboxTest { vm ->
        harness.seedAddress("a@nox.test")
        advanceUntilIdle()
        // InboxViewModel compares the reset moment against the real wall clock, so use a far-future reset.
        harness.rateLimit.onResponse(429, 60, null, null, 4_000_000_000L)

        vm.onAutoRefreshTick()
        advanceUntilIdle()

        assertEquals(1, harness.api.inboxCalls.size)
    }

    @Test
    fun `locally expired address is not fetched and shows expired state`() = inboxTest { vm ->
        harness.seedAddress("old@nox.test", expiresAtSeconds = harness.nowMillis / 1000L - 5L)

        advanceUntilIdle()

        assertTrue(harness.api.inboxCalls.isEmpty())
        val state = vm.state.value
        assertNotNull(state.selectedAddress)
        assertTrue(state.selectedAddress!!.apiExpired)
        assertNull(state.snapshot)
        // Expiry has its own banner; it is not surfaced as a refresh error.
        assertNull(state.error)
        assertFalse(state.awaitingFirstLoad)

        vm.onAutoRefreshTick()
        advanceUntilIdle()
        assertTrue(harness.api.inboxCalls.isEmpty())
    }

    @Test
    fun `failed refresh records error and keeps cached messages`() = inboxTest { vm ->
        harness.seedAddress("a@nox.test")
        advanceUntilIdle()
        val cached = vm.state.value.snapshot
        assertNotNull(cached)

        harness.api.inboxResult = ApiResult.Failure(ApiError.Network)
        vm.refresh()
        advanceUntilIdle()

        val state = vm.state.value
        assertEquals(ApiError.Network, state.error)
        assertEquals(cached, state.snapshot)
        assertFalse(state.isRefreshing)
    }

    @Test
    fun `failed first load shows error without snapshot`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        harness.secure.saveApiKey("key-1")
        harness.seedAddress("a@nox.test")
        harness.api.inboxResult = ApiResult.Failure(ApiError.InvalidApiKey)
        val repo = harness.repository(UnconfinedTestDispatcher(testScheduler))
        val vm = InboxViewModel(repo)
        val job = observe(vm.state)

        advanceUntilIdle()

        assertEquals(ApiError.InvalidApiKey, vm.state.value.error)
        assertNull(vm.state.value.snapshot)
        assertFalse(vm.state.value.isRefreshing)
        job.cancel()
    }

    @Test
    fun `switching address loads inbox for the new selection`() = runSession { vm, repo ->
        harness.seedAddress("a@nox.test", selected = true)
        harness.seedAddress("b@nox.test", selected = false)
        advanceUntilIdle()
        assertEquals(listOf("key-1" to "a@nox.test"), harness.api.inboxCalls)

        vm.selectAddress("b@nox.test")
        advanceUntilIdle()

        assertEquals("b@nox.test", repo.selectedEmail.value)
        assertEquals(listOf("a@nox.test", "b@nox.test"), harness.api.inboxCalls.map { it.second })
        assertEquals("b@nox.test", vm.state.value.selectedAddress?.email)
        assertEquals(2, vm.state.value.addresses.size)
    }

    @Test
    fun `generate address reports failures honestly and resets loading`() = inboxTest { vm ->
        val messages = recordMessages(vm.messages)
        advanceUntilIdle()
        harness.api.generateResult = ApiResult.Failure(ApiError.RateLimited(1_700_000_600L))

        vm.generateAddress()
        vm.generateAddress() // ignored while in flight
        advanceUntilIdle()

        assertFalse(vm.state.value.isGenerating)
        assertEquals(1, messages.size)
        assertTrue(messages.single().contains("limit", ignoreCase = true))
    }

    @Test
    fun `generate address success selects new address and loads its inbox`() = inboxTest { vm ->
        val messages = recordMessages(vm.messages)
        advanceUntilIdle()
        harness.api.generateResult = ApiResult.Success(GeneratedAddress("new@nox.test", 1_900_000_000L, 3600L))

        vm.generateAddress()
        advanceUntilIdle()

        assertEquals(listOf("New address ready"), messages)
        assertEquals("new@nox.test", vm.state.value.selectedAddress?.email)
        assertEquals(listOf("key-1" to "new@nox.test"), harness.api.inboxCalls)
    }

    @Test
    fun `extend selected address reports result`() = inboxTest { vm ->
        harness.seedAddress("a@nox.test")
        advanceUntilIdle()
        val messages = recordMessages(vm.messages)
        advanceUntilIdle()

        vm.extendSelected()
        advanceUntilIdle()
        assertEquals(listOf("Address extended"), messages)
        assertEquals(1_900_000_600L, vm.state.value.selectedAddress?.expiresAtSeconds)

        harness.api.extendResult = ApiResult.Failure(ApiError.TelegramOwned)
        vm.extendSelected()
        advanceUntilIdle()
        assertEquals(2, messages.size)
        assertTrue(messages.last().contains("Telegram", ignoreCase = true))
    }

    private fun runSession(block: suspend TestScope.(InboxViewModel, com.noxmail.data.repository.EmailRepository) -> Unit) =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            harness.secure.saveApiKey("key-1")
            val repo = harness.repository(UnconfinedTestDispatcher(testScheduler))
            val vm = InboxViewModel(repo)
            val job = observe(vm.state)
            block(vm, repo)
            job.cancel()
        }
}

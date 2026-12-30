package com.noxmail.presentation.settings

import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.RateLimitState
import com.noxmail.domain.model.ServiceStats
import com.noxmail.testutil.MainDispatcherRule
import com.noxmail.testutil.RepositoryHarness
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val harness = RepositoryHarness()

    private fun TestScope.observe(flow: StateFlow<*>): Job =
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.collect {} }

    private fun TestScope.recordMessages(flow: Flow<String>): MutableList<String> {
        val out = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.collect { out += it } }
        return out
    }

    private fun settingsTest(
        beforeVm: RepositoryHarness.() -> Unit = {},
        block: suspend TestScope.(SettingsViewModel, MutableList<String>) -> Unit,
    ) = runTest(mainDispatcherRule.dispatcher.scheduler) {
        harness.beforeVm()
        val repo = harness.repository(UnconfinedTestDispatcher(testScheduler))
        val vm = SettingsViewModel(repo)
        val stateJob = observe(vm.state)
        val messages = recordMessages(vm.messages)
        block(vm, messages)
        stateJob.cancel()
    }

    @Test
    fun `maskApiKey never reveals more than the last four characters`() {
        assertNull(maskApiKey(null))
        assertNull(maskApiKey("   "))
        assertEquals("••••", maskApiKey("abcd"))
        assertEquals("••••", maskApiKey("  ab  "))
        assertEquals("••••••••wxyz", maskApiKey("tm_secret_wxyz"))
        assertEquals("••••••••wxyz", maskApiKey("  tm_secret_wxyz  "))
    }

    @Test
    fun `initial state reflects key preferences and stored data`() = runTest(mainDispatcherRule.dispatcher.scheduler) {
        harness.secure.saveApiKey("tm_live_key_9876")
        harness.prefs.setAutoRefreshMinutes(15)
        harness.prefs.setRefreshOnOpen(true)
        harness.seedAddress("a@nox.test", selected = true)
        harness.seedAddress("b@nox.test", selected = false)
        val repo = harness.repository(UnconfinedTestDispatcher(testScheduler))
        val vm = SettingsViewModel(repo)
        val job = observe(vm.state)

        advanceUntilIdle()

        val state = vm.state.value
        assertTrue(state.hasApiKey)
        assertEquals("••••••••9876", state.maskedKey)
        assertEquals(15, state.autoRefreshMinutes)
        assertTrue(state.refreshOnOpen)
        assertEquals(2, state.addressCount)
        assertFalse(state.isRemovingKey)
        assertFalse(state.isClearingHistory)
        assertFalse(state.keyDialog.open)
        job.cancel()
    }

    @Test
    fun `refresh preferences persist allowed intervals`() = settingsTest { vm, _ ->
        advanceUntilIdle()

        vm.setAutoRefreshMinutes(5)
        advanceUntilIdle()
        assertEquals(5, vm.state.value.autoRefreshMinutes)
        assertEquals(5, harness.prefs.autoRefreshMinutes.value)

        // Invalid intervals are ignored.
        vm.setAutoRefreshMinutes(-1)
        vm.setAutoRefreshMinutes(1441)
        advanceUntilIdle()
        assertEquals(5, harness.prefs.autoRefreshMinutes.value)

        vm.setAutoRefreshMinutes(1440)
        advanceUntilIdle()
        assertEquals(1440, harness.prefs.autoRefreshMinutes.value)

        vm.setAutoRefreshMinutes(0)
        advanceUntilIdle()
        assertEquals(0, vm.state.value.autoRefreshMinutes)

        vm.setRefreshOnOpen(true)
        advanceUntilIdle()
        assertTrue(vm.state.value.refreshOnOpen)
        assertTrue(harness.prefs.refreshOnOpen.value)

        vm.setRefreshOnOpen(true)
        vm.setRefreshOnOpen(false)
        advanceUntilIdle()
        assertFalse(harness.prefs.refreshOnOpen.value)
    }

    @Test
    fun `changing key validates saves and clears dialog on success`() = settingsTest { vm, messages ->
        harness.secure.saveApiKey("old_key_1111")
        harness.seedAddress("old@nox.test", selected = true)
        harness.api.validateResult = ApiResult.Success(ServiceStats(1, 1, 0))
        advanceUntilIdle()

        vm.openKeyDialog()
        advanceUntilIdle()
        assertTrue(vm.state.value.keyDialog.open)
        assertFalse(vm.state.value.keyDialog.canSubmit)

        vm.onKeyInputChange("  new_key_2222  ")
        vm.toggleKeyVisibility()
        advanceUntilIdle()
        assertEquals("new_key_2222", vm.state.value.keyDialog.input)
        assertTrue(vm.state.value.keyDialog.visible)
        assertTrue(vm.state.value.keyDialog.canSubmit)

        vm.submitKey()
        advanceUntilIdle()

        assertFalse(vm.state.value.keyDialog.open)
        assertNull(vm.state.value.keyDialog.error)
        assertTrue(vm.state.value.hasApiKey)
        assertEquals("••••••••2222", vm.state.value.maskedKey)
        assertEquals("new_key_2222", harness.secure.getApiKey())
        assertEquals(listOf("new_key_2222"), harness.api.validateCalls)
        assertEquals(listOf("API key updated"), messages)
        // Data belonging to the old key is cleared.
        assertTrue(harness.dao.stored.isEmpty())
    }

    @Test
    fun `failed key validation keeps dialog open with inline error`() = settingsTest(
        beforeVm = { secure.saveApiKey("old_key_1111") },
    ) { vm, messages ->
        val gate = CompletableDeferred<Unit>()
        harness.api.validateGate = gate
        harness.api.validateResult = ApiResult.Failure(ApiError.InvalidApiKey)
        advanceUntilIdle()
        assertEquals("••••••••1111", vm.state.value.maskedKey)

        vm.openKeyDialog()
        vm.onKeyInputChange("bad_key")
        vm.submitKey()
        advanceUntilIdle()
        // While the request is in flight the dialog shows progress and blocks dismissal/edits.
        assertTrue(vm.state.value.keyDialog.inProgress)
        vm.dismissKeyDialog()
        vm.onKeyInputChange("ignored")
        advanceUntilIdle()
        assertTrue(vm.state.value.keyDialog.open)
        assertEquals("bad_key", vm.state.value.keyDialog.input)

        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(vm.state.value.keyDialog.open)
        assertFalse(vm.state.value.keyDialog.inProgress)
        assertEquals(ApiError.InvalidApiKey, vm.state.value.keyDialog.error)
        assertEquals("bad_key", vm.state.value.keyDialog.input)
        assertTrue(messages.isEmpty())
        assertEquals("old_key_1111", harness.secure.getApiKey())
        assertEquals("••••••••1111", vm.state.value.maskedKey)
    }

    @Test
    fun `blank key submission shows error without network request`() = settingsTest { vm, _ ->
        advanceUntilIdle()
        vm.openKeyDialog()
        vm.onKeyInputChange("   ")
        advanceUntilIdle()

        assertFalse(vm.state.value.keyDialog.canSubmit)
        assertEquals("", vm.state.value.keyDialog.input)
        // Even if invoked directly, a blank value is rejected locally.
        vm.submitKey()
        advanceUntilIdle()

        assertEquals(ApiError.MissingApiKey, vm.state.value.keyDialog.error)
        assertTrue(harness.api.validateCalls.isEmpty())
        assertTrue(vm.state.value.keyDialog.open)
    }

    @Test
    fun `key dialog dismisses when idle only`() = settingsTest { vm, _ ->
        vm.openKeyDialog()
        vm.onKeyInputChange("abc")
        vm.onKeyInputChange("abc")
        vm.dismissKeyDialog()
        advanceUntilIdle()

        assertFalse(vm.state.value.keyDialog.open)
        assertEquals("", vm.state.value.keyDialog.input)
    }

    @Test
    fun `repeated submit while validating sends a single validation request`() = settingsTest { vm, _ ->
        val gate = CompletableDeferred<Unit>()
        harness.api.validateGate = gate
        harness.api.validateResult = ApiResult.Success(ServiceStats(1, 1, 0))
        vm.openKeyDialog()
        vm.onKeyInputChange("slow_key")

        vm.submitKey()
        vm.submitKey()
        advanceUntilIdle()

        assertEquals(listOf("slow_key"), harness.api.validateCalls)
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(vm.state.value.keyDialog.open)
    }

    @Test
    fun `removing key clears local data and reports no key`() = settingsTest { vm, _ ->
        harness.secure.saveApiKey("tm_live_key_9876")
        harness.seedAddress("a@nox.test", selected = true)
        advanceUntilIdle()

        vm.removeApiKey()
        advanceUntilIdle()

        assertFalse(vm.state.value.hasApiKey)
        assertNull(vm.state.value.maskedKey)
        assertFalse(vm.state.value.isRemovingKey)
        assertFalse(harness.secure.hasApiKey())
        assertTrue(harness.dao.stored.isEmpty())
        assertNull(harness.prefs.selectedEmail.value)
    }

    @Test
    fun `clear local history keeps key and budget and reports success`() = settingsTest { vm, messages ->
        harness.secure.saveApiKey("tm_live_key_9876")
        harness.seedAddress("a@nox.test", selected = true)
        harness.rateLimit.onResponse(200, 60, 40, harness.nowMillis / 1000L + 600L, null)
        advanceUntilIdle()

        vm.clearLocalHistory()
        advanceUntilIdle()

        assertTrue(harness.dao.stored.isEmpty())
        assertEquals(0, vm.state.value.addressCount)
        assertFalse(vm.state.value.isClearingHistory)
        assertEquals(listOf("Local history cleared"), messages)
        assertEquals("tm_live_key_9876", harness.secure.getApiKey())
        assertEquals(40, vm.state.value.rateLimit.remaining)
    }

    @Test
    fun `api usage state reflects rate limit updates`() = settingsTest { vm, _ ->
        advanceUntilIdle()
        assertEquals(RateLimitState.Unknown, vm.state.value.rateLimit)

        harness.rateLimit.onResponse(200, 60, 12, harness.nowMillis / 1000L + 900L, null)
        advanceUntilIdle()

        assertEquals(60, vm.state.value.rateLimit.limit)
        assertEquals(12, vm.state.value.rateLimit.remaining)
        assertEquals(harness.nowMillis / 1000L + 900L, vm.state.value.rateLimit.resetAtEpochSeconds)
    }
}

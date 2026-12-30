package com.noxmail.presentation.history

import com.noxmail.testutil.MainDispatcherRule
import com.noxmail.testutil.RepositoryHarness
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
class HistoryViewModelTest {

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

    private fun historyTest(
        block: suspend TestScope.(HistoryViewModel, MutableList<String>) -> Unit,
    ) = runTest(mainDispatcherRule.dispatcher.scheduler) {
        harness.secure.saveApiKey("key-1")
        val repo = harness.repository(UnconfinedTestDispatcher(testScheduler))
        val vm = HistoryViewModel(repo)
        val stateJob = observe(vm.state)
        val messages = recordMessages(vm.messages)
        block(vm, messages)
        stateJob.cancel()
    }

    @Test
    fun `shows every stored address with current selection`() = historyTest { vm, _ ->
        harness.seedAddress("a@nox.test", selected = true)
        harness.seedAddress("b@nox.test", isActive = false, selected = false)

        advanceUntilIdle()

        assertEquals(setOf("a@nox.test", "b@nox.test"), vm.state.value.addresses.map { it.email }.toSet())
        assertEquals("a@nox.test", vm.state.value.selectedEmail)
        assertFalse(vm.state.value.isClearing)
    }

    @Test
    fun `use selects and restores address to workspace without network`() = historyTest { vm, messages ->
        harness.seedAddress("a@nox.test", selected = true)
        harness.seedAddress("b@nox.test", isActive = false, selected = false)
        advanceUntilIdle()

        vm.use("b@nox.test")
        advanceUntilIdle()

        assertEquals("b@nox.test", vm.state.value.selectedEmail)
        assertTrue(harness.dao.getByEmail("b@nox.test")!!.isActive)
        assertTrue(harness.dao.getByEmail("a@nox.test")!!.isActive)
        assertEquals(listOf("Now using b@nox.test"), messages)
        assertTrue(harness.api.inboxCalls.isEmpty())
    }

    @Test
    fun `remove local forgets one address and reports it`() = historyTest { vm, messages ->
        harness.seedAddress("a@nox.test", selected = true)
        harness.seedAddress("b@nox.test", isActive = false, selected = false)
        advanceUntilIdle()

        vm.removeLocal("b@nox.test")
        advanceUntilIdle()

        assertEquals(listOf("a@nox.test"), vm.state.value.addresses.map { it.email })
        assertNull(vm.state.value.busyEmail)
        assertEquals(listOf("Removed from this device"), messages)
        assertTrue(harness.api.deleteCalls.isEmpty())
        assertEquals("a@nox.test", harness.prefs.selectedEmail.value)
    }

    @Test
    fun `clear all removes local history keeps key and reports success`() = historyTest { vm, messages ->
        harness.seedAddress("a@nox.test", selected = true)
        harness.seedAddress("b@nox.test", isActive = false, selected = false)
        advanceUntilIdle()

        vm.clearAllLocal()
        advanceUntilIdle()

        assertTrue(vm.state.value.addresses.isEmpty())
        assertNull(vm.state.value.selectedEmail)
        assertFalse(vm.state.value.isClearing)
        assertEquals(listOf("Local history cleared"), messages)
        assertTrue(harness.secure.hasApiKey())
    }
}

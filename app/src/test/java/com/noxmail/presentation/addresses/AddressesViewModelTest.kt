package com.noxmail.presentation.addresses

import com.noxmail.domain.model.AddressStatus
import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.ExtendedExpiry
import com.noxmail.domain.model.GeneratedAddress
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
class AddressesViewModelTest {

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

    private fun addressesTest(
        block: suspend TestScope.(AddressesViewModel, MutableList<String>) -> Unit,
    ) = runTest(mainDispatcherRule.dispatcher.scheduler) {
        harness.secure.saveApiKey("key-1")
        val repo = harness.repository(UnconfinedTestDispatcher(testScheduler))
        val vm = AddressesViewModel(repo)
        val stateJob = observe(vm.state)
        val messages = recordMessages(vm.messages)
        block(vm, messages)
        stateJob.cancel()
    }

    @Test
    fun `exposes active addresses and selection`() = addressesTest { vm, _ ->
        harness.seedAddress("a@nox.test", selected = true)
        harness.seedAddress("b@nox.test", isActive = false, selected = false)

        advanceUntilIdle()

        assertEquals(listOf("a@nox.test"), vm.state.value.addresses.map { it.email })
        assertEquals("a@nox.test", vm.state.value.selectedEmail)
        assertFalse(vm.state.value.isGenerating)
    }

    @Test
    fun `generate adds address selects it and reports success`() = addressesTest { vm, messages ->
        harness.api.generateResult = ApiResult.Success(GeneratedAddress("new@nox.test", 1_900_000_000L, 3600L))

        vm.generate()
        advanceUntilIdle()

        assertEquals(listOf("new@nox.test"), vm.state.value.addresses.map { it.email })
        assertEquals("new@nox.test", vm.state.value.selectedEmail)
        assertFalse(vm.state.value.isGenerating)
        assertEquals(listOf("New address ready"), messages)
    }

    @Test
    fun `generate failure leaves list unchanged and reports error`() = addressesTest { vm, messages ->
        harness.api.generateResult = ApiResult.Failure(ApiError.RateLimited(1_700_000_600L))

        vm.generate()
        advanceUntilIdle()

        assertTrue(vm.state.value.addresses.isEmpty())
        assertFalse(vm.state.value.isGenerating)
        assertEquals(1, messages.size)
        assertTrue(messages.single().contains("limit", ignoreCase = true))
    }

    @Test
    fun `select switches current address without network`() = addressesTest { vm, messages ->
        harness.seedAddress("a@nox.test", selected = true)
        harness.seedAddress("b@nox.test", selected = false)
        advanceUntilIdle()

        vm.select("b@nox.test")
        advanceUntilIdle()

        assertEquals("b@nox.test", vm.state.value.selectedEmail)
        assertEquals(listOf("Now using b@nox.test"), messages)
        assertTrue(harness.api.inboxCalls.isEmpty())
    }

    @Test
    fun `check status success active and expired failure messages`() = addressesTest { vm, messages ->
        harness.seedAddress("a@nox.test", selected = true)
        advanceUntilIdle()
        harness.api.statusResult = ApiResult.Success(
            AddressStatus("a@nox.test", true, 1_950_000_000L, false, false, 3600L),
        )

        vm.checkStatus("a@nox.test")
        advanceUntilIdle()
        assertNull(vm.state.value.checkingStatusEmail)
        assertEquals(listOf("Address is active"), messages)
        assertEquals(1_950_000_000L, vm.state.value.addresses.single().expiresAtSeconds)

        harness.api.statusResult = ApiResult.Failure(ApiError.ExpiredAddress)
        vm.checkStatus("a@nox.test")
        advanceUntilIdle()
        assertEquals("This address has expired.", messages.last())
        assertTrue(vm.state.value.addresses.single().apiExpired)
    }

    @Test
    fun `check status maps other errors through api messages`() = addressesTest { vm, messages ->
        harness.seedAddress("a@nox.test", selected = true)
        advanceUntilIdle()
        harness.api.statusResult = ApiResult.Failure(ApiError.Network)

        vm.checkStatus("a@nox.test")
        advanceUntilIdle()

        assertEquals(1, messages.size)
        assertTrue(messages.single().contains("internet", ignoreCase = true))
    }

    @Test
    fun `extend success and failure are reported`() = addressesTest { vm, messages ->
        harness.seedAddress("a@nox.test", selected = true)
        advanceUntilIdle()

        vm.extend("a@nox.test")
        advanceUntilIdle()
        assertEquals(listOf("Address extended"), messages)
        assertNull(vm.state.value.extendingEmail)
        assertEquals(1_900_000_600L, vm.state.value.addresses.single().expiresAtSeconds)

        harness.api.extendResult = ApiResult.Failure(ApiError.TelegramOwned)
        vm.extend("a@nox.test")
        advanceUntilIdle()
        assertTrue(messages.last().contains("Telegram", ignoreCase = true))
    }

    @Test
    fun `delete remotely removes address only on success`() = addressesTest { vm, messages ->
        harness.seedAddress("a@nox.test", selected = true)
        advanceUntilIdle()
        harness.api.deleteResult = ApiResult.Failure(ApiError.NotFound)

        vm.deleteRemotely("a@nox.test")
        advanceUntilIdle()
        assertEquals(1, vm.state.value.addresses.size)
        assertTrue(messages.last().contains("couldn't find", ignoreCase = true))

        harness.api.deleteResult = ApiResult.Success(Unit)
        vm.deleteRemotely("a@nox.test")
        advanceUntilIdle()
        assertTrue(vm.state.value.addresses.isEmpty())
        assertEquals("Deleted on NoxFake", messages.last())
        assertEquals(2, harness.api.deleteCalls.size)
    }

    @Test
    fun `remove from addresses is local only and keeps history`() = addressesTest { vm, messages ->
        harness.seedAddress("a@nox.test", selected = true)
        advanceUntilIdle()

        vm.removeFromAddresses("a@nox.test")
        advanceUntilIdle()

        assertTrue(vm.state.value.addresses.isEmpty())
        assertNull(vm.state.value.selectedEmail)
        assertEquals(1, harness.dao.stored.size)
        assertTrue(harness.api.deleteCalls.isEmpty())
        assertEquals("Removed from Addresses. It's still in History.", messages.single())
    }
}

package com.noxmail.presentation.onboarding

import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.ServiceStats
import com.noxmail.testutil.MainDispatcherRule
import com.noxmail.testutil.RepositoryHarness
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class OnboardingViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val harness = RepositoryHarness()

    private fun onboardingTest(block: suspend TestScope.(OnboardingViewModel) -> Unit) =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val viewModel = OnboardingViewModel(harness.repository(UnconfinedTestDispatcher(testScheduler)))
            block(viewModel)
        }

    @Test
    fun `initial state is empty and cannot submit`() = onboardingTest { vm ->
        assertFalse(vm.state.value.canSubmit)
        assertFalse(vm.state.value.completed)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `key input is trimmed and enables submit`() = onboardingTest { vm ->
        vm.onKeyChange("  tm_abc123  ")
        assertEquals("tm_abc123", vm.state.value.apiKey)
        assertTrue(vm.state.value.canSubmit)
        assertFalse(vm.state.value.showKey)

        vm.onToggleVisibility()
        assertTrue(vm.state.value.showKey)
        vm.onToggleVisibility()
        assertFalse(vm.state.value.showKey)
    }

    @Test
    fun `blank submission reports missing key without calling API`() = onboardingTest { vm ->
        vm.onKeyChange("   ")
        vm.onSubmit()
        advanceUntilIdle()

        assertEquals(ApiError.MissingApiKey, vm.state.value.error)
        assertFalse(vm.state.value.completed)
        assertTrue(harness.api.validateCalls.isEmpty())
        assertFalse(harness.secure.hasApiKey())
    }

    @Test
    fun `successful validation saves key and completes`() = onboardingTest { vm ->
        harness.api.validateResult = ApiResult.Success(ServiceStats(1, 1, 0))
        vm.onKeyChange("  tm_good_key  ")

        vm.onSubmit()
        // While the request is in flight the state shows progress and blocks resubmission.
        assertTrue(vm.state.value.isValidating)
        assertFalse(vm.state.value.canSubmit)
        advanceUntilIdle()

        assertFalse(vm.state.value.isValidating)
        assertTrue(vm.state.value.completed)
        assertNull(vm.state.value.error)
        assertFalse(vm.state.value.canSubmit)
        assertEquals(listOf("tm_good_key"), harness.api.validateCalls)
        assertEquals("tm_good_key", harness.secure.getApiKey())
    }

    @Test
    fun `failed validation shows error and does not store key`() = onboardingTest { vm ->
        harness.api.validateResult = ApiResult.Failure(ApiError.InvalidApiKey)
        vm.onKeyChange("tm_bad_key")

        vm.onSubmit()
        advanceUntilIdle()

        assertEquals(ApiError.InvalidApiKey, vm.state.value.error)
        assertFalse(vm.state.value.completed)
        assertFalse(vm.state.value.isValidating)
        assertFalse(harness.secure.hasApiKey())
    }

    @Test
    fun `editing the key clears a previous error`() = onboardingTest { vm ->
        harness.api.validateResult = ApiResult.Failure(ApiError.Network)
        vm.onKeyChange("tm_bad_key")
        vm.onSubmit()
        advanceUntilIdle()
        assertEquals(ApiError.Network, vm.state.value.error)

        vm.onKeyChange("tm_bad_key2")

        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.canSubmit)
    }

    @Test
    fun `repeated submit while validating sends a single request`() = onboardingTest { vm ->
        val gate = CompletableDeferred<Unit>()
        harness.api.validateGate = gate
        vm.onKeyChange("tm_slow_key")

        vm.onSubmit()
        vm.onSubmit()
        vm.onKeyChange("tm_other_key") // ignored while validating
        advanceUntilIdle()

        assertEquals(listOf("tm_slow_key"), harness.api.validateCalls)
        assertEquals("tm_slow_key", vm.state.value.apiKey)
        assertTrue(vm.state.value.isValidating)

        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(vm.state.value.completed)
        assertEquals(1, harness.api.validateCalls.size)
    }
}

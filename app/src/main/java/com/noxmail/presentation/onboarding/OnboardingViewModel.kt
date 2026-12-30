package com.noxmail.presentation.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxmail.data.repository.EmailRepository
import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Drives the first-run API key setup: masked input, validation through NoxFake's side-effect-free
 * `stats` action, and encrypted storage on success.
 */
class OnboardingViewModel(
    private val repository: EmailRepository,
) : ViewModel() {

    data class UiState(
        val apiKey: String = "",
        val showKey: Boolean = false,
        val isValidating: Boolean = false,
        val error: ApiError? = null,
        val completed: Boolean = false,
    ) {
        val canSubmit: Boolean get() = apiKey.isNotBlank() && !isValidating && !completed
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun onKeyChange(value: String) {
        if (_state.value.isValidating) return
        // Keys never contain whitespace; trimming as the user pastes avoids invisible failures.
        _state.update { it.copy(apiKey = value.trim(), error = null) }
    }

    fun onToggleVisibility() {
        _state.update { it.copy(showKey = !it.showKey) }
    }

    fun onSubmit() {
        val current = _state.value
        if (current.isValidating || current.completed) return
        if (current.apiKey.isBlank()) {
            _state.update { it.copy(error = ApiError.MissingApiKey) }
            return
        }
        // Set synchronously so a double tap or IME "Done" cannot start a second validation.
        _state.update { it.copy(isValidating = true, error = null) }
        viewModelScope.launch {
            when (val result = repository.validateAndSaveApiKey(current.apiKey)) {
                is ApiResult.Success -> _state.update {
                    it.copy(isValidating = false, error = null, completed = true)
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(isValidating = false, error = result.error)
                }
            }
        }
    }
}

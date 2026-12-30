package com.noxmail.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxmail.data.preferences.UserPreferences
import com.noxmail.data.repository.EmailRepository
import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.RateLimitState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Shows only the last four characters of an API key so it can be recognised but not read. */
internal fun maskApiKey(key: String?): String? {
    val value = key?.trim().orEmpty()
    if (value.isEmpty()) return null
    if (value.length <= 4) return "••••"
    return "••••••••" + value.takeLast(4)
}

/**
 * State holder for Settings: API key lifecycle, refresh preferences, local data and the shared
 * hourly request budget. All persistence goes through the repository / preferences.
 */
class SettingsViewModel(
    private val repository: EmailRepository,
) : ViewModel() {

    data class KeyDialogState(
        val open: Boolean = false,
        val input: String = "",
        val visible: Boolean = false,
        val inProgress: Boolean = false,
        val error: ApiError? = null,
    ) {
        val canSubmit: Boolean get() = input.isNotBlank() && !inProgress
    }

    data class UiState(
        val hasApiKey: Boolean = true,
        val maskedKey: String? = null,
        val autoRefreshMinutes: Int = 0,
        val refreshOnOpen: Boolean = false,
        val rateLimit: RateLimitState = RateLimitState.Unknown,
        val addressCount: Int = 0,
        val isRemovingKey: Boolean = false,
        val isClearingHistory: Boolean = false,
        val keyDialog: KeyDialogState = KeyDialogState(),
    )

    private data class KeySlice(
        val hasKey: Boolean,
        val maskedKey: String?,
        val removing: Boolean,
        val dialog: KeyDialogState,
    )

    private data class PrefSlice(
        val autoRefreshMinutes: Int,
        val refreshOnOpen: Boolean,
        val rateLimit: RateLimitState,
        val clearingHistory: Boolean,
    )

    private val hasKey = MutableStateFlow(repository.hasApiKey())
    private val maskedKey = MutableStateFlow(maskApiKey(repository.currentApiKey()))
    private val removingKey = MutableStateFlow(false)
    private val clearingHistory = MutableStateFlow(false)
    private val keyDialog = MutableStateFlow(KeyDialogState())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private val keySlice = combine(hasKey, maskedKey, removingKey, keyDialog) { key, masked, removing, dialog ->
        KeySlice(key, masked, removing, dialog)
    }

    private val prefSlice = combine(
        repository.autoRefreshMinutes,
        repository.refreshOnOpen,
        repository.rateLimit,
        clearingHistory,
    ) { minutes, onOpen, limit, clearing ->
        PrefSlice(minutes, onOpen, limit, clearing)
    }

    val state: StateFlow<UiState> = combine(
        repository.allAddresses.map { it.size },
        keySlice,
        prefSlice,
    ) { count, keys, prefs ->
        UiState(
            hasApiKey = keys.hasKey,
            maskedKey = keys.maskedKey,
            autoRefreshMinutes = prefs.autoRefreshMinutes,
            refreshOnOpen = prefs.refreshOnOpen,
            rateLimit = prefs.rateLimit,
            addressCount = count,
            isRemovingKey = keys.removing,
            isClearingHistory = prefs.clearingHistory,
            keyDialog = keys.dialog,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UiState(
            hasApiKey = hasKey.value,
            maskedKey = maskedKey.value,
            autoRefreshMinutes = repository.autoRefreshMinutes.value,
            refreshOnOpen = repository.refreshOnOpen.value,
            rateLimit = repository.rateLimit.value,
        ),
    )

    // -----------------------------------------------------------------------------------------
    // API key
    // -----------------------------------------------------------------------------------------

    fun openKeyDialog() {
        keyDialog.value = KeyDialogState(open = true)
    }

    fun dismissKeyDialog() {
        if (keyDialog.value.inProgress) return
        keyDialog.value = KeyDialogState()
    }

    fun onKeyInputChange(value: String) {
        if (keyDialog.value.inProgress) return
        keyDialog.update { it.copy(input = value.trim(), error = null) }
    }

    fun toggleKeyVisibility() {
        keyDialog.update { it.copy(visible = !it.visible) }
    }

    /**
     * Validates the entered key with `stats` (1 request on the new key) and saves it encrypted.
     * A different key clears local addresses/history and the old budget snapshot in the repository.
     */
    fun submitKey() {
        val dialog = keyDialog.value
        if (dialog.inProgress) return
        val candidate = dialog.input.trim()
        if (candidate.isEmpty()) {
            keyDialog.update { it.copy(error = ApiError.MissingApiKey) }
            return
        }
        keyDialog.update { it.copy(inProgress = true, error = null) }
        viewModelScope.launch {
            when (val result = repository.validateAndSaveApiKey(candidate)) {
                is ApiResult.Success -> {
                    hasKey.value = true
                    maskedKey.value = maskApiKey(candidate)
                    keyDialog.value = KeyDialogState()
                    _messages.trySend("API key updated")
                }

                is ApiResult.Failure -> {
                    keyDialog.update { it.copy(inProgress = false, error = result.error) }
                }
            }
        }
    }

    /**
     * Removes the API key and every address, cached message, selection and budget snapshot that
     * belonged to it on this device. Nothing is deleted on NoxFake.
     */
    fun removeApiKey() {
        if (removingKey.value) return
        removingKey.value = true
        viewModelScope.launch {
            try {
                repository.removeApiKey()
                maskedKey.value = null
                hasKey.value = false
            } finally {
                removingKey.value = false
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Refresh preferences
    // -----------------------------------------------------------------------------------------

    fun setAutoRefreshMinutes(minutes: Int) {
        if (minutes != 0 && minutes !in 1..UserPreferences.MAX_AUTO_REFRESH_MINUTES) return
        if (minutes == repository.autoRefreshMinutes.value) return
        repository.setAutoRefreshMinutes(minutes)
    }

    fun setRefreshOnOpen(enabled: Boolean) {
        if (enabled == repository.refreshOnOpen.value) return
        repository.setRefreshOnOpen(enabled)
    }

    // -----------------------------------------------------------------------------------------
    // Local data
    // -----------------------------------------------------------------------------------------

    /** Local-only clear. Keeps the API key and budget snapshot; NoxFake data is untouched. */
    fun clearLocalHistory() {
        if (clearingHistory.value) return
        clearingHistory.value = true
        viewModelScope.launch {
            try {
                repository.clearLocalHistory()
                _messages.trySend("Local history cleared")
            } finally {
                clearingHistory.value = false
            }
        }
    }
}

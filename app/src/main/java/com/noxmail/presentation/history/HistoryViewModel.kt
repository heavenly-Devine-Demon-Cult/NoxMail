package com.noxmail.presentation.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxmail.data.repository.EmailRepository
import com.noxmail.domain.model.TempAddress
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * State holder for the History tab: every address this device remembers, plus local-only removal
 * actions. Nothing here deletes an address on NoxFake.
 */
class HistoryViewModel(
    private val repository: EmailRepository,
) : ViewModel() {

    data class UiState(
        val addresses: List<TempAddress> = emptyList(),
        val selectedEmail: String? = null,
        val isClearing: Boolean = false,
        val busyEmail: String? = null,
    )

    private val clearing = MutableStateFlow(false)
    private val busyEmail = MutableStateFlow<String?>(null)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    val state: StateFlow<UiState> = combine(
        repository.allAddresses,
        repository.selectedEmail,
        clearing,
        busyEmail,
    ) { addresses, selected, isClearing, busy ->
        UiState(
            addresses = addresses,
            selectedEmail = selected,
            isClearing = isClearing,
            busyEmail = busy,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UiState(),
    )

    /** Makes [email] current again and puts it back into the Addresses workspace. No network call. */
    fun use(email: String) {
        if (state.value.selectedEmail == email) return
        viewModelScope.launch {
            if (repository.selectAddress(email)) {
                _messages.trySend("Now using $email")
            }
        }
    }

    /** Local-only: forgets one address record on this device. Nothing is deleted on NoxFake. */
    fun removeLocal(email: String) {
        if (busyEmail.value != null) return
        busyEmail.value = email
        viewModelScope.launch {
            try {
                repository.removeLocalRecord(email)
                _messages.trySend("Removed from this device")
            } finally {
                busyEmail.value = null
            }
        }
    }

    /**
     * Local-only: clears every address, cached message and the selection on this device. The API
     * key and NoxFake's data are untouched.
     */
    fun clearAllLocal() {
        if (clearing.value) return
        clearing.value = true
        viewModelScope.launch {
            try {
                repository.clearLocalHistory()
                _messages.trySend("Local history cleared")
            } finally {
                clearing.value = false
            }
        }
    }
}

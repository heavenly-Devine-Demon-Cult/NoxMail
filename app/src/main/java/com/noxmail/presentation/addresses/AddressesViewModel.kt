package com.noxmail.presentation.addresses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxmail.data.repository.EmailRepository
import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.RateLimitState
import com.noxmail.domain.model.TempAddress
import com.noxmail.presentation.components.apiErrorMessage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * State holder for the Addresses workspace: generating, selecting, extending, checking and
 * removing addresses. Every API-backed action reports its real outcome through [messages].
 */
class AddressesViewModel(
    private val repository: EmailRepository,
) : ViewModel() {

    private data class Operations(
        val generating: Boolean = false,
        val checkingStatusEmail: String? = null,
        val extendingEmail: String? = null,
        val deletingEmail: String? = null,
    )

    data class UiState(
        val addresses: List<TempAddress> = emptyList(),
        val selectedEmail: String? = null,
        val isGenerating: Boolean = false,
        val checkingStatusEmail: String? = null,
        val extendingEmail: String? = null,
        val deletingEmail: String? = null,
        val rateLimit: RateLimitState = RateLimitState.Unknown,
    )

    private val operations = MutableStateFlow(Operations())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    val state: StateFlow<UiState> = combine(
        repository.activeAddresses,
        repository.selectedEmail,
        operations,
        repository.rateLimit,
    ) { addresses, selected, ops, rateLimit ->
        UiState(
            addresses = addresses,
            selectedEmail = selected,
            isGenerating = ops.generating,
            checkingStatusEmail = ops.checkingStatusEmail,
            extendingEmail = ops.extendingEmail,
            deletingEmail = ops.deletingEmail,
            rateLimit = rateLimit,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UiState(rateLimit = repository.rateLimit.value),
    )

    /** Calls `generate` and makes the new address current (1 request from the shared budget). */
    fun generate() {
        if (operations.value.generating) return
        operations.update { it.copy(generating = true) }
        viewModelScope.launch {
            try {
                when (val result = repository.generateAddress()) {
                    is ApiResult.Success -> _messages.trySend("New address ready")
                    is ApiResult.Failure -> _messages.trySend(apiErrorMessage(result.error))
                }
            } finally {
                operations.update { it.copy(generating = false) }
            }
        }
    }

    /** Makes [email] the current address without calling the network. */
    fun select(email: String) {
        if (state.value.selectedEmail == email) return
        viewModelScope.launch {
            if (repository.selectAddress(email)) {
                _messages.trySend("Now using $email")
            }
        }
    }

    /** Calls `status` to ask NoxFake whether the address is still active (1 request). */
    fun checkStatus(email: String) {
        if (operations.value.checkingStatusEmail != null) return
        operations.update { it.copy(checkingStatusEmail = email) }
        viewModelScope.launch {
            try {
                when (val result = repository.checkAddressStatus(email)) {
                    is ApiResult.Success -> _messages.trySend("Address is active")
                    is ApiResult.Failure -> {
                        val text = if (result.error == ApiError.ExpiredAddress) {
                            "This address has expired."
                        } else {
                            apiErrorMessage(result.error)
                        }
                        _messages.trySend(text)
                    }
                }
            } finally {
                operations.update { it.copy(checkingStatusEmail = null) }
            }
        }
    }

    /** Calls `extend` to lengthen the address lifetime (1 request). */
    fun extend(email: String) {
        if (operations.value.extendingEmail != null) return
        operations.update { it.copy(extendingEmail = email) }
        viewModelScope.launch {
            try {
                when (val result = repository.extendAddress(email)) {
                    is ApiResult.Success -> _messages.trySend("Address extended")
                    is ApiResult.Failure -> _messages.trySend(apiErrorMessage(result.error))
                }
            } finally {
                operations.update { it.copy(extendingEmail = null) }
            }
        }
    }

    /**
     * Calls `delete` on NoxFake (permanent, 1 request). The local record is removed only when
     * NoxFake confirms `ok: true`; otherwise the address stays and the error is reported.
     */
    fun deleteRemotely(email: String) {
        if (operations.value.deletingEmail != null) return
        operations.update { it.copy(deletingEmail = email) }
        viewModelScope.launch {
            try {
                when (val result = repository.deleteAddressRemotely(email)) {
                    is ApiResult.Success -> _messages.trySend("Deleted on NoxFake")
                    is ApiResult.Failure -> _messages.trySend(apiErrorMessage(result.error))
                }
            } finally {
                operations.update { it.copy(deletingEmail = null) }
            }
        }
    }

    /** Local-only: hides [email] from Addresses. It stays in History and on NoxFake. */
    fun removeFromAddresses(email: String) {
        viewModelScope.launch {
            repository.removeFromAddresses(email)
            _messages.trySend("Removed from Addresses. It's still in History.")
        }
    }
}

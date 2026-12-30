package com.noxmail.presentation.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxmail.data.repository.EmailRepository
import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.InboxSnapshot
import com.noxmail.domain.model.RateLimitState
import com.noxmail.domain.model.TempAddress
import com.noxmail.presentation.components.apiErrorMessage
import kotlinx.coroutines.Job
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
 * State holder for the Inbox tab.
 *
 * Refresh rules enforced here:
 *  - at most one inbox refresh is in flight at any time (manual taps, pull-style refreshes,
 *    initial loads and timer ticks all share one job);
 *  - an address is fetched automatically only once per selection when no cached inbox exists for
 *    this process, or when the user opted into "Refresh when Inbox opens";
 *  - the auto-refresh ticker is owned by the screen, so nothing polls while Inbox is not visible;
 *  - every request still goes through the repository's shared rate-limit manager.
 */
class InboxViewModel(
    private val repository: EmailRepository,
) : ViewModel() {

    private data class RefreshUi(
        val email: String? = null,
        val isRefreshing: Boolean = false,
        val error: ApiError? = null,
    )

    private data class AddressSlice(
        val address: TempAddress?,
        val active: List<TempAddress>,
        val snapshot: InboxSnapshot?,
        val isRefreshing: Boolean,
        val error: ApiError?,
    )

    private data class OptionSlice(
        val autoRefreshMinutes: Int,
        val rateLimit: RateLimitState,
        val isGenerating: Boolean,
        val isExtending: Boolean,
        val isReady: Boolean,
    )

    data class UiState(
        val isReady: Boolean = false,
        val selectedAddress: TempAddress? = null,
        val addresses: List<TempAddress> = emptyList(),
        val snapshot: InboxSnapshot? = null,
        val isRefreshing: Boolean = false,
        val error: ApiError? = null,
        val isGenerating: Boolean = false,
        val isExtending: Boolean = false,
        val autoRefreshMinutes: Int = 0,
        val rateLimit: RateLimitState = RateLimitState.Unknown,
    ) {
        /** True when the selected address has neither a cached inbox nor a failure to show yet. */
        val awaitingFirstLoad: Boolean
            get() = selectedAddress != null &&
                snapshot == null &&
                error == null &&
                !selectedAddress.apiExpired
    }

    private val refreshUi = MutableStateFlow(RefreshUi())
    private val generating = MutableStateFlow(false)
    private val extending = MutableStateFlow(false)
    private val dataLoaded = MutableStateFlow(false)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private var refreshJob: Job? = null

    /** Set when a selection change already started the first load, so opening Inbox doesn't repeat it. */
    private var autoLoadedEmail: String? = null

    private val addressState = combine(
        repository.selectedAddress,
        repository.activeAddresses,
        repository.inboxCache,
        refreshUi,
    ) { address, active, cache, refresh ->
        AddressSlice(
            address = address,
            active = active,
            snapshot = address?.let { cache[it.email] },
            isRefreshing = refresh.isRefreshing && refresh.email == address?.email,
            error = refresh.error?.takeIf { refresh.email == address?.email },
        )
    }

    private val optionState = combine(
        repository.autoRefreshMinutes,
        repository.rateLimit,
        generating,
        extending,
        dataLoaded,
    ) { minutes, limit, isGenerating, isExtending, ready ->
        OptionSlice(minutes, limit, isGenerating, isExtending, ready)
    }

    val state: StateFlow<UiState> = combine(addressState, optionState) { address, options ->
        UiState(
            isReady = options.isReady,
            selectedAddress = address.address,
            addresses = address.active,
            snapshot = address.snapshot,
            isRefreshing = address.isRefreshing,
            error = address.error,
            isGenerating = options.isGenerating,
            isExtending = options.isExtending,
            autoRefreshMinutes = options.autoRefreshMinutes,
            rateLimit = options.rateLimit,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UiState(rateLimit = repository.rateLimit.value),
    )

    init {
        // Receives Room's first emission, so the UI can tell "nothing saved yet" from "not loaded".
        viewModelScope.launch {
            repository.activeAddresses.collect { dataLoaded.value = true }
        }
        // Whenever the selected address changes, reset per-address UI state and load its inbox
        // once if this process has no cached inbox for it yet.
        viewModelScope.launch {
            repository.selectedEmail.collect { email ->
                refreshJob?.cancel()
                refreshJob = null
                refreshUi.value = RefreshUi(email = email)
                if (email != null && repository.inboxCache.value[email] == null) {
                    autoLoadedEmail = email
                    startRefresh(email)
                }
            }
        }
    }

    /** Manual refresh: always allowed, never overlaps another inbox request. */
    fun refresh() {
        val email = state.value.selectedAddress?.email ?: return
        if (refreshJob?.isActive == true) return
        syncTarget(email)
        startRefresh(email)
    }

    /**
     * Called whenever the Inbox screen enters composition. Fetches when there is no cached inbox
     * for the selected address yet, or when the user enabled "Refresh when Inbox opens".
     */
    fun onInboxOpened() {
        val email = state.value.selectedAddress?.email ?: return
        if (refreshJob?.isActive == true) return
        if (autoLoadedEmail == email) {
            // The selection-change load already fetched the latest messages for this visit.
            autoLoadedEmail = null
            return
        }
        val hasCache = repository.inboxCache.value[email] != null
        if (!hasCache || repository.refreshOnOpen.value) {
            syncTarget(email)
            startRefresh(email)
        }
    }

    /**
     * One tick of the auto-refresh timer, driven by the screen while Inbox is visible. Skips
     * silently when a request is already running, the address is expired, or the hourly budget
     * is exhausted.
     */
    fun onAutoRefreshTick() {
        val address = state.value.selectedAddress ?: return
        if (refreshJob?.isActive == true) return
        val now = System.currentTimeMillis()
        if (address.isExpiredAt(now)) return
        if (repository.rateLimit.value.isBlockedAt(now)) return
        syncTarget(address.email)
        startRefresh(address.email)
    }

    fun selectAddress(email: String) {
        if (state.value.selectedAddress?.email == email) return
        viewModelScope.launch {
            if (repository.selectAddress(email)) {
                _messages.trySend("Switched to $email")
            }
        }
    }

    /** Generates a fresh address; the repository makes it the selected address. */
    fun generateAddress() {
        if (generating.value) return
        generating.value = true
        viewModelScope.launch {
            try {
                when (val result = repository.generateAddress()) {
                    is ApiResult.Success -> _messages.trySend("New address ready")
                    is ApiResult.Failure -> _messages.trySend(apiErrorMessage(result.error))
                }
            } finally {
                generating.value = false
            }
        }
    }

    /** Extends the selected address's lifetime via the `extend` action. */
    fun extendSelected() {
        val address = state.value.selectedAddress ?: return
        if (extending.value) return
        extending.value = true
        viewModelScope.launch {
            try {
                when (val result = repository.extendAddress(address.email)) {
                    is ApiResult.Success -> _messages.trySend("Address extended")
                    is ApiResult.Failure -> _messages.trySend(apiErrorMessage(result.error))
                }
            } finally {
                extending.value = false
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Internals
    // -----------------------------------------------------------------------------------------

    private fun syncTarget(email: String) {
        if (refreshUi.value.email != email) {
            refreshUi.value = RefreshUi(email = email)
        }
    }

    private fun startRefresh(email: String) {
        if (refreshJob?.isActive == true) return
        refreshUi.update { current ->
            if (current.email == email) current.copy(isRefreshing = true, error = null) else current
        }
        refreshJob = viewModelScope.launch {
            val result = repository.refreshInbox(email)
            if (repository.selectedEmail.value == email) {
                refreshUi.update { current ->
                    if (current.email != email) {
                        current
                    } else when (result) {
                        is ApiResult.Success -> current.copy(isRefreshing = false, error = null)
                        is ApiResult.Failure -> current.copy(
                            isRefreshing = false,
                            // Expiry has its own dedicated state and banner.
                            error = result.error.takeUnless { it == ApiError.ExpiredAddress },
                        )
                    }
                }
            }
        }
    }
}

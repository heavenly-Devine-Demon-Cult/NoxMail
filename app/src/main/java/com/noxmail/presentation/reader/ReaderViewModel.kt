package com.noxmail.presentation.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxmail.data.repository.EmailRepository
import com.noxmail.domain.html.EmailHtmlDocument
import com.noxmail.domain.html.HtmlSanitizer
import com.noxmail.domain.html.HtmlTextExtractor
import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.EmailDetail
import com.noxmail.presentation.components.isHttpUrl
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Loads one message through the `read` action and prepares its body for the hardened reader:
 * the HTML is sanitised once, wrapped in a restrictive-CSP document, and remote resources stay
 * blocked until the user explicitly allows them for this message.
 */
class ReaderViewModel(
    private val repository: EmailRepository,
    val email: String,
    val messageId: String?,
) : ViewModel() {

    data class UiState(
        val isLoading: Boolean = true,
        val detail: EmailDetail? = null,
        val error: ApiError? = null,
        val sanitizedHtml: String? = null,
        val document: String? = null,
        val plainText: String? = null,
        val hasHtml: Boolean = false,
        val hasPlainText: Boolean = false,
        val hasRemoteResources: Boolean = false,
        val allowRemoteImages: Boolean = false,
        val showPlainText: Boolean = false,
        val pendingLink: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private var loadJob: Job? = null

    init {
        load()
    }

    /** Calls `read` for this message. Also marks the message read in the cached inbox on success. */
    fun load() {
        val id = messageId?.trim().orEmpty()
        if (id.isEmpty()) {
            _state.update { it.copy(isLoading = false, error = ApiError.MissingMessageId) }
            return
        }
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            when (val result = repository.readMessage(email, id)) {
                is ApiResult.Success -> _state.update { current -> current.withDetail(result.data) }
                is ApiResult.Failure -> _state.update {
                    it.copy(isLoading = false, detail = null, error = result.error)
                }
            }
        }
    }

    /** Switches the body between the sanitised rich view and readable plain text. */
    fun togglePlainText() {
        _state.update { current ->
            if (!current.hasHtml || !current.hasPlainText) current
            else current.copy(showPlainText = !current.showPlainText)
        }
    }

    /** Opt-in for remote images in this message only (not persisted). */
    fun allowRemoteImages() {
        _state.update { current ->
            if (current.allowRemoteImages || !current.hasRemoteResources) current
            else current.withRemoteImages(true)
        }
    }

    /** A link inside the message was activated in the WebView. Only http(s) links are offered. */
    fun onLinkClicked(url: String?) {
        val cleaned = url?.trim().orEmpty()
        if (isHttpUrl(cleaned)) {
            _state.update { it.copy(pendingLink = cleaned) }
        } else {
            _messages.trySend("Only web links can be opened from a message.")
        }
    }

    fun clearPendingLink() {
        _state.update { it.copy(pendingLink = null) }
    }

    fun notify(text: String) {
        _messages.trySend(text)
    }

    private fun UiState.withDetail(detail: EmailDetail): UiState {
        val sanitized = detail.bodyHtml
            ?.takeIf { it.isNotBlank() }
            ?.let(HtmlSanitizer::sanitize)
            ?.takeIf { it.isNotBlank() }
        val plainFromApi = detail.bodyText?.takeIf { it.isNotBlank() }?.trim()
        val plainFromHtml = detail.bodyHtml
            ?.takeIf { it.isNotBlank() }
            ?.let(HtmlTextExtractor::toPlainText)
            ?.takeIf { it.isNotBlank() }
        val plainText = plainFromApi ?: plainFromHtml
        val hasHtml = sanitized != null
        val remote = sanitized?.let(HtmlSanitizer::containsRemoteResources) == true
        return copy(
            isLoading = false,
            detail = detail,
            error = null,
            sanitizedHtml = sanitized,
            document = if (hasHtml) EmailHtmlDocument.build(sanitized!!, allowRemoteImages = false) else null,
            plainText = plainText,
            hasHtml = hasHtml,
            hasPlainText = plainText != null,
            hasRemoteResources = hasHtml && remote,
            allowRemoteImages = false,
            showPlainText = !hasHtml,
        )
    }

    private fun UiState.withRemoteImages(allowed: Boolean): UiState {
        val html = sanitizedHtml ?: return copy(allowRemoteImages = allowed)
        return copy(
            allowRemoteImages = allowed,
            document = EmailHtmlDocument.build(html, allowRemoteImages = allowed),
        )
    }
}

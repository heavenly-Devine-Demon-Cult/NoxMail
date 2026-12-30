package com.noxmail.presentation.reader

import android.graphics.Color as AndroidColor
import android.os.Build
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.EmailDetail
import com.noxmail.domain.util.TimeFormat
import com.noxmail.domain.util.parseSender
import com.noxmail.presentation.components.CenteredLoader
import com.noxmail.presentation.components.CollectUiMessages
import com.noxmail.presentation.components.EmptyState
import com.noxmail.presentation.components.NoticeCard
import com.noxmail.presentation.components.NoxDialog
import com.noxmail.presentation.components.NoxIcons
import com.noxmail.presentation.components.NoxSnackbarHost
import com.noxmail.presentation.components.PrimaryButton
import com.noxmail.presentation.components.SoftIconButton
import com.noxmail.presentation.components.TextAction
import com.noxmail.presentation.components.apiErrorMessage
import com.noxmail.presentation.components.apiErrorTitle
import com.noxmail.presentation.components.openHttpLinkInBrowser
import com.noxmail.presentation.theme.NoxBackground
import com.noxmail.presentation.theme.NoxBorder
import com.noxmail.presentation.theme.NoxPrimary
import com.noxmail.presentation.theme.NoxPrimarySoft
import com.noxmail.presentation.theme.NoxSurface
import com.noxmail.presentation.theme.NoxTextPrimary
import com.noxmail.presentation.theme.NoxTextSecondary
import kotlinx.coroutines.launch

/**
 * Full-screen message reader.
 *
 * The header (subject, sender, recipient, timestamp) is native Compose. The body is either:
 *  - sanitised HTML rendered in a locked-down WebView (JavaScript off, file/content access off,
 *    network loads blocked until the user opts into remote images, every navigation intercepted
 *    and only http(s) links offered after confirmation), or
 *  - selectable plain text, which is also the automatic fallback if the WebView cannot render.
 */
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    CollectUiMessages(snackbarHostState, viewModel.messages)

    // If the document changes (e.g. the user allows remote images) a previous failure no longer applies.
    var renderFailed by remember(state.document) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NoxBackground)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            ReaderTopBar(
                canToggleView = state.hasHtml && state.hasPlainText && !renderFailed && state.detail != null,
                showingPlainText = state.showPlainText,
                onToggleView = viewModel::togglePlainText,
                onBack = onBack,
            )
            val error = state.error
            val detail = state.detail
            when {
                state.isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CenteredLoader(label = "Opening message…")
                    }
                }

                error != null -> {
                    ReaderErrorState(
                        error = error,
                        onRetry = viewModel::load,
                        onBack = onBack,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                detail != null -> {
                    ReaderBody(
                        state = state,
                        detail = detail,
                        recipient = viewModel.email,
                        renderFailed = renderFailed,
                        onRenderFailed = { renderFailed = true },
                        onLink = viewModel::onLinkClicked,
                        onAllowRemoteImages = viewModel::allowRemoteImages,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        NoxSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        )
    }

    state.pendingLink?.let { url ->
        NoxDialog(
            onDismissRequest = viewModel::clearPendingLink,
            title = "Open link in browser?",
            message = "This link leaves NoxMail and opens in your browser:\n\n$url",
            confirmText = "Open link",
            dismissText = "Stay here",
            onConfirm = {
                viewModel.clearPendingLink()
                if (!openHttpLinkInBrowser(context, url)) {
                    scope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar("No browser is available on this device.")
                    }
                }
            },
        )
    }
}

@Composable
private fun ReaderTopBar(
    canToggleView: Boolean,
    showingPlainText: Boolean,
    onToggleView: () -> Unit,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SoftIconButton(
            icon = NoxIcons.Back,
            contentDescription = "Back",
            onClick = onBack,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = "Message",
            style = MaterialTheme.typography.titleLarge,
            color = NoxTextPrimary,
            modifier = Modifier.weight(1f),
        )
        if (canToggleView) {
            TextAction(
                text = if (showingPlainText) "Rich view" else "Plain text",
                onClick = onToggleView,
            )
        }
    }
}

@Composable
private fun ReaderBody(
    state: ReaderViewModel.UiState,
    detail: EmailDetail,
    recipient: String,
    renderFailed: Boolean,
    onRenderFailed: () -> Unit,
    onLink: (String?) -> Unit,
    onAllowRemoteImages: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sender = parseSender(detail.from)
    val subject = detail.subject?.takeIf { it.isNotBlank() } ?: "(No subject)"
    val showingHtml = state.hasHtml && !state.showPlainText && !renderFailed
    val document = state.document

    Column(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 14.dp)) {
            Text(
                text = subject,
                style = MaterialTheme.typography.headlineSmall,
                color = NoxTextPrimary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.size(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(40.dp).background(NoxPrimarySoft, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = sender.initial,
                        style = MaterialTheme.typography.titleMedium,
                        color = NoxPrimary,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = sender.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = NoxTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (sender.showsAddressLine) {
                        Text(
                            text = sender.emailAddress.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = NoxTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.size(8.dp))
            Text(
                text = "To $recipient",
                style = MaterialTheme.typography.bodySmall,
                color = NoxTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 52.dp),
            )
            Spacer(Modifier.size(2.dp))
            Text(
                text = TimeFormat.formatFullDateTime(detail.receivedAtSeconds),
                style = MaterialTheme.typography.bodySmall,
                color = NoxTextSecondary,
                modifier = Modifier.padding(start = 52.dp),
            )
        }

        HorizontalDivider(color = NoxBorder)

        if (showingHtml && state.hasRemoteResources && !state.allowRemoteImages) {
            NoticeCard(
                text = "Remote images are blocked to protect your privacy.",
                icon = NoxIcons.EyeOff,
                actionText = "Load images",
                onAction = onAllowRemoteImages,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }

        Box(Modifier.fillMaxWidth().weight(1f).background(NoxSurface)) {
            val doc = document
            if (showingHtml && doc != null) {
                EmailWebView(
                    document = doc,
                    allowRemoteImages = state.allowRemoteImages,
                    onLink = onLink,
                    onFailed = onRenderFailed,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                PlainTextBody(
                    state = state,
                    detail = detail,
                    renderFailed = renderFailed && state.hasHtml,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun PlainTextBody(
    state: ReaderViewModel.UiState,
    detail: EmailDetail,
    renderFailed: Boolean,
    modifier: Modifier = Modifier,
) {
    val text = state.plainText?.takeIf { it.isNotBlank() }
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 18.dp),
    ) {
        if (renderFailed) {
            NoticeCard(
                text = "Showing plain text because the formatted message couldn't be displayed.",
                icon = NoxIcons.Info,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
        if (text == null) {
            Text(
                text = if (detail.hasContent) "This message has no readable text." else "This message is empty.",
                style = MaterialTheme.typography.bodyLarge,
                color = NoxTextSecondary,
            )
        } else {
            SelectionContainer {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = NoxTextPrimary,
                )
            }
        }
    }
}

@Composable
private fun ReaderErrorState(
    error: ApiError,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val terminal = error == ApiError.MissingMessageId ||
        error == ApiError.MissingAddress ||
        error == ApiError.NotFound ||
        error == ApiError.InvalidApiKey ||
        error == ApiError.MissingApiKey
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
    ) {
        EmptyState(
            icon = NoxIcons.Warning,
            title = apiErrorTitle(error),
            message = apiErrorMessage(error),
        )
        if (terminal) {
            PrimaryButton(text = "Go back", onClick = onBack)
        } else {
            PrimaryButton(text = "Try again", onClick = onRetry, leadingIcon = NoxIcons.Refresh)
            Spacer(Modifier.size(8.dp))
            TextAction(text = "Go back", onClick = onBack, color = NoxTextSecondary)
        }
        Spacer(Modifier.size(32.dp))
    }
}

/** Identity of one rendered document + network policy, stored on the WebView's tag. */
private data class DocumentLoadKey(val document: String, val allowRemoteImages: Boolean)

/**
 * Hardened WebView for sanitised email HTML. Defence in depth on top of [HtmlSanitizer] and the
 * CSP embedded in the document:
 *  - JavaScript, DOM storage, file/content access, geolocation and mixed content are disabled;
 *  - `blockNetworkLoads` is on unless the user allowed remote images for this message;
 *  - every attempted navigation is intercepted: http(s) links are offered to the user for an
 *    external browser, everything else is refused;
 *  - main-frame errors and renderer crashes fall back to plain text instead of crashing the app.
 */
@Composable
private fun EmailWebView(
    document: String,
    allowRemoteImages: Boolean,
    onLink: (String?) -> Unit,
    onFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val webView = remember {
        WebView.setWebContentsDebuggingEnabled(false)
        WebView(context).apply {
            setBackgroundColor(AndroidColor.WHITE)
            settings.apply {
                javaScriptEnabled = false
                javaScriptCanOpenWindowsAutomatically = false
                domStorageEnabled = false
                databaseEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                setSupportMultipleWindows(false)
                setNeedInitialFocus(false)
                loadsImagesAutomatically = true
                mediaPlaybackRequiresUserGesture = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                builtInZoomControls = false
                displayZoomControls = false
                setGeolocationEnabled(false)
                cacheMode = WebSettings.LOAD_NO_CACHE
                blockNetworkLoads = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    setAlgorithmicDarkeningAllowed(false)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    @Suppress("DEPRECATION")
                    forceDark = WebSettings.FORCE_DARK_OFF
                }
            }
        }
    }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }

    val latestOnLink by rememberUpdatedState(onLink)
    val latestOnFailed by rememberUpdatedState(onFailed)

    AndroidView(
        modifier = modifier,
        factory = { _ ->
            webView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString()
                    val isWebLink = url != null &&
                        (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true))
                    latestOnLink(if (isWebLink) url else null)
                    return true // The WebView itself never navigates away from the message.
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == true) latestOnFailed()
                }

                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    latestOnFailed()
                    return true // Handled: the composable swaps to the plain-text fallback.
                }
            }
            webView
        },
        update = { view ->
            val blockNetwork = !allowRemoteImages
            if (view.settings.blockNetworkLoads != blockNetwork) {
                view.settings.blockNetworkLoads = blockNetwork
            }
            val key = DocumentLoadKey(document, allowRemoteImages)
            if (view.tag != key) {
                view.tag = key
                view.loadDataWithBaseURL(null, document, "text/html", "UTF-8", null)
            }
        },
    )
}

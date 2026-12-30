package com.noxmail.presentation.inbox

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxmail.domain.model.ApiError
import com.noxmail.domain.model.EmailSummary
import com.noxmail.domain.model.RateLimitState
import com.noxmail.domain.model.TempAddress
import com.noxmail.domain.util.TimeFormat
import com.noxmail.domain.util.parseSender
import com.noxmail.presentation.components.CollectUiMessages
import com.noxmail.presentation.components.EmptyState
import com.noxmail.presentation.components.ErrorNotice
import com.noxmail.presentation.components.ExpiryLabel
import com.noxmail.presentation.components.MessageSkeletonList
import com.noxmail.presentation.components.NoticeCard
import com.noxmail.presentation.components.NoxCard
import com.noxmail.presentation.components.NoxIcons
import com.noxmail.presentation.components.NoxSnackbarHost
import com.noxmail.presentation.components.ScreenHeader
import com.noxmail.presentation.components.SecondaryButton
import com.noxmail.presentation.components.SoftIconButton
import com.noxmail.presentation.components.StatusPill
import com.noxmail.presentation.components.apiErrorMessage
import com.noxmail.presentation.components.apiErrorTitle
import com.noxmail.presentation.components.copyToClipboard
import com.noxmail.presentation.components.rateLimitSummary
import com.noxmail.presentation.components.rememberIsExpired
import com.noxmail.presentation.components.rememberNowMillis
import com.noxmail.presentation.theme.NoxBackground
import com.noxmail.presentation.theme.NoxBorder
import com.noxmail.presentation.theme.NoxError
import com.noxmail.presentation.theme.NoxErrorSoft
import com.noxmail.presentation.theme.NoxPrimary
import com.noxmail.presentation.theme.NoxPrimarySoft
import com.noxmail.presentation.theme.NoxSuccess
import com.noxmail.presentation.theme.NoxSuccessSoft
import com.noxmail.presentation.theme.NoxSurface
import com.noxmail.presentation.theme.NoxSurfaceMuted
import com.noxmail.presentation.theme.NoxTextPrimary
import com.noxmail.presentation.theme.NoxTextSecondary
import com.noxmail.presentation.theme.NoxWarning
import com.noxmail.presentation.theme.NoxWarningSoft
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The Inbox tab: the selected address, its expiry, and the messages from the last successful
 * `inbox` response. Loading, empty, error, expired and rate-limited situations each get their
 * own explicit state — nothing is faked.
 */
@Composable
fun InboxScreen(
    viewModel: InboxViewModel,
    onOpenMessage: (email: String, messageId: String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    CollectUiMessages(snackbarHostState, viewModel.messages)

    val expired = rememberIsExpired(state.selectedAddress)

    // Applies the "refresh when Inbox opens" preference once the saved selection has loaded
    // (the ViewModel itself performs the very first load for an uncached address).
    LaunchedEffect(state.isReady) {
        if (state.isReady) viewModel.onInboxOpened()
    }

    // Auto-refresh lives exactly as long as this screen is visible. Off by default (0).
    LaunchedEffect(state.autoRefreshMinutes) {
        val minutes = state.autoRefreshMinutes
        if (minutes <= 0) return@LaunchedEffect
        val intervalMillis = minutes * 60_000L
        while (true) {
            delay(intervalMillis)
            viewModel.onAutoRefreshTick()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(NoxBackground)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                InboxHeader(
                    state = state,
                    expired = expired,
                    onRefresh = viewModel::refresh,
                )
            }

            if (!state.isReady) {
                item(key = "initial-skeleton") { MessageSkeletonList() }
            } else {
                val address = state.selectedAddress
                if (address == null) {
                    item(key = "no-address") {
                        EmptyState(
                            icon = NoxIcons.At,
                            title = "No address yet",
                            message = "Generate a temporary address to start receiving mail. It takes one request from your hourly NoxFake budget.",
                            actionText = "Generate address",
                            onAction = viewModel::generateAddress,
                            actionLoading = state.isGenerating,
                            actionIcon = NoxIcons.Add,
                        )
                    }
                } else {
                    item(key = "address-${address.email}") {
                        InboxAddressCard(
                            address = address,
                            expired = expired,
                            rateLimit = state.rateLimit,
                            isExtending = state.isExtending,
                            autoRefreshMinutes = state.autoRefreshMinutes,
                            onCopy = {
                                copyToClipboard(context, "NoxMail address", address.email)
                                scope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    launch { snackbarHostState.showSnackbar("Address copied") }
                                }
                            },
                            onExtend = viewModel::extendSelected,
                        )
                    }

                    if (expired) {
                        item(key = "expired-banner") {
                            NoticeCard(
                                text = "This address has expired and can't receive new mail. Messages already fetched stay readable below.",
                                icon = NoxIcons.Timer,
                                containerColor = NoxWarningSoft,
                                iconTint = NoxWarning,
                                actionText = if (state.isGenerating) null else "New address",
                                onAction = viewModel::generateAddress,
                                actionLoading = state.isGenerating,
                            )
                        }
                    }

                    if (state.addresses.size > 1) {
                        item(key = "switcher") {
                            AddressSwitcher(
                                addresses = state.addresses,
                                selectedEmail = address.email,
                                onSelect = viewModel::selectAddress,
                            )
                        }
                    }

                    if (state.error != null && !state.isRefreshing) {
                        item(key = "refresh-error") {
                            RefreshErrorNotice(
                                error = state.error!!,
                                onRetry = viewModel::refresh,
                                onOpenSettings = onOpenSettings,
                            )
                        }
                    }

                    val snapshot = state.snapshot
                    when {
                        snapshot != null -> {
                            item(key = "messages-heading") {
                                MessagesHeading(
                                    count = snapshot.messages.size,
                                    fetchedAtMillis = snapshot.fetchedAtMillis,
                                )
                            }
                            if (snapshot.messages.isEmpty()) {
                                item(key = "empty") {
                                    EmptyState(
                                        icon = NoxIcons.Mail,
                                        title = if (expired) "No messages arrived" else "Waiting for mail",
                                        message = if (expired) {
                                            "This address expired before any mail arrived. Generate a new address to keep receiving messages."
                                        } else {
                                            "Send a message to ${address.email} and check again. Nothing is fetched in the background unless you turn on auto-refresh."
                                        },
                                        actionText = if (expired) "New address" else "Check now",
                                        onAction = if (expired) viewModel::generateAddress else viewModel::refresh,
                                        actionLoading = if (expired) state.isGenerating else state.isRefreshing,
                                        actionIcon = if (expired) NoxIcons.Add else NoxIcons.Refresh,
                                    )
                                }
                            } else {
                                itemsIndexed(
                                    items = snapshot.messages,
                                    key = { index, message -> "${message.id ?: "noid"}-$index" },
                                ) { _, message ->
                                    MessageCard(
                                        message = message,
                                        onClick = message.id
                                            ?.takeIf { it.isNotBlank() }
                                            ?.let { id -> { onOpenMessage(address.email, id) } },
                                    )
                                }
                            }
                        }

                        expired -> Unit // The expired banner above already explains the situation.
                        state.error != null -> Unit // The error notice above is the content.
                        else -> item(key = "skeleton") { MessageSkeletonList() }
                    }
                }
            }
        }

        NoxSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        )
    }
}

@Composable
private fun InboxHeader(
    state: InboxViewModel.UiState,
    expired: Boolean,
    onRefresh: () -> Unit,
) {
    Column {
        ScreenHeader(
            eyebrow = "Your inbox",
            title = "Inbox",
            trailing = {
                SoftIconButton(
                    icon = NoxIcons.Refresh,
                    contentDescription = "Refresh inbox",
                    onClick = onRefresh,
                    enabled = state.selectedAddress != null && !expired,
                    loading = state.isRefreshing,
                )
            },
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = NoxIcons.Timer,
                contentDescription = null,
                tint = NoxTextSecondary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (state.autoRefreshMinutes > 0) {
                    "Auto-refresh every ${state.autoRefreshMinutes} min while Inbox is open"
                } else {
                    "Auto-refresh off · refresh whenever you like"
                },
                style = MaterialTheme.typography.bodySmall,
                color = NoxTextSecondary,
            )
        }
    }
}

@Composable
private fun InboxAddressCard(
    address: TempAddress,
    expired: Boolean,
    rateLimit: RateLimitState,
    isExtending: Boolean,
    autoRefreshMinutes: Int,
    onCopy: () -> Unit,
    onExtend: () -> Unit,
) {
    val now = rememberNowMillis(30_000)
    val usage = rateLimitSummary(rateLimit, now)
    val canExtend = !expired && !address.apiExpired && !address.tgOwned
    NoxCard(elevated = true, contentPadding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                expired -> StatusPill("Expired", NoxErrorSoft, NoxError, dotColor = NoxError)
                address.tgOwned -> StatusPill("Telegram", NoxWarningSoft, NoxWarning, dotColor = NoxWarning)
                else -> StatusPill("Active", NoxSuccessSoft, NoxSuccess, dotColor = NoxSuccess)
            }
            Spacer(Modifier.weight(1f))
            if (autoRefreshMinutes > 0) {
                Text(
                    text = "Auto ${autoRefreshMinutes}m",
                    style = MaterialTheme.typography.labelSmall,
                    color = NoxTextSecondary,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = address.email,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 27.sp),
            color = NoxTextPrimary,
        )
        Spacer(Modifier.height(6.dp))
        ExpiryLabel(
            expiresAtSeconds = address.expiresAtSeconds,
            apiExpired = address.apiExpired || expired,
            color = if (expired) NoxError else NoxTextSecondary,
        )
        if (address.tgOwned) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Linked to a Telegram account, so it can only be extended or deleted in Telegram.",
                style = MaterialTheme.typography.bodySmall,
                color = NoxTextSecondary,
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(
                text = "Copy",
                onClick = onCopy,
                leadingIcon = NoxIcons.Copy,
                modifier = Modifier.weight(1f),
            )
            if (canExtend) {
                SecondaryButton(
                    text = "Extend",
                    onClick = onExtend,
                    leadingIcon = NoxIcons.Timer,
                    loading = isExtending,
                    enabled = !isExtending,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (usage != null) {
            Spacer(Modifier.height(12.dp))
            Text(text = usage, style = MaterialTheme.typography.bodySmall, color = NoxTextSecondary)
        }
    }
}

@Composable
private fun AddressSwitcher(
    addresses: List<TempAddress>,
    selectedEmail: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        addresses.forEach { address ->
            val selected = address.email == selectedEmail
            Surface(
                onClick = { if (!selected) onSelect(address.email) },
                shape = RoundedCornerShape(50),
                color = if (selected) NoxPrimary else NoxSurface,
                contentColor = if (selected) Color.White else NoxTextSecondary,
                border = if (selected) null else BorderStroke(1.dp, NoxBorder),
            ) {
                Text(
                    text = address.email,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }
    }
}

@Composable
private fun MessagesHeading(count: Int, fetchedAtMillis: Long) {
    val now = rememberNowMillis(15_000)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp, start = 4.dp)) {
        Text(
            text = "MESSAGES · $count",
            style = MaterialTheme.typography.labelSmall,
            color = NoxTextSecondary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = TimeFormat.formatUpdated(fetchedAtMillis, now),
            style = MaterialTheme.typography.bodySmall,
            color = NoxTextSecondary,
        )
    }
}

@Composable
private fun RefreshErrorNotice(
    error: ApiError,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val needsSettings = error == ApiError.InvalidApiKey || error == ApiError.MissingApiKey
    ErrorNotice(
        title = apiErrorTitle(error),
        message = apiErrorMessage(error),
        actionText = if (needsSettings) "Open settings" else "Try again",
        onAction = if (needsSettings) onOpenSettings else onRetry,
    )
}

@Composable
private fun MessageCard(
    message: EmailSummary,
    onClick: (() -> Unit)?,
) {
    val sender = parseSender(message.from)
    val subject = message.subject?.takeIf { it.isNotBlank() } ?: "(No subject)"
    val unread = !message.read
    NoxCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(if (unread) NoxPrimarySoft else NoxSurfaceMuted, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = sender.initial,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (unread) NoxPrimary else NoxTextSecondary,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = sender.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = if (unread) FontWeight.Bold else FontWeight.SemiBold,
                        ),
                        color = NoxTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = TimeFormat.formatListTime(message.receivedAtSeconds),
                        style = MaterialTheme.typography.bodySmall,
                        color = NoxTextSecondary,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = subject,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (unread) NoxTextPrimary else NoxTextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (unread) {
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.size(8.dp).background(NoxPrimary, CircleShape))
                    }
                }
            }
        }
        if (message.id.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "This message has no identifier and can't be opened.",
                style = MaterialTheme.typography.bodySmall,
                color = NoxWarning,
            )
        }
    }
}

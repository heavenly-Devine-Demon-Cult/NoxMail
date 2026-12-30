package com.noxmail.presentation.addresses

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxmail.domain.model.RateLimitState
import com.noxmail.domain.model.TempAddress
import com.noxmail.domain.util.TimeFormat
import com.noxmail.presentation.components.CollectUiMessages
import com.noxmail.presentation.components.EmptyState
import com.noxmail.presentation.components.ExpiryLabel
import com.noxmail.presentation.components.NoxCard
import com.noxmail.presentation.components.NoxDialog
import com.noxmail.presentation.components.NoxIcons
import com.noxmail.presentation.components.NoxSnackbarHost
import com.noxmail.presentation.components.ScreenHeader
import com.noxmail.presentation.components.SecondaryButton
import com.noxmail.presentation.components.SoftIconButton
import com.noxmail.presentation.components.StatusPill
import com.noxmail.presentation.components.TextAction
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
import com.noxmail.presentation.theme.NoxTextPrimary
import com.noxmail.presentation.theme.NoxTextSecondary
import com.noxmail.presentation.theme.NoxWarning
import com.noxmail.presentation.theme.NoxWarningSoft
import kotlinx.coroutines.launch

/**
 * The Addresses workspace: temporary addresses the user is actively keeping. Generating, status
 * checks, extending and remote deletion call NoxFake; "Remove" is local-only and leaves the
 * address in History.
 */
@Composable
fun AddressesScreen(viewModel: AddressesViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    CollectUiMessages(snackbarHostState, viewModel.messages)

    var pendingRemove by remember { mutableStateOf<TempAddress?>(null) }
    var pendingDelete by remember { mutableStateOf<TempAddress?>(null) }

    Box(modifier = Modifier.fillMaxSize().background(NoxBackground)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                ScreenHeader(
                    eyebrow = "Workspace",
                    title = "Addresses",
                    subtitle = "Temporary addresses you're keeping an eye on.",
                    trailing = {
                        SoftIconButton(
                            icon = NoxIcons.Add,
                            contentDescription = "Generate new address",
                            onClick = viewModel::generate,
                            enabled = !state.isGenerating,
                            loading = state.isGenerating,
                            containerColor = NoxPrimary,
                            tint = Color.White,
                            showBorder = false,
                        )
                    },
                )
            }

            if (state.addresses.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = NoxIcons.At,
                        title = "No addresses yet",
                        message = "Generate a temporary address to start receiving mail. It uses one request from your hourly NoxFake budget.",
                        actionText = "Generate address",
                        onAction = viewModel::generate,
                        actionLoading = state.isGenerating,
                        actionIcon = NoxIcons.Add,
                    )
                }
            } else {
                items(items = state.addresses, key = { it.email }) { address ->
                    AddressCard(
                        address = address,
                        isSelected = address.email == state.selectedEmail,
                        state = state,
                        onSelect = { viewModel.select(address.email) },
                        onCopy = {
                            copyToClipboard(context, "NoxMail address", address.email)
                            scope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                launch { snackbarHostState.showSnackbar("Address copied") }
                            }
                        },
                        onCheck = { viewModel.checkStatus(address.email) },
                        onExtend = { viewModel.extend(address.email) },
                        onRemove = { pendingRemove = address },
                        onDelete = { pendingDelete = address },
                    )
                }
                item(key = "usage") {
                    UsageFootnote(rateLimit = state.rateLimit)
                }
            }
        }

        NoxSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        )
    }

    pendingRemove?.let { address ->
        NoxDialog(
            onDismissRequest = { pendingRemove = null },
            title = "Remove from Addresses?",
            message = "${address.email} will leave this workspace. It stays in History on this device, and nothing is deleted on NoxFake.",
            confirmText = "Remove",
            onConfirm = {
                pendingRemove = null
                viewModel.removeFromAddresses(address.email)
            },
        )
    }

    pendingDelete?.let { address ->
        NoxDialog(
            onDismissRequest = { pendingDelete = null },
            title = "Delete on NoxFake?",
            message = "${address.email} and all of its messages will be permanently deleted on NoxFake. This can't be undone and uses one request from your hourly budget.",
            confirmText = "Delete permanently",
            destructive = true,
            onConfirm = {
                pendingDelete = null
                viewModel.deleteRemotely(address.email)
            },
        )
    }
}

@Composable
private fun AddressCard(
    address: TempAddress,
    isSelected: Boolean,
    state: AddressesViewModel.UiState,
    onSelect: () -> Unit,
    onCopy: () -> Unit,
    onCheck: () -> Unit,
    onExtend: () -> Unit,
    onRemove: () -> Unit,
    onDelete: () -> Unit,
) {
    val expired = rememberIsExpired(address)
    val isChecking = state.checkingStatusEmail == address.email
    val isExtending = state.extendingEmail == address.email
    val isDeleting = state.deletingEmail == address.email
    val anyCheckRunning = state.checkingStatusEmail != null
    val anyExtendRunning = state.extendingEmail != null
    val anyDeleteRunning = state.deletingEmail != null
    val canExtend = !expired && !address.apiExpired && !address.tgOwned

    NoxCard(
        onClick = if (isSelected) null else onSelect,
        borderColor = if (isSelected) NoxPrimary.copy(alpha = 0.55f) else NoxBorder,
        elevated = isSelected,
        contentPadding = PaddingValues(18.dp),
        shape = RoundedCornerShape(22.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelected) {
                StatusPill("Current", NoxPrimarySoft, NoxPrimary)
            }
            when {
                expired -> StatusPill("Expired", NoxErrorSoft, NoxError, dotColor = NoxError)
                address.tgOwned -> StatusPill("Telegram", NoxWarningSoft, NoxWarning, dotColor = NoxWarning)
                else -> StatusPill("Active", NoxSuccessSoft, NoxSuccess, dotColor = NoxSuccess)
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(text = address.email, style = MaterialTheme.typography.titleMedium, color = NoxTextPrimary)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExpiryLabel(
                expiresAtSeconds = address.expiresAtSeconds,
                apiExpired = address.apiExpired || expired,
                color = if (expired) NoxError else NoxTextSecondary,
                modifier = Modifier.weight(1f),
            )
            val checkedAt = address.lastCheckedAtMillis
            if (checkedAt != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Checked ${TimeFormat.formatElapsed(checkedAt, System.currentTimeMillis())}",
                    style = MaterialTheme.typography.bodySmall,
                    color = NoxTextSecondary,
                    maxLines = 1,
                )
            }
        }
        if (address.tgOwned) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Linked to a Telegram account — extend and delete aren't available here.",
                style = MaterialTheme.typography.bodySmall,
                color = NoxTextSecondary,
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(
                text = "Copy",
                onClick = onCopy,
                modifier = Modifier.weight(1f),
            )
            SecondaryButton(
                text = "Check status",
                onClick = onCheck,
                loading = isChecking,
                enabled = !isChecking && !anyCheckRunning,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canExtend) {
                SecondaryButton(
                    text = "Extend",
                    onClick = onExtend,
                    loading = isExtending,
                    enabled = !isExtending && !anyExtendRunning,
                    modifier = Modifier.weight(1f),
                )
            }
            SecondaryButton(
                text = "Remove",
                onClick = onRemove,
                modifier = Modifier.weight(1f),
            )
        }
        if (!address.tgOwned) {
            Spacer(Modifier.height(2.dp))
            TextAction(
                text = "Delete on NoxFake",
                onClick = onDelete,
                enabled = !isDeleting && !anyDeleteRunning,
                color = NoxError,
                leadingIcon = NoxIcons.Trash,
                modifier = Modifier.padding(start = 0.dp),
            )
        }
    }
}

@Composable
private fun UsageFootnote(rateLimit: RateLimitState) {
    val now = rememberNowMillis(30_000)
    val summary = rateLimitSummary(rateLimit, now)
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, start = 4.dp, end = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = summary ?: "NoxFake allows 60 requests per hour per key, shared by every address.",
            style = MaterialTheme.typography.bodySmall,
            color = NoxTextSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

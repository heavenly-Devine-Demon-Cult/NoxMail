package com.noxmail.presentation.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxmail.domain.model.TempAddress
import com.noxmail.domain.util.TimeFormat
import com.noxmail.presentation.components.CollectUiMessages
import com.noxmail.presentation.components.EmptyState
import com.noxmail.presentation.components.ExpiryLabel
import com.noxmail.presentation.components.NoticeCard
import com.noxmail.presentation.components.NoxCard
import com.noxmail.presentation.components.NoxDialog
import com.noxmail.presentation.components.NoxIcons
import com.noxmail.presentation.components.NoxSnackbarHost
import com.noxmail.presentation.components.ScreenHeader
import com.noxmail.presentation.components.SecondaryButton
import com.noxmail.presentation.components.StatusPill
import com.noxmail.presentation.components.TextAction
import com.noxmail.presentation.components.rememberIsExpired
import com.noxmail.presentation.theme.NoxBackground
import com.noxmail.presentation.theme.NoxError
import com.noxmail.presentation.theme.NoxErrorSoft
import com.noxmail.presentation.theme.NoxPrimary
import com.noxmail.presentation.theme.NoxPrimarySoft
import com.noxmail.presentation.theme.NoxSuccess
import com.noxmail.presentation.theme.NoxSuccessSoft
import com.noxmail.presentation.theme.NoxSurfaceMuted
import com.noxmail.presentation.theme.NoxTextPrimary
import com.noxmail.presentation.theme.NoxTextSecondary

/**
 * The History tab: every address this device has ever saved. All removals here are local-only and
 * clearly labelled as such — NoxFake data is managed from the Addresses tab.
 */
@Composable
fun HistoryScreen(viewModel: HistoryViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    CollectUiMessages(snackbarHostState, viewModel.messages)

    var pendingRemove by remember { mutableStateOf<TempAddress?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize().background(NoxBackground)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                ScreenHeader(
                    eyebrow = "On this device",
                    title = "History",
                    subtitle = "Every address this device remembers.",
                    trailing = {
                        TextAction(
                            text = "Clear all",
                            onClick = { confirmClearAll = true },
                            enabled = state.addresses.isNotEmpty() && !state.isClearing,
                            color = NoxError,
                            leadingIcon = NoxIcons.Trash,
                        )
                    },
                )
            }

            if (state.addresses.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = NoxIcons.History,
                        title = "No history yet",
                        message = "Addresses you generate or use are remembered here on this device, so you can come back to them later.",
                    )
                }
            } else {
                items(items = state.addresses, key = { it.email }) { address ->
                    HistoryCard(
                        address = address,
                        isSelected = address.email == state.selectedEmail,
                        isRemoving = state.busyEmail == address.email,
                        onUse = { viewModel.use(address.email) },
                        onRemove = { pendingRemove = address },
                    )
                }
                item(key = "footnote") {
                    NoticeCard(
                        text = "History lives on this device only. Removing an entry here never deletes anything on NoxFake — use Delete on NoxFake in Addresses for that.",
                        icon = NoxIcons.Info,
                    )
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
            title = "Remove from this device?",
            message = "NoxMail will forget ${address.email} and its cached messages on this device. If it's still active it also leaves Addresses. Nothing is deleted on NoxFake.",
            confirmText = "Remove",
            destructive = true,
            onConfirm = {
                pendingRemove = null
                viewModel.removeLocal(address.email)
            },
        )
    }

    if (confirmClearAll) {
        NoxDialog(
            onDismissRequest = { if (!state.isClearing) confirmClearAll = false },
            title = "Clear local history?",
            message = "Every address and cached message stored on this device will be removed, and Inbox will be empty. Your NoxFake API key stays saved, and the addresses on NoxFake are not deleted.",
            confirmText = "Clear history",
            destructive = true,
            confirmLoading = state.isClearing,
            onConfirm = {
                confirmClearAll = false
                viewModel.clearAllLocal()
            },
        )
    }
}

@Composable
private fun HistoryCard(
    address: TempAddress,
    isSelected: Boolean,
    isRemoving: Boolean,
    onUse: () -> Unit,
    onRemove: () -> Unit,
) {
    val expired = rememberIsExpired(address)
    NoxCard(contentPadding = PaddingValues(18.dp), shape = RoundedCornerShape(22.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelected) {
                StatusPill("Current", NoxPrimarySoft, NoxPrimary)
                if (expired) StatusPill("Expired", NoxErrorSoft, NoxError, dotColor = NoxError)
            } else {
                when {
                    expired -> StatusPill("Expired", NoxErrorSoft, NoxError, dotColor = NoxError)
                    address.isActive -> StatusPill("In Addresses", NoxSuccessSoft, NoxSuccess, dotColor = NoxSuccess)
                    else -> StatusPill("History only", NoxSurfaceMuted, NoxTextSecondary)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(text = address.email, style = MaterialTheme.typography.titleMedium, color = NoxTextPrimary)
        Spacer(Modifier.height(6.dp))
        ExpiryLabel(
            expiresAtSeconds = address.expiresAtSeconds,
            apiExpired = address.apiExpired || expired,
            color = if (expired) NoxError else NoxTextSecondary,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Added ${TimeFormat.formatFullDateTimeFromMillis(address.createdAtMillis)}",
            style = MaterialTheme.typography.bodySmall,
            color = NoxTextSecondary,
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(
                text = when {
                    isSelected -> "In use"
                    expired -> "Expired"
                    else -> "Use"
                },
                onClick = onUse,
                enabled = !isSelected && !expired,
                modifier = Modifier.weight(1f),
            )
            SecondaryButton(
                text = "Remove",
                onClick = onRemove,
                loading = isRemoving,
                enabled = !isRemoving,
                contentColor = NoxError,
                borderColor = NoxError.copy(alpha = 0.35f),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

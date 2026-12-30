package com.noxmail.presentation.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxmail.BuildConfig
import com.noxmail.data.preferences.UserPreferences
import com.noxmail.domain.model.RateLimitState
import com.noxmail.domain.util.TimeFormat
import com.noxmail.presentation.components.ApiKeyField
import com.noxmail.presentation.components.BrandMark
import com.noxmail.presentation.components.CollectUiMessages
import com.noxmail.presentation.components.NoxCard
import com.noxmail.presentation.components.NoxDialog
import com.noxmail.presentation.components.NoxIcons
import com.noxmail.presentation.components.NoxSnackbarHost
import com.noxmail.presentation.components.ScreenHeader
import com.noxmail.presentation.components.SecondaryButton
import com.noxmail.presentation.components.StatusPill
import com.noxmail.presentation.theme.NoxBackground
import com.noxmail.presentation.theme.NoxBorder
import com.noxmail.presentation.theme.NoxBorderStrong
import com.noxmail.presentation.theme.NoxError
import com.noxmail.presentation.theme.NoxErrorSoft
import com.noxmail.presentation.theme.NoxPrimary
import com.noxmail.presentation.theme.NoxPrimarySoft
import com.noxmail.presentation.theme.NoxSurfaceMuted
import com.noxmail.presentation.theme.NoxTextPrimary
import com.noxmail.presentation.theme.NoxTextSecondary
import com.noxmail.presentation.theme.NoxTextTertiary
import com.noxmail.presentation.components.apiErrorMessage
import com.noxmail.presentation.components.rememberNowMillis

/**
 * Settings: API key lifecycle, refresh preferences, shared API usage, local data and About —
 * nothing else. Every value shown comes from the repository, preferences or the API.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onKeyRemoved: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    CollectUiMessages(snackbarHostState, viewModel.messages)

    var confirmRemoveKey by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }

    LaunchedEffect(state.hasApiKey) {
        if (!state.hasApiKey) onKeyRemoved()
    }

    Box(modifier = Modifier.fillMaxSize().background(NoxBackground)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(18.dp))
            ScreenHeader(
                eyebrow = "Preferences",
                title = "Settings",
                subtitle = "Your key, refresh rhythm and local data.",
            )
            Spacer(Modifier.height(24.dp))

            SettingsSection(title = "API key") {
                ApiKeyCard(
                    maskedKey = state.maskedKey,
                    isRemoving = state.isRemovingKey,
                    onChange = viewModel::openKeyDialog,
                    onRemove = { confirmRemoveKey = true },
                )
            }
            Spacer(Modifier.height(24.dp))

            SettingsSection(title = "Refreshing") {
                RefreshingCard(
                    autoRefreshMinutes = state.autoRefreshMinutes,
                    refreshOnOpen = state.refreshOnOpen,
                    onAutoRefreshChange = viewModel::setAutoRefreshMinutes,
                    onRefreshOnOpenChange = viewModel::setRefreshOnOpen,
                )
            }
            Spacer(Modifier.height(24.dp))

            SettingsSection(title = "API usage") {
                ApiUsageCard(rateLimit = state.rateLimit)
            }
            Spacer(Modifier.height(24.dp))

            SettingsSection(title = "Local data") {
                LocalDataCard(
                    addressCount = state.addressCount,
                    isClearing = state.isClearingHistory,
                    onClear = { confirmClearHistory = true },
                )
            }
            Spacer(Modifier.height(24.dp))

            SettingsSection(title = "About") {
                AboutCard()
            }
            Spacer(Modifier.height(32.dp))
        }

        NoxSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        )
    }

    if (confirmRemoveKey) {
        NoxDialog(
            onDismissRequest = { confirmRemoveKey = false },
            title = "Remove API key?",
            message = "NoxMail will forget the key and remove every address, cached message and budget detail stored on this device. Your addresses on NoxFake are not deleted. You'll return to the welcome screen.",
            confirmText = "Remove key",
            destructive = true,
            onConfirm = {
                confirmRemoveKey = false
                viewModel.removeApiKey()
            },
        )
    }

    if (confirmClearHistory) {
        NoxDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = "Clear local history?",
            message = "Every address and cached message stored on this device will be removed, and Inbox will be empty. Your NoxFake API key and hourly usage stay, and addresses on NoxFake are not deleted.",
            confirmText = "Clear history",
            destructive = true,
            onConfirm = {
                confirmClearHistory = false
                viewModel.clearLocalHistory()
            },
        )
    }

    if (state.keyDialog.open) {
        val dialog = state.keyDialog
        NoxDialog(
            onDismissRequest = viewModel::dismissKeyDialog,
            title = "Change API key",
            message = "Paste a NoxFake API key. NoxMail checks it with one request before saving. Switching to a different key clears the addresses and history stored on this device, because they belong to the old key.",
            confirmText = "Save key",
            confirmEnabled = dialog.canSubmit,
            confirmLoading = dialog.inProgress,
            onConfirm = viewModel::submitKey,
            content = {
                ApiKeyField(
                    value = dialog.input,
                    onValueChange = viewModel::onKeyInputChange,
                    visible = dialog.visible,
                    onToggleVisibility = viewModel::toggleKeyVisibility,
                    enabled = !dialog.inProgress,
                    isError = dialog.error != null,
                    onDone = { if (dialog.canSubmit) viewModel.submitKey() },
                )
                val error = dialog.error
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = apiErrorMessage(error),
                        style = MaterialTheme.typography.bodySmall,
                        color = NoxError,
                    )
                }
            },
        )
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = NoxTextSecondary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        content()
    }
}

@Composable
private fun ApiKeyCard(
    maskedKey: String?,
    isRemoving: Boolean,
    onChange: () -> Unit,
    onRemove: () -> Unit,
) {
    NoxCard(contentPadding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(42.dp).background(NoxPrimarySoft, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = NoxIcons.Lock,
                    contentDescription = null,
                    tint = NoxPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("NoxFake API key", style = MaterialTheme.typography.titleMedium, color = NoxTextPrimary)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = maskedKey ?: "Not saved",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 0.5.sp,
                    ),
                    color = NoxTextSecondary,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "Sent only to noxfake.com over HTTPS and stored encrypted with Android Keystore. Never logged, never included in backups.",
            style = MaterialTheme.typography.bodySmall,
            color = NoxTextSecondary,
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(
                text = "Change key",
                onClick = onChange,
                enabled = !isRemoving,
                modifier = Modifier.weight(1f),
            )
            SecondaryButton(
                text = "Remove key",
                onClick = onRemove,
                enabled = !isRemoving,
                loading = isRemoving,
                contentColor = NoxError,
                borderColor = NoxError.copy(alpha = 0.35f),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RefreshingCard(
    autoRefreshMinutes: Int,
    refreshOnOpen: Boolean,
    onAutoRefreshChange: (Int) -> Unit,
    onRefreshOnOpenChange: (Boolean) -> Unit,
) {
    NoxCard(contentPadding = PaddingValues(20.dp)) {
        Text("Auto-refresh", style = MaterialTheme.typography.titleMedium, color = NoxTextPrimary)
        Spacer(Modifier.height(3.dp))
        Text(
            text = "Check Inbox for new mail on a timer while Inbox is on screen. Off by default.",
            style = MaterialTheme.typography.bodySmall,
            color = NoxTextSecondary,
        )
        Spacer(Modifier.height(14.dp))
        IntervalChips(selectedMinutes = autoRefreshMinutes, onSelect = onAutoRefreshChange)
        Spacer(Modifier.height(18.dp))
        HorizontalDivider(color = NoxBorder)
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Refresh when Inbox opens", style = MaterialTheme.typography.titleMedium, color = NoxTextPrimary)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "Fetch the latest messages each time you switch to the Inbox tab.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NoxTextSecondary,
                )
            }
            Switch(
                checked = refreshOnOpen,
                onCheckedChange = onRefreshOnOpenChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = NoxPrimary,
                    checkedBorderColor = NoxPrimary,
                    uncheckedThumbColor = NoxTextTertiary,
                    uncheckedTrackColor = NoxSurfaceMuted,
                    uncheckedBorderColor = NoxBorderStrong,
                ),
            )
        }
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = NoxBorder)
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = NoxIcons.Info,
                contentDescription = null,
                tint = NoxPrimary,
                modifier = Modifier.padding(top = 1.dp).size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Manual refresh is always available in Inbox. Every check uses one request from the shared hourly budget, and NoxMail never retries on its own.",
                style = MaterialTheme.typography.bodySmall,
                color = NoxTextSecondary,
            )
        }
    }
}

@Composable
private fun IntervalChips(selectedMinutes: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        UserPreferences.AUTO_REFRESH_OPTIONS.chunked(3).forEach { rowOptions ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowOptions.forEach { minutes ->
                    val selected = selectedMinutes == minutes
                    Surface(
                        onClick = { onSelect(minutes) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) NoxPrimary else NoxSurfaceMuted,
                        contentColor = if (selected) Color.White else NoxTextPrimary,
                        border = if (selected) null else BorderStroke(1.dp, NoxBorder),
                    ) {
                        Text(
                            text = if (minutes == 0) "Off" else "$minutes min",
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.padding(vertical = 11.dp, horizontal = 4.dp),
                        )
                    }
                }
                repeat(3 - rowOptions.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ApiUsageCard(rateLimit: RateLimitState) {
    val now = rememberNowMillis(15_000)
    val usage = rateLimit.normalizedAt(now)
    val limit = usage.limit
    val remaining = usage.remaining
    NoxCard(contentPadding = PaddingValues(20.dp)) {
        if (limit != null && remaining != null && limit > 0) {
            val left = remaining.coerceIn(0, limit)
            val blocked = usage.isBlockedAt(now)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "$left",
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontSize = 44.sp,
                        lineHeight = 46.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    color = if (blocked) NoxError else NoxTextPrimary,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "of $limit requests left",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NoxTextSecondary,
                    modifier = Modifier.padding(bottom = 6.dp).weight(1f),
                )
                if (blocked) {
                    StatusPill(
                        text = "Limit reached",
                        containerColor = NoxErrorSoft,
                        contentColor = NoxError,
                        dotColor = NoxError,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .background(NoxSurfaceMuted, RoundedCornerShape(50)),
            ) {
                val fraction = left.toFloat() / limit.toFloat()
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .height(8.dp)
                        .background(if (blocked) NoxError else NoxPrimary, RoundedCornerShape(50)),
                )
            }
            Spacer(Modifier.height(12.dp))
            val resetText = TimeFormat.formatResetAt(usage.resetAtEpochSeconds, now)
            val caption = when {
                resetText != null && blocked -> "Requests resume at $resetText."
                resetText != null -> "Window resets at $resetText."
                else -> "NoxFake refills 60 requests every hour."
            }
            Text(caption, style = MaterialTheme.typography.bodySmall, color = NoxTextSecondary)
            Spacer(Modifier.height(4.dp))
            val updated = usage.updatedAtMillis
            Text(
                text = if (updated != null) {
                    "Measured ${TimeFormat.formatElapsed(updated, now)} · shared by every address on this key."
                } else {
                    "Shared by every address on this key."
                },
                style = MaterialTheme.typography.bodySmall,
                color = NoxTextSecondary,
            )
        } else {
            Text("No requests measured yet", style = MaterialTheme.typography.titleMedium, color = NoxTextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Usage appears here after your first request. NoxFake allows 60 requests per hour per API key, shared across all addresses.",
                style = MaterialTheme.typography.bodySmall,
                color = NoxTextSecondary,
            )
        }
    }
}

@Composable
private fun LocalDataCard(
    addressCount: Int,
    isClearing: Boolean,
    onClear: () -> Unit,
) {
    NoxCard(contentPadding = PaddingValues(20.dp)) {
        Text("Clear local history", style = MaterialTheme.typography.titleMedium, color = NoxTextPrimary)
        Spacer(Modifier.height(3.dp))
        Text(
            text = if (addressCount == 0) {
                "No addresses are saved on this device."
            } else {
                "$addressCount ${if (addressCount == 1) "address is" else "addresses are"} saved on this device. Your API key and usage stay."
            },
            style = MaterialTheme.typography.bodySmall,
            color = NoxTextSecondary,
        )
        Spacer(Modifier.height(14.dp))
        SecondaryButton(
            text = if (isClearing) "Clearing…" else "Clear local history",
            onClick = onClear,
            enabled = addressCount > 0 && !isClearing,
            loading = isClearing,
            contentColor = NoxError,
            borderColor = NoxError.copy(alpha = 0.35f),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Removes addresses and cached messages from this device only. Nothing is deleted on NoxFake.",
            style = MaterialTheme.typography.bodySmall,
            color = NoxTextSecondary,
        )
    }
}

@Composable
private fun AboutCard() {
    NoxCard(contentPadding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(size = 44.dp, cornerRadius = 14.dp, iconSize = 23.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("NoxMail", style = MaterialTheme.typography.titleLarge, color = NoxTextPrimary)
                Text(
                    text = "Version ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = NoxTextSecondary,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "A focused native Android client for NoxFake temporary email addresses. No ads, no analytics, no background tracking.",
            style = MaterialTheme.typography.bodyMedium,
            color = NoxTextSecondary,
        )
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = NoxBorder)
        Spacer(Modifier.height(12.dp))
        AboutFact(label = "Service", value = "NoxFake · noxfake.com (HTTPS)")
        AboutFact(label = "API key", value = "Encrypted with Android Keystore")
        AboutFact(label = "Typefaces", value = "Instrument Serif & Manrope · SIL OFL 1.1")
        AboutFact(label = "Icons", value = "Material Icons · Apache 2.0")
        Spacer(Modifier.height(4.dp))
        Text(
            text = "NoxMail is an independent client and is not operated by NoxFake.",
            style = MaterialTheme.typography.bodySmall,
            color = NoxTextSecondary,
        )
    }
}

@Composable
private fun AboutFact(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = NoxTextSecondary,
            modifier = Modifier.width(84.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(color = NoxTextPrimary, fontWeight = FontWeight.Medium),
            modifier = Modifier.weight(1f),
        )
    }
}

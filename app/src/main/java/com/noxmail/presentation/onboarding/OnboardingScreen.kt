package com.noxmail.presentation.onboarding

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxmail.presentation.components.ApiKeyField
import com.noxmail.presentation.components.NOXFAKE_API_KEY_URL
import com.noxmail.presentation.components.BrandMark
import com.noxmail.presentation.components.NoxCard
import com.noxmail.presentation.components.NoxIcons
import com.noxmail.presentation.components.NoxSnackbarHost
import com.noxmail.presentation.components.PrimaryButton
import com.noxmail.presentation.components.TextAction
import com.noxmail.presentation.components.apiErrorMessage
import com.noxmail.presentation.components.openHttpLinkInBrowser
import com.noxmail.presentation.theme.NoxBackground
import com.noxmail.presentation.theme.NoxError
import com.noxmail.presentation.theme.NoxPrimary
import com.noxmail.presentation.theme.NoxPrimarySoft
import com.noxmail.presentation.theme.NoxTextPrimary
import com.noxmail.presentation.theme.NoxTextSecondary
import kotlinx.coroutines.launch

/**
 * First-run screen. NoxMail is unusable without a NoxFake API key, so this screen explains what
 * the key is used for, validates it against NoxFake and only then lets the user continue.
 */
@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel,
    onCompleted: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.completed) {
        if (state.completed) onCompleted()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NoxBackground)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(size = 40.dp, cornerRadius = 13.dp, iconSize = 21.dp)
                Spacer(Modifier.width(10.dp))
                Text("NoxMail", style = MaterialTheme.typography.titleLarge, color = NoxTextPrimary)
            }

            Spacer(Modifier.height(40.dp))
            Text(
                text = buildAnnotatedString {
                    append("A quiet inbox for your ")
                    withStyle(SpanStyle(color = NoxPrimary, fontStyle = FontStyle.Italic)) {
                        append("temporary")
                    }
                    append(" addresses.")
                },
                style = MaterialTheme.typography.displayLarge,
                color = NoxTextPrimary,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "NoxMail gives NoxFake's disposable addresses a calm, native home. Bring your own API key — nothing else is required.",
                style = MaterialTheme.typography.bodyLarge,
                color = NoxTextSecondary,
            )

            Spacer(Modifier.height(26.dp))
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                FeatureRow(
                    icon = NoxIcons.Lock,
                    title = "Your key stays on your device",
                    text = "The key is encrypted with Android Keystore and only sent to noxfake.com over HTTPS.",
                )
                FeatureRow(
                    icon = NoxIcons.Timer,
                    title = "Calm by default",
                    text = "Auto-refresh is off until you turn it on, and every address shares one clear hourly budget.",
                )
                FeatureRow(
                    icon = NoxIcons.Mail,
                    title = "Built for reading",
                    text = "HTML mail opens with scripts and remote content blocked, with a readable plain-text fallback.",
                )
            }

            Spacer(Modifier.height(30.dp))
            NoxCard(elevated = true, contentPadding = PaddingValues(20.dp)) {
                Text("Connect NoxFake", style = MaterialTheme.typography.titleLarge, color = NoxTextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Paste the API key from your NoxFake account. NoxMail checks it with a single request before saving.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NoxTextSecondary,
                )
                Spacer(Modifier.height(18.dp))
                ApiKeyField(
                    value = state.apiKey,
                    onValueChange = viewModel::onKeyChange,
                    visible = state.showKey,
                    onToggleVisibility = viewModel::onToggleVisibility,
                    enabled = !state.isValidating,
                    isError = state.error != null,
                    onDone = viewModel::onSubmit,
                )
                if (state.error != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            imageVector = NoxIcons.Warning,
                            contentDescription = null,
                            tint = NoxError,
                            modifier = Modifier.padding(top = 1.dp).size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = apiErrorMessage(state.error!!),
                            style = MaterialTheme.typography.bodySmall,
                            color = NoxError,
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                PrimaryButton(
                    text = if (state.isValidating) "Checking key…" else "Continue",
                    onClick = viewModel::onSubmit,
                    enabled = state.canSubmit,
                    loading = state.isValidating,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Need a key?",
                        style = MaterialTheme.typography.bodySmall,
                        color = NoxTextSecondary,
                    )
                    TextAction(
                        text = "Get one at noxfake.com",
                        onClick = {
                            if (!openHttpLinkInBrowser(context, NOXFAKE_API_KEY_URL)) {
                                scope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        "No browser is available on this device. Visit noxfake.com to get an API key.",
                                    )
                                }
                            }
                        },
                        modifier = Modifier.padding(start = 2.dp),
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = "NoxMail never sees your NoxFake password. No account, analytics or tracking — just the key you paste here and the addresses you choose to keep.",
                style = MaterialTheme.typography.bodySmall,
                color = NoxTextSecondary,
            )
            Spacer(Modifier.height(28.dp))
        }

        NoxSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        )
    }
}

@Composable
private fun FeatureRow(icon: ImageVector, title: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier.size(38.dp).background(NoxPrimarySoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = NoxPrimary, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = NoxTextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = NoxTextSecondary)
        }
    }
}

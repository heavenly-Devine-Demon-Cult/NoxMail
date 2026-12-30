package com.noxmail.presentation.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noxmail.presentation.theme.NoxPrimary
import com.noxmail.presentation.theme.NoxTextPrimary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** NoxFake's own page for creating an API key (the "Get an API key" link from its developer docs). */
const val NOXFAKE_API_KEY_URL = "https://noxfake.com/login.php"

/** NoxFake's public home page, shown in the About card. */
const val NOXFAKE_SITE_URL = "https://noxfake.com/"

/** NoxMail brand mark: a terracotta tile with the white @ glyph. */
@Composable
fun BrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    cornerRadius: Dp = 18.dp,
    iconSize: Dp = 28.dp,
) {
    Box(
        modifier = modifier.size(size).background(NoxPrimary, RoundedCornerShape(cornerRadius)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = NoxIcons.At,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(iconSize),
        )
    }
}

/** Copies plain text to the system clipboard under [label]. */
fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

/** Only web links may ever be handed to another app. */
fun isHttpUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

/**
 * Opens an `http(s)` link in the user's browser. Any other scheme is refused, and a missing
 * browser is handled gracefully instead of crashing.
 */
fun openHttpLinkInBrowser(context: Context, url: String): Boolean {
    if (!isHttpUrl(url)) return false
    return try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}

/**
 * Collects one-shot UI messages (from a ViewModel's `Channel`) into [hostState]. A new message
 * replaces whatever snackbar is currently showing so the latest outcome is never hidden behind
 * a queue of older ones.
 */
@Composable
fun CollectUiMessages(hostState: SnackbarHostState, messages: Flow<String>) {
    LaunchedEffect(hostState, messages) {
        val scope = this
        messages.collect { text ->
            hostState.currentSnackbarData?.dismiss()
            scope.launch { hostState.showSnackbar(text) }
        }
    }
}

/** Dark, rounded snackbar used for lightweight confirmations and failure messages. */
@Composable
fun NoxSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = NoxTextPrimary,
            contentColor = Color.White,
            shadowElevation = 8.dp,
        ) {
            Text(
                text = data.visuals.message,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            )
        }
    }
}

package com.noxmail.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.noxmail.presentation.theme.NoxError
import com.noxmail.presentation.theme.NoxPrimary
import com.noxmail.presentation.theme.NoxSurface
import com.noxmail.presentation.theme.NoxTextSecondary

/**
 * NoxMail's confirmation dialog: serif title, calm explanation, optional custom content
 * (e.g. a key input) and a clear primary/destructive action. Dismissal is locked while busy.
 */
@Composable
fun NoxDialog(
    onDismissRequest: () -> Unit,
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String = "Cancel",
    destructive: Boolean = false,
    confirmLoading: Boolean = false,
    confirmEnabled: Boolean = true,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Dialog(
        onDismissRequest = { if (!confirmLoading) onDismissRequest() },
        properties = DialogProperties(
            dismissOnBackPress = !confirmLoading,
            dismissOnClickOutside = !confirmLoading,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = modifier.fillMaxWidth().widthIn(max = 420.dp),
                shape = RoundedCornerShape(28.dp),
                color = NoxSurface,
                shadowElevation = 18.dp,
            ) {
                Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 26.dp, bottom = 18.dp)) {
                    Text(text = title, style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NoxTextSecondary,
                    )
                    if (content != null) {
                        Spacer(Modifier.height(16.dp))
                        content()
                    }
                    Spacer(Modifier.height(22.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextAction(
                            text = dismissText,
                            onClick = onDismissRequest,
                            enabled = !confirmLoading,
                            color = NoxTextSecondary,
                        )
                        PrimaryButton(
                            text = confirmText,
                            onClick = onConfirm,
                            enabled = confirmEnabled && !confirmLoading,
                            loading = confirmLoading,
                            containerColor = if (destructive) NoxError else NoxPrimary,
                        )
                    }
                }
            }
        }
    }
}

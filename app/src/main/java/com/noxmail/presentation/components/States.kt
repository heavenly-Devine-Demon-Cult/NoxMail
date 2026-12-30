package com.noxmail.presentation.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.noxmail.domain.model.TempAddress
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.noxmail.domain.util.TimeFormat
import com.noxmail.presentation.theme.NoxBorder
import com.noxmail.presentation.theme.NoxError
import com.noxmail.presentation.theme.NoxErrorSoft
import com.noxmail.presentation.theme.NoxPrimary
import com.noxmail.presentation.theme.NoxPrimarySoft
import com.noxmail.presentation.theme.NoxSurface
import com.noxmail.presentation.theme.NoxTextPrimary
import com.noxmail.presentation.theme.NoxTextSecondary
import kotlinx.coroutines.delay

/** Friendly empty / zero-data state with an icon medallion, title, explanation and optional CTA. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    actionLoading: Boolean = false,
    actionIcon: ImageVector? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(84.dp).background(NoxPrimarySoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = NoxPrimary, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = NoxTextPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = NoxTextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp),
        )
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(22.dp))
            PrimaryButton(
                text = actionText,
                onClick = onAction,
                loading = actionLoading,
                leadingIcon = actionIcon,
            )
        }
    }
}

/** Soft informational banner (primary tint by default). */
@Composable
fun NoticeCard(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = NoxIcons.Info,
    containerColor: Color = NoxPrimarySoft,
    contentColor: Color = NoxTextPrimary,
    iconTint: Color = NoxPrimary,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    actionLoading: Boolean = false,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.padding(top = 1.dp).size(19.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                    modifier = Modifier.padding(top = 1.dp, end = 6.dp),
                )
                if (actionText != null && onAction != null) {
                    Spacer(Modifier.height(4.dp))
                    TextAction(
                        text = actionText,
                        onClick = onAction,
                        enabled = !actionLoading,
                        color = iconTint,
                        modifier = Modifier.padding(start = 0.dp),
                    )
                }
            }
        }
    }
}

/** Error banner with a title, friendly explanation and optional recovery action. */
@Composable
fun ErrorNotice(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    actionLoading: Boolean = false,
    icon: ImageVector = NoxIcons.Warning,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = NoxErrorSoft,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = NoxError,
                    modifier = Modifier.padding(top = 1.dp).size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f).padding(top = 1.dp, end = 6.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = NoxError)
                    Spacer(Modifier.height(2.dp))
                    Text(message, style = MaterialTheme.typography.bodySmall, color = NoxTextPrimary.copy(alpha = 0.82f))
                }
            }
            if (actionText != null && onAction != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextAction(
                        text = actionText,
                        onClick = onAction,
                        enabled = !actionLoading,
                        color = NoxError,
                        leadingIcon = if (actionLoading) null else NoxIcons.Refresh,
                    )
                }
            }
        }
    }
}

/** Pulsing placeholder block used while the first inbox load is in flight. */
@Composable
fun SkeletonBox(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeletonAlpha",
    )
    Box(modifier.clip(shape).background(NoxBorder.copy(alpha = alpha)))
}

/** Three skeleton message cards shown while the initial inbox request is running. */
@Composable
fun MessageSkeletonList(modifier: Modifier = Modifier, count: Int = 3) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(count) { index ->
            NoxCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp), shape = RoundedCornerShape(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SkeletonBox(Modifier.width(if (index % 2 == 0) 110.dp else 140.dp).height(13.dp))
                        Spacer(Modifier.height(11.dp))
                        SkeletonBox(Modifier.fillMaxWidth(if (index % 2 == 0) 0.82f else 0.66f).height(15.dp))
                        Spacer(Modifier.height(11.dp))
                        SkeletonBox(Modifier.width(70.dp).height(11.dp))
                    }
                    Spacer(Modifier.width(16.dp))
                    SkeletonBox(Modifier.size(40.dp), CircleShape)
                }
            }
        }
    }
}

/** Circular loading indicator centered in available space. */
@Composable
fun CenteredLoader(modifier: Modifier = Modifier, label: String? = null) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = NoxPrimary, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
        if (label != null) {
            Spacer(Modifier.height(12.dp))
            Text(label, style = MaterialTheme.typography.bodySmall, color = NoxTextSecondary)
        }
    }
}

/** A wall-clock value that updates on a fixed interval; used for countdowns and "x ago" labels. */
@Composable
fun rememberNowMillis(intervalMillis: Long = 1000L): Long {
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(intervalMillis)
            value = System.currentTimeMillis()
        }
    }
    return now
}

/**
 * Tracks whether [address] has expired, flipping exactly when its expiry moment passes (or
 * immediately when NoxFake already reported it expired). Only this composable recomposes.
 */
@Composable
fun rememberIsExpired(address: TempAddress?): Boolean {
    val expiresAt = address?.expiresAtSeconds
    val apiExpired = address?.apiExpired == true
    var expired by remember(expiresAt, apiExpired) {
        androidx.compose.runtime.mutableStateOf(
            apiExpired || (expiresAt != null && System.currentTimeMillis() >= expiresAt * 1000L),
        )
    }
    LaunchedEffect(expiresAt, apiExpired) {
        if (apiExpired || expiresAt == null) {
            expired = apiExpired
            return@LaunchedEffect
        }
        val remaining = expiresAt * 1000L - System.currentTimeMillis()
        if (remaining <= 0L) {
            expired = true
        } else {
            delay(remaining + 100L)
            expired = true
        }
    }
    return expired
}

/**
 * Ticking expiry label: "Expires in 29:58", "Expired 5m ago", "Expired" (API-confirmed) or
 * "Expiry unknown" when the API did not provide one.
 */
@Composable
fun ExpiryLabel(
    expiresAtSeconds: Long?,
    apiExpired: Boolean,
    modifier: Modifier = Modifier,
    color: Color? = null,
    tick: Boolean = true,
) {
    val now = if (tick) rememberNowMillis() else System.currentTimeMillis()
    val expired = apiExpired || (expiresAtSeconds != null && now >= expiresAtSeconds * 1000L)
    val text = when {
        apiExpired -> "Expired"
        else -> TimeFormat.formatExpiry(expiresAtSeconds, now)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = color ?: if (expired) NoxError else NoxTextSecondary,
        modifier = modifier,
    )
}

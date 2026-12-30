package com.noxmail.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noxmail.presentation.theme.NoxBorder
import com.noxmail.presentation.theme.NoxSurface

/**
 * The card used across NoxMail: white surface, 24dp corners, hairline border, generous padding
 * and an optional whisper-soft shadow for the few cards that should sit above the rest.
 */
@Composable
fun NoxCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(24.dp),
    containerColor: Color = NoxSurface,
    borderColor: Color = NoxBorder,
    borderWidth: Dp = 1.dp,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    elevated: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val surfaceModifier = if (elevated) {
        modifier.shadow(
            elevation = 14.dp,
            shape = shape,
            clip = false,
            ambientColor = Color(0x14171916),
            spotColor = Color(0x17171916),
        )
    } else {
        modifier
    }
    val border = BorderStroke(borderWidth, borderColor)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = surfaceModifier,
            shape = shape,
            color = containerColor,
            contentColor = Color.Unspecified,
            border = border,
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    } else {
        Surface(
            modifier = surfaceModifier,
            shape = shape,
            color = containerColor,
            contentColor = Color.Unspecified,
            border = border,
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
}

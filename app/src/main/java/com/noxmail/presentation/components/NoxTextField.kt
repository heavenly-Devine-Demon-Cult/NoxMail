package com.noxmail.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.noxmail.presentation.theme.Manrope
import com.noxmail.presentation.theme.NoxBorder
import com.noxmail.presentation.theme.NoxError
import com.noxmail.presentation.theme.NoxPrimary
import com.noxmail.presentation.theme.NoxSurface
import com.noxmail.presentation.theme.NoxSurfaceMuted
import com.noxmail.presentation.theme.NoxTextPrimary
import com.noxmail.presentation.theme.NoxTextSecondary
import com.noxmail.presentation.theme.NoxTextTertiary

/**
 * Single-line text field that matches the NoxMail card language: white surface, 18dp corners,
 * a hairline border that turns terracotta on focus and red on error, and a 56dp minimum height.
 */
@Composable
fun NoxTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(18.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val borderColor = when {
        isError -> NoxError
        focused -> NoxPrimary
        else -> NoxBorder
    }

    Column(modifier) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = NoxTextSecondary,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = NoxTextPrimary,
                fontFamily = Manrope,
                fontWeight = FontWeight.Medium,
            ),
            cursorBrush = SolidColor(NoxPrimary),
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = interactionSource,
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { innerTextField ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .shadow(
                            elevation = if (focused) 8.dp else 0.dp,
                            shape = shape,
                            clip = false,
                            ambientColor = Color(0x1FC66B4E),
                            spotColor = Color(0x1FC66B4E),
                        )
                        .background(if (enabled) NoxSurface else NoxSurfaceMuted, shape)
                        .border(1.dp, borderColor, shape)
                        .padding(
                            start = 16.dp,
                            end = if (trailingIcon != null) 6.dp else 16.dp,
                            top = 6.dp,
                            bottom = 6.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = NoxTextTertiary,
                                maxLines = 1,
                            )
                        }
                        innerTextField()
                    }
                    if (trailingIcon != null) {
                        trailingIcon()
                    }
                }
            },
        )
    }
}

/**
 * The NoxFake API key input shared by onboarding and the "Change key" dialog:
 * masked by default, with a show/hide toggle and no autocorrect or suggestions.
 */
@Composable
fun ApiKeyField(
    value: String,
    onValueChange: (String) -> Unit,
    visible: Boolean,
    onToggleVisibility: () -> Unit,
    enabled: Boolean,
    isError: Boolean,
    modifier: Modifier = Modifier,
    onDone: () -> Unit = {},
) {
    NoxTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = "tm_••••••••••••••••••••",
        modifier = modifier,
        label = "NoxFake API key",
        enabled = enabled,
        isError = isError,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            SoftIconButton(
                icon = if (visible) NoxIcons.EyeOff else NoxIcons.Eye,
                contentDescription = if (visible) "Hide API key" else "Show API key",
                onClick = onToggleVisibility,
                enabled = enabled,
                showBorder = false,
                containerColor = Color.Transparent,
                tint = NoxTextSecondary,
                size = 44.dp,
                iconSize = 21.dp,
            )
        },
    )
}

package com.noxmail.presentation.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.noxmail.R

/** Instrument Serif — editorial display face used for screen titles, headlines and big numbers. */
val InstrumentSerif = FontFamily(
    Font(R.font.instrument_serif_regular, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.instrument_serif_italic, FontWeight.Normal, FontStyle.Italic),
)

/** Manrope — clean geometric sans for every piece of interface text. */
val Manrope = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold),
    Font(R.font.manrope_extrabold, FontWeight.ExtraBold),
)

private val Display = TextStyle(
    fontFamily = InstrumentSerif,
    fontWeight = FontWeight.Normal,
    color = NoxTextPrimary,
)

val NoxTypography = Typography(
    // Display / editorial
    displayLarge = Display.copy(fontSize = 46.sp, lineHeight = 48.sp, letterSpacing = (-0.4).sp),
    displayMedium = Display.copy(fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-0.3).sp),
    displaySmall = Display.copy(fontSize = 36.sp, lineHeight = 40.sp),
    headlineLarge = Display.copy(fontSize = 34.sp, lineHeight = 38.sp),
    headlineMedium = Display.copy(fontSize = 30.sp, lineHeight = 34.sp),
    headlineSmall = Display.copy(fontSize = 26.sp, lineHeight = 31.sp),

    // Interface titles
    titleLarge = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 20.sp,
        lineHeight = 26.sp, letterSpacing = (-0.2).sp, color = NoxTextPrimary,
    ),
    titleMedium = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
        lineHeight = 22.sp, letterSpacing = (-0.1).sp, color = NoxTextPrimary,
    ),
    titleSmall = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        lineHeight = 20.sp, color = NoxTextPrimary,
    ),

    // Body
    bodyLarge = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 16.sp,
        lineHeight = 25.sp, color = NoxTextPrimary,
    ),
    bodyMedium = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 14.sp,
        lineHeight = 21.sp, color = NoxTextPrimary,
    ),
    bodySmall = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 12.5.sp,
        lineHeight = 18.sp, color = NoxTextSecondary,
    ),

    // Labels / buttons
    labelLarge = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
        lineHeight = 20.sp, letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
        lineHeight = 16.sp, letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 10.5.sp,
        lineHeight = 14.sp, letterSpacing = 1.0.sp,
    ),
)

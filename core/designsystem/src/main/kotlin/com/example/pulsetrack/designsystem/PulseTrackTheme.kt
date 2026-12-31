package com.example.pulsetrack.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Day =
    lightColorScheme(
        primary = Color(0xFF264FDA),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDCE6FF),
        onPrimaryContainer = Color(0xFF1238B5),
        secondary = Color(0xFF006B5D),
        secondaryContainer = Color(0xFFC5F5E9),
        onSecondaryContainer = Color(0xFF004D42),
        tertiary = Color(0xFFC74719),
        background = Color(0xFFF6F8FD),
        onBackground = Color(0xFF121D36),
        surface = Color(0xFFF6F8FD),
        surfaceContainer = Color.White,
        surfaceTint = Color(0xFF264FDA),
        onSurface = Color(0xFF121D36),
        onSurfaceVariant = Color(0xFF515E77),
    )

private val Night =
    darkColorScheme(
        primary = Color(0xFFAEC6FF),
        onPrimary = Color(0xFF08265B),
        primaryContainer = Color(0xFF213963),
        onPrimaryContainer = Color(0xFFDCE6FF),
        secondary = Color(0xFF64E9CA),
        secondaryContainer = Color(0xFF15463F),
        onSecondaryContainer = Color(0xFF95F6DE),
        tertiary = Color(0xFFFF9364),
        background = Color(0xFF0C1321),
        onBackground = Color(0xFFEDF3FF),
        surface = Color(0xFF0C1321),
        surfaceContainer = Color(0xFF141F33),
        surfaceTint = Color(0xFFAEC6FF),
        onSurface = Color(0xFFEDF3FF),
        onSurfaceVariant = Color(0xFFB2BFD6),
    )

private val PulseTypography =
    Typography().run {
        copy(
            headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
            headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
            labelMedium = labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        )
    }

@Composable
fun PulseTrackTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Night else Day,
        typography = PulseTypography,
        content = content,
    )
}

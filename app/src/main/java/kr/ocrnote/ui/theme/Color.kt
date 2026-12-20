package kr.ocrnote.ui.theme

import androidx.compose.material3.*
import androidx.compose.ui.graphics.Color

internal val Paper = lightColorScheme(
    primary = Color(0xFF28559B), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE9FF), onPrimaryContainer = Color(0xFF133B75),
    background = Color(0xFFFAFAF7), surface = Color(0xFFFAFAF7),
    onBackground = Color(0xFF1B2028), onSurface = Color(0xFF1B2028),
    surfaceContainer = Color(0xFFEEEFF1), surfaceContainerLow = Color(0xFFF3F4F5),
    surfaceContainerHigh = Color(0xFFE7EBEF), surfaceContainerHighest = Color(0xFFE2E6EC),
    surfaceVariant = Color(0xFFE2E6EC), onSurfaceVariant = Color(0xFF515D6D),
    outlineVariant = Color(0xFFDCE0E5), surfaceTint = Color(0xFF28559B),
    inversePrimary = Color(0xFFAAC8FF),
)

internal val Night = darkColorScheme(
    primary = Color(0xFFAAC8FF), onPrimary = Color(0xFF092F65),
    primaryContainer = Color(0xFF243F67), onPrimaryContainer = Color(0xFFDCE9FF),
    background = Color(0xFF141619), surface = Color(0xFF141619),
    onBackground = Color(0xFFE8EBF0), onSurface = Color(0xFFE8EBF0),
    surfaceContainer = Color(0xFF23272E), surfaceContainerLow = Color(0xFF1C2026),
    surfaceContainerHigh = Color(0xFF2B3037), surfaceContainerHighest = Color(0xFF333942),
    surfaceVariant = Color(0xFF333942), onSurfaceVariant = Color(0xFFBDC6D4),
    outlineVariant = Color(0xFF39404A), surfaceTint = Color(0xFFAAC8FF),
    inversePrimary = Color(0xFF28559B),
)

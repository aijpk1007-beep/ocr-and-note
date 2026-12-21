package kr.ocrnote.ui.theme

import androidx.compose.material3.*
import androidx.compose.ui.graphics.Color

internal val Paper = lightColorScheme(
    primary = Color(0xFF3B7BF6), onPrimary = Color.White,
    primaryContainer = Color(0xFFEAF1FF), onPrimaryContainer = Color(0xFF3B7BF6),
    background = Color(0xFFFFFFFF), surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF1F2430), onSurface = Color(0xFF1F2430),
    surfaceContainer = Color(0xFFF5F8FC), surfaceContainerLow = Color(0xFFF5F8FC),
    surfaceContainerHigh = Color(0xFFF5F8FC), surfaceContainerHighest = Color(0xFFF1F4F8),
    surfaceVariant = Color(0xFFF1F4F8), onSurfaceVariant = Color(0xFF6B7380),
    outlineVariant = Color(0xFFDCE0E5), surfaceTint = Color(0xFF3B7BF6),
    inversePrimary = Color(0xFF8DB4FF),
)

internal val Night = darkColorScheme(
    primary = Color(0xFF8DB4FF), onPrimary = Color(0xFF092F65),
    primaryContainer = Color(0xFF243F67), onPrimaryContainer = Color(0xFFDCE9FF),
    background = Color(0xFF16181D), surface = Color(0xFF16181D),
    onBackground = Color(0xFFE8EBF0), onSurface = Color(0xFFE8EBF0),
    surfaceContainer = Color(0xFF1F232A), surfaceContainerLow = Color(0xFF1F232A),
    surfaceContainerHigh = Color(0xFF1F232A), surfaceContainerHighest = Color(0xFF333942),
    surfaceVariant = Color(0xFF333942), onSurfaceVariant = Color(0xFFBDC6D4),
    outlineVariant = Color(0xFF39404A), surfaceTint = Color(0xFF8DB4FF),
    inversePrimary = Color(0xFF3B7BF6),
)

internal val ColorScheme.chipText get() = if (primary == Paper.primary) Color(0xFF5B6472) else onSurfaceVariant
internal val ColorScheme.createCard get() = if (primary == Paper.primary) Color(0xFFF3F7FF) else primaryContainer
internal val ColorScheme.pressed get() = if (primary == Paper.primary) Color(0xFF2F66D6) else inversePrimary
internal val softShadow = Color.Black.copy(alpha = .08f)
internal val searchHighlight = Color(0xFFFFC107)
internal val searchBorder = Color(0xFFFF8F00)
internal val reviewForgot = Color(0xFFFFDAD6)
internal val reviewUnsure = Color(0xFFFFEDB3)
internal val reviewKnown = Color(0xFFC6EFD6)

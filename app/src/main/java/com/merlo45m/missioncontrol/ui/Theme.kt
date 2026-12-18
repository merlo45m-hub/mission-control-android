package com.merlo45m.missioncontrol.ui

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFFF6B9D),
    primaryContainer = Color(0xFFFF99BB),
    secondary = Color(0xFF4ECDC4),
    secondaryContainer = Color(0xFF7EE5DD),
    tertiary = Color(0xFFFFD166),
    tertiaryContainer = Color(0xFFFFE8A3),
    error = Color(0xFFFF6B6B),
    errorContainer = Color(0xFFFF9E9E),
    background = Color(0xFF121212),
    surface = Color(0xFF1E1E1E),
    onPrimary = Color.Black,
    onSecondary = Color.Black,
    onTertiary = Color.Black,
    onError = Color.Black,
    onBackground = Color.White,
    onSurface = Color.White,
    outline = Color(0xFF6E6E6E),
    outlineVariant = Color(0xFF4A4A4A),
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFFE84A7A),
    primaryContainer = Color(0xFFFFDDE6),
    secondary = Color(0xFF00B5AD),
    secondaryContainer = Color(0xFFCFECE9),
    tertiary = Color(0xFFE8B000),
    tertiaryContainer = Color(0xFFFFF3CF),
    error = Color(0xFFD32F2F),
    errorContainer = Color(0xFFFFDAD6),
    background = Color(0xFFFAFAFA),
    surface = Color.White,
    onPrimary = Color.White,
    onSecondary = Color.Black,
    onTertiary = Color.Black,
    onError = Color.White,
    onBackground = Color.Black,
    onSurface = Color.Black,
    outline = Color(0xFF757575),
    outlineVariant = Color(0xFFCACACA),
)

@Composable
fun MissionControlTheme(
    darkTheme: Boolean = true, // Force dark for terminal feel
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = (view.context as? Activity) ?: return@SideEffect
            WindowCompat.setDecorFitsSystemWindows(activity.window, false)
            activity.window.statusBarColor = colorScheme.background.toArgb()
            activity.window.navigationBarColor = colorScheme.background.toArgb()
        }
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        content = content
    )
}

object MissionControlTypography {
    val monospace = androidx.compose.ui.text.font.FontFamily.Monospace
}

object Tokens {
    val screenPadding = 16.dp
    val cardPadding = 16.dp
    val gapXs = 4.dp
    val gapSm = 8.dp
    val gapMd = 12.dp
    val gapLg = 16.dp
    val indicatorSize = 20.dp
}
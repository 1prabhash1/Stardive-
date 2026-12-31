package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

private fun buildColorScheme(palette: AppThemePalette): ColorScheme = darkColorScheme(
    primary = palette.horizonCyan,
    onPrimary = palette.obsidian,
    primaryContainer = palette.horizonCyanDim,
    onPrimaryContainer = palette.starlightWhite,
    secondary = palette.neonBlue,
    onSecondary = palette.starlightWhite,
    secondaryContainer = palette.surfaceElevated,
    onSecondaryContainer = palette.starlightWhite,
    tertiary = SignalEmerald,
    onTertiary = palette.obsidian,
    background = palette.obsidian,
    onBackground = palette.starlightWhite,
    surface = palette.deepSpace,
    onSurface = palette.starlightWhite,
    surfaceVariant = palette.surfaceSlate,
    onSurfaceVariant = palette.starlightMuted,
    surfaceContainerLowest = palette.obsidian,
    surfaceContainerLow = palette.deepSpace,
    surfaceContainer = palette.surfaceSlate,
    surfaceContainerHigh = palette.surfaceElevated,
    surfaceContainerHighest = palette.surfaceHighest,
    outline = palette.borderSubtle,
    outlineVariant = palette.borderSubtle.copy(alpha = 0.55f),
    error = SignalCrimson,
    onError = palette.starlightWhite,
    errorContainer = SignalCrimsonContainer,
    onErrorContainer = SignalCrimson,
)

private val StardiveShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun StardiveTheme(
    content: @Composable () -> Unit,
) {
    val palette = AppThemeStore.palette
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            window?.decorView?.setBackgroundColor(palette.obsidian.toArgb())
        }
    }
    MaterialTheme(
        colorScheme = buildColorScheme(palette),
        typography = StardiveTypography,
        shapes = StardiveShapes,
        content = content,
    )
}

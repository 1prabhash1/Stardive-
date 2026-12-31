package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AppThemeId
import com.example.ui.theme.AppThemeStore
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.Obsidian
import kotlin.math.cos
import kotlin.math.sin

/**
 * Displays the Stardive app logo dynamically hue-shifted to match the active [AppThemeId].
 * Pure black pixels in the logo stay pure black under the luminance-preserving rotation matrix.
 */
@Composable
fun ThemedAppLogo(
    modifier: Modifier = Modifier,
    themeId: AppThemeId = AppThemeStore.currentThemeId,
    cornerRadius: Dp = 10.dp,
    borderWidth: Dp = 1.dp,
    contentDescription: String? = "Stardive logo",
) {
    val colorFilter = remember(themeId) { colorFilterForTheme(themeId) }
    val shape = RoundedCornerShape(cornerRadius)
    val borderColor = if (themeId == AppThemeStore.currentThemeId) {
        HorizonCyan.copy(alpha = 0.6f)
    } else {
        themeId.swatchSecondary.copy(alpha = 0.6f)
    }
    Image(
        painter = painterResource(id = R.drawable.stardive_icon_fg),
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        colorFilter = colorFilter,
        modifier = modifier
            .clip(shape)
            .background(Obsidian)
            .border(borderWidth, borderColor, shape),
    )
}

private fun colorFilterForTheme(themeId: AppThemeId): ColorFilter? {
    val (hueShiftDegrees, saturationBoost) = when (themeId) {
        AppThemeId.BLUE -> return null
        AppThemeId.ORANGE -> -175f to 1.25f
        AppThemeId.GREEN -> -65f to 1.15f
        AppThemeId.PURPLE -> 65f to 1.15f
        AppThemeId.RED -> 147f to 1.25f
        AppThemeId.TEAL -> -31f to 1.12f
        AppThemeId.GOLD -> -160f to 1.28f
    }
    val hueMatrix = hueRotateMatrix(hueShiftDegrees)
    val satMatrix = ColorMatrix().apply { setToSaturation(saturationBoost) }
    satMatrix.timesAssign(hueMatrix)
    return ColorFilter.colorMatrix(satMatrix)
}

/**
 * Standard W3C luminance-preserving RGB hue rotation matrix.
 * Rotates chromatic hues while keeping neutral black/gray/white luminance intact.
 */
private fun hueRotateMatrix(degrees: Float): ColorMatrix {
    val rad = Math.toRadians(degrees.toDouble())
    val cosA = cos(rad).toFloat()
    val sinA = sin(rad).toFloat()
    return ColorMatrix(
        floatArrayOf(
            0.213f + cosA * 0.787f - sinA * 0.213f,
            0.715f - cosA * 0.715f - sinA * 0.715f,
            0.072f - cosA * 0.072f + sinA * 0.928f,
            0f,
            0f,

            0.213f - cosA * 0.213f + sinA * 0.143f,
            0.715f + cosA * 0.285f + sinA * 0.140f,
            0.072f - cosA * 0.072f - sinA * 0.283f,
            0f,
            0f,

            0.213f - cosA * 0.213f - sinA * 0.787f,
            0.715f - cosA * 0.715f + sinA * 0.715f,
            0.072f + cosA * 0.928f + sinA * 0.072f,
            0f,
            0f,

            0f,
            0f,
            0f,
            1f,
            0f,
        ),
    )
}

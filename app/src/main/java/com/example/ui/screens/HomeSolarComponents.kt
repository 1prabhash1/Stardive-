package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.SpaceGroteskFontFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Local Solar Cosmos color tokens scoped strictly to the Home screen so the rest
 * of the app preserves its original midnight navy glassmorphism theme.
 */
internal object SolarPalette {
    val VoidBlack = Color(0xFF030201)
    val DeepCosmos = Color(0xFF0B0502)
    val CardSurface = Color(0xE0140A04)
    val CardSurfaceElevated = Color(0xF01C0E06)
    val CardBorder = Color(0x666E3610)
    val CardBorderActive = Color(0xCCFF8811)
    val SolarOrange = Color(0xFFFF7A00)
    val AmberGlow = Color(0xFFFFA524)
    val AmberBright = Color(0xFFFFCA68)
    val DeepEmber = Color(0xFF471C04)
    val CrimsonStop = Color(0xFFFF3B30)
    val ReadyGreen = Color(0xFF34D399)
    val WarningAmber = Color(0xFFFFB020)
    val TextWhite = Color(0xFFFFFFFF)
    val TextWarmMuted = Color(0xFFC4B3A2)
    val TextDim = Color(0xFF8C7A6B)
}

/**
 * Warm obsidian glass card used exclusively on the Solar Home screen.
 */
@Composable
internal fun SolarGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    accent: Color = SolarPalette.SolarOrange,
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val borderColor = if (highlighted) accent.copy(alpha = 0.85f) else SolarPalette.CardBorder
    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            if (highlighted) accent.copy(alpha = 0.14f) else SolarPalette.CardSurfaceElevated,
            SolarPalette.CardSurface,
        ),
    )
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && onClick != null && enabled) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "solar_card_scale",
    )

    Column(
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .background(bgBrush, shape)
            .border(width = if (highlighted) 1.3.dp else 1.dp, color = borderColor, shape = shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        enabled = enabled,
                        interactionSource = interactionSource,
                        indication = androidx.compose.material3.ripple(color = accent.copy(alpha = 0.22f)),
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            ),
        content = content,
    )
}

/**
 * Interactive 2x2 bento control tile with warm solar amber icon badge.
 */
@Composable
internal fun SolarBentoActionTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = SolarPalette.SolarOrange,
    highlighted: Boolean = false,
    badgeDot: Color? = null,
    testTag: String? = null,
) {
    SolarGlassCard(
        cornerRadius = 18.dp,
        accent = accent,
        highlighted = highlighted,
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 74.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 74.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Box(contentAlignment = Alignment.TopEnd) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(21.dp),
                    )
                }
                if (badgeDot != null) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(badgeDot)
                            .border(1.2.dp, SolarPalette.VoidBlack, CircleShape),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = SolarPalette.TextWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = SolarPalette.TextWarmMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Compact circular mini Stardive orbital mascot avatar for the top-left header.
 */
@Composable
internal fun StardiveMascotAvatar(
    selectedAgentId: String? = null,
    selectedColor: HomeAgentColor = HomeAgentColor.AUTO,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(44.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(Color.Black),
    ) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(id = com.example.R.drawable.stardive_icon_fg),
            contentDescription = "Stardive logo",
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * Animated Stardive orbital robot mascot floating above a luminous amber planetary horizon.
 */
@Composable
internal fun StardiveSolarHero(
    isListening: Boolean,
    audioLevel: Float,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "solar_hero_anim")
    val bobOffset by infinite.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot_bob",
    )
    val twinkle by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "star_twinkle",
    )
    val orbitPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbit_spark",
    )
    val smoothedLevel by animateFloatAsState(
        targetValue = if (isListening) audioLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(100),
        label = "hero_audio_level",
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(275.dp),
    ) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val botCy = h * 0.43f + bobOffset.dp.toPx()

        // 1. Warm solar nebula halo behind mascot
        val glowScale = 1f + smoothedLevel * 0.25f + (if (isListening) 0.1f else 0f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    SolarPalette.SolarOrange.copy(alpha = if (isListening) 0.42f else 0.28f),
                    SolarPalette.DeepEmber.copy(alpha = 0.16f),
                    Color.Transparent,
                ),
                center = Offset(cx, botCy + 14.dp.toPx()),
                radius = w * 0.48f * glowScale,
            ),
            radius = w * 0.48f * glowScale,
            center = Offset(cx, botCy + 14.dp.toPx()),
        )

        // 2. Subtle outer cosmic orbit ellipse
        rotate(degrees = -18f, pivot = Offset(cx, botCy)) {
            drawOval(
                color = SolarPalette.SolarOrange.copy(alpha = 0.22f),
                topLeft = Offset(cx - w * 0.46f, botCy - h * 0.34f),
                size = Size(w * 0.92f, h * 0.68f),
                style = Stroke(width = 1.dp.toPx()),
            )
            // Moving spark dot orbiting along ellipse
            val angle = orbitPhase * 2f * PI.toFloat()
            val sx = cx + (w * 0.46f) * cos(angle)
            val sy = botCy + (h * 0.34f) * sin(angle)
            drawCircle(
                color = SolarPalette.AmberBright.copy(alpha = 0.9f),
                radius = 2.6.dp.toPx(),
                center = Offset(sx, sy),
            )
        }

        // 3. Twinkling 4-point diamond stars
        drawFourPointStar(Offset(w * 0.18f, h * 0.14f), 9.dp.toPx(), SolarPalette.SolarOrange.copy(alpha = 0.85f * twinkle))
        drawFourPointStar(Offset(w * 0.84f, h * 0.47f), 11.dp.toPx(), SolarPalette.AmberGlow.copy(alpha = 0.9f * (1.25f - twinkle * 0.55f).coerceIn(0.3f, 1f)))
        drawFourPointStar(Offset(w * 0.08f, h * 0.26f), 4.5.dp.toPx(), SolarPalette.AmberGlow.copy(alpha = 0.6f))
        drawFourPointStar(Offset(w * 0.72f, h * 0.10f), 4.dp.toPx(), SolarPalette.AmberBright.copy(alpha = 0.5f * twinkle))
        // Fine stardust specks
        listOf(
            Offset(w * 0.28f, h * 0.08f),
            Offset(w * 0.61f, h * 0.06f),
            Offset(w * 0.88f, h * 0.21f),
            Offset(w * 0.14f, h * 0.52f),
            Offset(w * 0.91f, h * 0.60f),
        ).forEachIndexed { idx, pt ->
            drawCircle(
                color = SolarPalette.AmberGlow.copy(alpha = if (idx % 2 == 0) 0.45f * twinkle else 0.35f),
                radius = 1.4.dp.toPx(),
                center = pt,
            )
        }

        // 4. Mascot rear planetary ring (behind head)
        val ringW = 224.dp.toPx()
        val ringH = 68.dp.toPx()
        rotate(degrees = -20f, pivot = Offset(cx, botCy + 8.dp.toPx())) {
            drawArc(
                brush = Brush.horizontalGradient(
                    listOf(
                        SolarPalette.SolarOrange.copy(alpha = 0.65f),
                        SolarPalette.AmberGlow.copy(alpha = 0.92f),
                        SolarPalette.SolarOrange.copy(alpha = 0.65f),
                    ),
                ),
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(cx - ringW / 2f, botCy + 8.dp.toPx() - ringH / 2f),
                size = Size(ringW, ringH),
                style = Stroke(width = 11.dp.toPx(), cap = StrokeCap.Round),
            )
        }

        // 5. Torso base emerging from behind planet horizon
        val torsoW = 92.dp.toPx()
        val torsoH = 56.dp.toPx()
        drawOval(
            color = Color(0xFF0A0502),
            topLeft = Offset(cx - torsoW / 2f, botCy + 42.dp.toPx()),
            size = Size(torsoW, torsoH),
        )
        drawArc(
            brush = Brush.linearGradient(
                listOf(SolarPalette.SolarOrange, SolarPalette.DeepEmber, SolarPalette.AmberGlow),
            ),
            startAngle = 185f,
            sweepAngle = 170f,
            useCenter = false,
            topLeft = Offset(cx - torsoW / 2f, botCy + 42.dp.toPx()),
            size = Size(torsoW, torsoH),
            style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
        )

        // 6. Headphone ear pods
        val headR = 54.dp.toPx()
        rotate(degrees = -8f, pivot = Offset(cx, botCy)) {
            drawOval(
                brush = Brush.linearGradient(listOf(SolarPalette.AmberBright, SolarPalette.SolarOrange)),
                topLeft = Offset(cx - headR - 14.dp.toPx(), botCy - 14.dp.toPx()),
                size = Size(24.dp.toPx(), 34.dp.toPx()),
            )
            drawOval(
                color = Color(0xFF1A0A03),
                topLeft = Offset(cx - headR - 9.dp.toPx(), botCy - 9.dp.toPx()),
                size = Size(13.dp.toPx(), 24.dp.toPx()),
            )
            drawOval(
                brush = Brush.linearGradient(listOf(SolarPalette.SolarOrange, SolarPalette.DeepEmber)),
                topLeft = Offset(cx + headR - 10.dp.toPx(), botCy - 14.dp.toPx()),
                size = Size(22.dp.toPx(), 32.dp.toPx()),
            )

            // 7. Helmet shell
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF281205), Color(0xFF0A0401)),
                    center = Offset(cx - 14.dp.toPx(), botCy - 18.dp.toPx()),
                    radius = headR * 1.4f,
                ),
                radius = headR,
                center = Offset(cx, botCy),
            )
            // Outer glowing amber helmet rim
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        SolarPalette.AmberBright,
                        SolarPalette.SolarOrange,
                        SolarPalette.DeepEmber,
                        SolarPalette.SolarOrange,
                    ),
                    start = Offset(cx - headR, botCy - headR),
                    end = Offset(cx + headR, botCy + headR),
                ),
                radius = headR,
                center = Offset(cx, botCy),
                style = Stroke(width = 7.dp.toPx()),
            )
            // Crown highlight band
            drawArc(
                color = SolarPalette.AmberGlow.copy(alpha = 0.85f),
                startAngle = 215f,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(cx - headR * 0.78f, botCy - headR * 0.86f),
                size = Size(headR * 1.56f, headR * 0.85f),
                style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
            )

            // 8. Dark glass face visor with glowing amber border
            val visorW = 76.dp.toPx()
            val visorH = 44.dp.toPx()
            val visorLeft = cx - visorW / 2f
            val visorTop = botCy - 10.dp.toPx()
            drawRoundRect(
                color = SolarPalette.VoidBlack,
                topLeft = Offset(visorLeft, visorTop),
                size = Size(visorW, visorH),
                cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
            )
            drawRoundRect(
                brush = Brush.linearGradient(
                    listOf(SolarPalette.AmberGlow, SolarPalette.SolarOrange, SolarPalette.DeepEmber),
                ),
                topLeft = Offset(visorLeft, visorTop),
                size = Size(visorW, visorH),
                cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                style = Stroke(width = 3.2.dp.toPx()),
            )

            // 9. Expressive glowing pill eyes (react to listening state!)
            val eyeH = 17.dp.toPx() + (smoothedLevel * 5.dp.toPx())
            val eyeW = 10.5.dp.toPx()
            val eyeColor = Brush.verticalGradient(
                listOf(SolarPalette.AmberBright, SolarPalette.SolarOrange),
            )
            drawRoundRect(
                brush = eyeColor,
                topLeft = Offset(cx - 21.dp.toPx(), visorTop + (visorH - eyeH) / 2f),
                size = Size(eyeW, eyeH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
            drawRoundRect(
                brush = eyeColor,
                topLeft = Offset(cx + 10.5.dp.toPx(), visorTop + (visorH - eyeH) / 2f),
                size = Size(eyeW, eyeH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
        }

        // 10. Mascot front planetary ring (sweeps across torso)
        rotate(degrees = -20f, pivot = Offset(cx, botCy + 8.dp.toPx())) {
            drawArc(
                brush = Brush.horizontalGradient(
                    listOf(
                        SolarPalette.SolarOrange,
                        SolarPalette.AmberBright,
                        SolarPalette.AmberGlow,
                        SolarPalette.SolarOrange,
                    ),
                ),
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(cx - ringW / 2f, botCy + 8.dp.toPx() - ringH / 2f),
                size = Size(ringW, ringH),
                style = Stroke(width = 11.5.dp.toPx(), cap = StrokeCap.Round),
            )
        }

        // 11. Curved glowing planetary horizon below the mascot
        val planetRadius = w * 0.92f
        val planetCenter = Offset(cx, h * 0.68f + planetRadius)
        // Intense atmospheric horizon glow bloom
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    SolarPalette.SolarOrange.copy(alpha = 0.72f),
                    Color(0xFF9E3B00).copy(alpha = 0.35f),
                    Color.Transparent,
                ),
                center = Offset(cx, h * 0.67f),
                radius = w * 0.56f,
            ),
            radius = w * 0.56f,
            center = Offset(cx, h * 0.67f),
        )
        // Dark planet sphere body
        drawCircle(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF2B1406),
                    Color(0xFF0A0401),
                    SolarPalette.VoidBlack,
                ),
                startY = h * 0.66f,
                endY = h,
            ),
            radius = planetRadius,
            center = planetCenter,
        )
        // Crisp bright solar rim highlight along horizon curve
        drawCircle(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    SolarPalette.SolarOrange.copy(alpha = 0.85f),
                    SolarPalette.AmberBright,
                    SolarPalette.SolarOrange.copy(alpha = 0.85f),
                    Color.Transparent,
                ),
            ),
            radius = planetRadius,
            center = planetCenter,
            style = Stroke(width = 3.2.dp.toPx()),
        )
        // Subtle inner fade to obsidian at bottom so text reads cleanly
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, SolarPalette.VoidBlack.copy(alpha = 0.88f), SolarPalette.VoidBlack),
                startY = h * 0.78f,
                endY = h,
            ),
            topLeft = Offset(0f, h * 0.78f),
            size = Size(w, h * 0.22f),
        )
    }
}

private fun DrawScope.drawFourPointStar(center: Offset, radius: Float, color: Color) {
    val inner = radius * 0.24f
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        quadraticTo(center.x + inner * 0.5f, center.y - inner * 0.5f, center.x + radius, center.y)
        quadraticTo(center.x + inner * 0.5f, center.y + inner * 0.5f, center.x, center.y + radius)
        quadraticTo(center.x - inner * 0.5f, center.y + inner * 0.5f, center.x - radius, center.y)
        quadraticTo(center.x - inner * 0.5f, center.y - inner * 0.5f, center.x, center.y - radius)
        close()
    }
    drawPath(path = path, color = color)
}

/**
 * Signature luminous "Tap to Talk" capsule with concentric amber sonic ripple rings
 * that pulse dynamically while speaking.
 */
@Composable
internal fun SolarTapToTalkButton(
    label: String,
    activeSession: Boolean,
    isStopping: Boolean,
    audioLevel: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent by animateColorAsState(
        targetValue = if (activeSession) SolarPalette.CrimsonStop else SolarPalette.SolarOrange,
        animationSpec = tween(260),
        label = "solar_cta_accent",
    )
    val accentLight by animateColorAsState(
        targetValue = if (activeSession) Color(0xFFFF7A70) else SolarPalette.AmberBright,
        animationSpec = tween(260),
        label = "solar_cta_accent_light",
    )
    val infinite = rememberInfiniteTransition(label = "cta_waves")
    val wavePulse by infinite.animateFloat(
        initialValue = 0.0f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (activeSession) 1100 else 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "cta_wave_pulse",
    )
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !isStopping) 0.965f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "solar_cta_scale",
    )
    val boostedWave = if (activeSession) (wavePulse * 0.6f + audioLevel.coerceIn(0f, 1f) * 0.4f) else wavePulse

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .height(92.dp)
            .scale(scale),
    ) {
        // Concentric outer glowing sound-wave capsule rings
        Canvas(modifier = Modifier.fillMaxSize()) {
            val padH = 26.dp.toPx()
            val padV = 15.dp.toPx()
            val coreW = size.width - padH * 2f
            val coreH = size.height - padV * 2f
            // 3 radiating rings
            for (ringIdx in 1..3) {
                val expand = (ringIdx * 7.dp.toPx()) + (boostedWave * 4.dp.toPx())
                val alpha = (0.34f - ringIdx * 0.09f) * (0.75f + 0.35f * boostedWave)
                val r = (coreH + expand * 1.4f) / 2f
                drawRoundRect(
                    color = accent.copy(alpha = alpha.coerceIn(0.05f, 0.45f)),
                    topLeft = Offset(padH - expand, padV - expand * 0.65f),
                    size = Size(coreW + expand * 2f, coreH + expand * 1.3f),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 1.6.dp.toPx()),
                )
            }
            // Soft inner bottom glow under the capsule
            drawRoundRect(
                color = accent.copy(alpha = 0.24f),
                topLeft = Offset(padH - 2.dp.toPx(), padV - 2.dp.toPx()),
                size = Size(coreW + 4.dp.toPx(), coreH + 4.dp.toPx()),
                cornerRadius = CornerRadius((coreH + 4.dp.toPx()) / 2f, (coreH + 4.dp.toPx()) / 2f),
                style = Stroke(width = 7.dp.toPx()),
            )
        }

        // Main luminous dark capsule button
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 26.dp)
                .height(62.dp)
                .clip(CircleShape)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            SolarPalette.DeepEmber.copy(alpha = 0.65f),
                            SolarPalette.VoidBlack.copy(alpha = 0.96f),
                            SolarPalette.DeepEmber.copy(alpha = 0.45f),
                        ),
                    ),
                )
                .border(
                    width = 2.dp,
                    brush = Brush.horizontalGradient(listOf(accentLight, accent, accentLight.copy(alpha = 0.85f))),
                    shape = CircleShape,
                )
                .clickable(
                    enabled = !isStopping,
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(color = accent.copy(alpha = 0.35f)),
                    onClick = onClick,
                )
                .padding(horizontal = 10.dp)
                .testTag("talk_button"),
        ) {
            // Left circular glowing mic / stop badge
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.85f), SolarPalette.DeepEmber),
                        ),
                    )
                    .border(1.2.dp, accentLight, CircleShape),
            ) {
                Icon(
                    imageVector = if (activeSession) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(23.dp),
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 44.dp),
            ) {
                Text(
                    text = label,
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    color = SolarPalette.TextWhite,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun solarTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = SolarPalette.TextWhite,
    unfocusedTextColor = SolarPalette.TextWhite,
    disabledTextColor = SolarPalette.TextDim,
    focusedContainerColor = SolarPalette.CardSurfaceElevated,
    unfocusedContainerColor = SolarPalette.CardSurface,
    disabledContainerColor = SolarPalette.CardSurface.copy(alpha = 0.5f),
    focusedBorderColor = SolarPalette.SolarOrange,
    unfocusedBorderColor = SolarPalette.CardBorder,
    cursorColor = SolarPalette.AmberGlow,
    focusedPlaceholderColor = SolarPalette.TextDim,
    unfocusedPlaceholderColor = SolarPalette.TextDim,
)

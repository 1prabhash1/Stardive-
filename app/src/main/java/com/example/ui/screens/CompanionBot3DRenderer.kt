package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val ArmorWhiteLight = Color(0xFFF8FAFE)
private val ArmorWhiteMid = Color(0xFFDCE3EE)
private val ArmorWhiteShadow = Color(0xFF8B99AE)
private val ArmorSlateLight = Color(0xFF3E4A5E)
private val ArmorSlateDark = Color(0xFF171D28)
private val ArmorSlateDeep = Color(0xFF0C1018)
private val VisorObsidian = Color(0xFF05080E)
private val StudioRimLight = Color(0xFFEAF2FF)

private data class CompanionRigTargets(
    val headYaw: Float,       // -1f (left) to +1f (right)
    val headTiltDeg: Float,   // Z rotation of head
    val headPitch: Float,     // -1f (up) to +1f (down)
    val torsoLeanDeg: Float,
    // Left arm/hand normalized to unit scale around torso center
    val leftShoulderAngle: Float,
    val leftElbowBend: Float,
    val leftHandOpen: Float,
    // Right arm/hand
    val rightShoulderAngle: Float,
    val rightElbowBend: Float,
    val rightHandOpen: Float,
    // Feature FX weights
    val earPulseWeight: Float,
    val scanHudWeight: Float,
    val computerPanelWeight: Float,
    val waveformWeight: Float,
    val smileWeight: Float,
    val alertBrowWeight: Float,
)

private fun targetsForMood(mood: HomeAgentMood): CompanionRigTargets = when (mood) {
    HomeAgentMood.IDLE -> CompanionRigTargets(
        headYaw = 0f,
        headTiltDeg = 0f,
        headPitch = 0f,
        torsoLeanDeg = 0f,
        leftShoulderAngle = 20f,
        leftElbowBend = 14f,
        leftHandOpen = 0.25f,
        rightShoulderAngle = 20f,
        rightElbowBend = 14f,
        rightHandOpen = 0.25f,
        earPulseWeight = 0.1f,
        scanHudWeight = 0f,
        computerPanelWeight = 0f,
        waveformWeight = 0f,
        smileWeight = 0f,
        alertBrowWeight = 0f,
    )
    HomeAgentMood.LISTENING -> CompanionRigTargets(
        headYaw = -0.18f,
        headTiltDeg = -9f,
        headPitch = -0.12f,
        torsoLeanDeg = -2.5f,
        leftShoulderAngle = 24f,
        leftElbowBend = 18f,
        leftHandOpen = 0.2f,
        // Right hand raised near temple / ear-ring
        rightShoulderAngle = 112f,
        rightElbowBend = 118f,
        rightHandOpen = 0.5f,
        earPulseWeight = 1.0f,
        scanHudWeight = 0f,
        computerPanelWeight = 0f,
        waveformWeight = 0.15f,
        smileWeight = 0f,
        alertBrowWeight = 0f,
    )
    HomeAgentMood.THINKING -> CompanionRigTargets(
        headYaw = 0.22f,
        headTiltDeg = 6.5f,
        headPitch = -0.18f,
        torsoLeanDeg = 2f,
        // Left arm braced comfortably across waist
        leftShoulderAngle = 36f,
        leftElbowBend = 76f,
        leftHandOpen = 0.15f,
        // Right hand tucked under chin (chin-tap)
        rightShoulderAngle = 72f,
        rightElbowBend = 128f,
        rightHandOpen = 0.08f,
        earPulseWeight = 0.2f,
        scanHudWeight = 1.0f,
        computerPanelWeight = 0f,
        waveformWeight = 0f,
        smileWeight = 0f,
        alertBrowWeight = 0.45f,
    )
    HomeAgentMood.COMPUTER_TASKS -> CompanionRigTargets(
        headYaw = -0.45f,
        headTiltDeg = -5f,
        headPitch = 0.22f,
        torsoLeanDeg = -5f,
        // Both hands forward typing/gesturing on holographic panel
        leftShoulderAngle = 68f,
        leftElbowBend = 82f,
        leftHandOpen = 0.72f,
        rightShoulderAngle = 76f,
        rightElbowBend = 74f,
        rightHandOpen = 0.72f,
        earPulseWeight = 0.25f,
        scanHudWeight = 0.55f,
        computerPanelWeight = 1.0f,
        waveformWeight = 0f,
        smileWeight = 0f,
        alertBrowWeight = 0f,
    )
    HomeAgentMood.SPEAKING -> CompanionRigTargets(
        headYaw = 0.08f,
        headTiltDeg = 2.5f,
        headPitch = -0.06f,
        torsoLeanDeg = 0f,
        // Expressive open-palm hand emphasis
        leftShoulderAngle = 62f,
        leftElbowBend = 68f,
        leftHandOpen = 1.0f,
        rightShoulderAngle = 66f,
        rightElbowBend = 64f,
        rightHandOpen = 1.0f,
        earPulseWeight = 0.45f,
        scanHudWeight = 0f,
        computerPanelWeight = 0f,
        waveformWeight = 1.0f,
        smileWeight = 0f,
        alertBrowWeight = 0f,
    )
    HomeAgentMood.SUCCESS -> CompanionRigTargets(
        headYaw = 0f,
        headTiltDeg = -2f,
        headPitch = -0.22f,
        torsoLeanDeg = 0f,
        // Both arms raised triumphantly
        leftShoulderAngle = 148f,
        leftElbowBend = 28f,
        leftHandOpen = 0.95f,
        rightShoulderAngle = 148f,
        rightElbowBend = 28f,
        rightHandOpen = 0.95f,
        earPulseWeight = 0.65f,
        scanHudWeight = 0f,
        computerPanelWeight = 0f,
        waveformWeight = 0f,
        smileWeight = 1.0f,
        alertBrowWeight = 0f,
    )
    HomeAgentMood.ALERT_RETRY -> CompanionRigTargets(
        headYaw = 0f,
        headTiltDeg = 3f,
        headPitch = 0.08f,
        torsoLeanDeg = 0f,
        leftShoulderAngle = 32f,
        leftElbowBend = 40f,
        leftHandOpen = 0.4f,
        rightShoulderAngle = 92f,
        rightElbowBend = 76f,
        rightHandOpen = 0.9f,
        earPulseWeight = 0.75f,
        scanHudWeight = 0.35f,
        computerPanelWeight = 0f,
        waveformWeight = 0f,
        smileWeight = 0f,
        alertBrowWeight = 1.0f,
    )
}

/**
 * Pure Jetpack Compose 3D-shaded articulated companion robot rendered on #000000 with studio rim lighting.
 * Keeps identical geometry across all states and smoothly interpolates pose, visor glyphs,
 * holographic UI, mechanical hands, and emissive accent color with zero camera shake and no text labels.
 */
@Composable
internal fun CompanionBot3DCanvas(
    mood: HomeAgentMood,
    emissiveTargetColor: Color,
    isActive: Boolean,
    audioLevel: Float,
    modifier: Modifier = Modifier,
) {
    val target = remember(mood) { targetsForMood(mood) }
    val poseAnimSpec = tween<Float>(durationMillis = 480, easing = FastOutSlowInEasing)

    val emissiveColor by animateColorAsState(
        targetValue = emissiveTargetColor,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "bot_emissive_color",
    )

    // Smoothly interpolated rig parameters
    val headYaw by animateFloatAsState(target.headYaw, poseAnimSpec, label = "rig_head_yaw")
    val headTiltDeg by animateFloatAsState(target.headTiltDeg, poseAnimSpec, label = "rig_head_tilt")
    val headPitch by animateFloatAsState(target.headPitch, poseAnimSpec, label = "rig_head_pitch")
    val torsoLeanDeg by animateFloatAsState(target.torsoLeanDeg, poseAnimSpec, label = "rig_torso_lean")

    val leftShoulder by animateFloatAsState(target.leftShoulderAngle, poseAnimSpec, label = "rig_l_shoulder")
    val leftElbow by animateFloatAsState(target.leftElbowBend, poseAnimSpec, label = "rig_l_elbow")
    val leftOpen by animateFloatAsState(target.leftHandOpen, poseAnimSpec, label = "rig_l_open")

    val rightShoulder by animateFloatAsState(target.rightShoulderAngle, poseAnimSpec, label = "rig_r_shoulder")
    val rightElbow by animateFloatAsState(target.rightElbowBend, poseAnimSpec, label = "rig_r_elbow")
    val rightOpen by animateFloatAsState(target.rightHandOpen, poseAnimSpec, label = "rig_r_open")

    val earPulseWeight by animateFloatAsState(target.earPulseWeight, poseAnimSpec, label = "fx_ear_pulse")
    val scanHudWeight by animateFloatAsState(target.scanHudWeight, poseAnimSpec, label = "fx_scan_hud")
    val panelWeight by animateFloatAsState(target.computerPanelWeight, poseAnimSpec, label = "fx_panel")
    val waveWeight by animateFloatAsState(target.waveformWeight, poseAnimSpec, label = "fx_wave")
    val smileWeight by animateFloatAsState(target.smileWeight, poseAnimSpec, label = "fx_smile")
    val alertWeight by animateFloatAsState(target.alertBrowWeight, poseAnimSpec, label = "fx_alert")

    // Brief celebratory burst ring pulse when entering SUCCESS
    val burstProgress = remember { Animatable(1f) }
    LaunchedEffect(mood) {
        if (mood == HomeAgentMood.SUCCESS) {
            burstProgress.snapTo(0f)
            burstProgress.animateTo(1f, animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing))
        } else {
            burstProgress.snapTo(1f)
        }
    }

    // Continuous smooth ambient motion (bobbing, breathing glow, typing oscillation, waveform)
    val infinite = rememberInfiniteTransition(label = "bot_ambient_loop")
    val loopRad by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "bot_loop_rad",
    )
    val pulse01 by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bot_pulse_01",
    )
    val fastCycle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 720, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "bot_fast_cycle",
    )

    val blinkProgress = rememberNaturalBlinkProgress(enabled = isActive)
    val ambientHappy by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bot_ambient_happy",
    )
    // Only emerge gently into slight happy during calm/idle beats
    val slightHappyTarget = if (mood == HomeAgentMood.IDLE && isActive) {
        ((ambientHappy - 0.35f) / 0.65f).coerceIn(0f, 1f)
    } else {
        0f
    }
    val slightHappyWeight by animateFloatAsState(
        targetValue = slightHappyTarget,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "bot_slight_happy_weight",
    )

    val smoothedAudio by animateFloatAsState(
        targetValue = audioLevel.coerceIn(0f, 1f),
        animationSpec = tween(90),
        label = "bot_audio_smooth",
    )

    Canvas(modifier = modifier) {
        val s = size.minDimension
        val cx = size.width / 2f
        val hoverAmp = if (isActive) s * 0.018f else 0f
        val hoverBob = sin(loopRad) * hoverAmp
        val cy = size.height * 0.50f + hoverBob
        val breathGlow = 0.72f + 0.28f * pulse01

        // 0. Subtle ambient studio rim light behind silhouette on pure black #000000
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    emissiveColor.copy(alpha = 0.16f * breathGlow),
                    emissiveColor.copy(alpha = 0.05f),
                    Color.Transparent,
                ),
                center = Offset(cx, cy - s * 0.03f),
                radius = s * 0.44f,
            ),
            radius = s * 0.44f,
            center = Offset(cx, cy - s * 0.03f),
        )

        // 1. Bottom magnetic hover ring & upward levitation cone
        val ringY = cy + s * 0.34f - hoverBob * 0.45f
        val ringRx = s * (0.21f + 0.012f * pulse01)
        val ringRy = s * 0.052f

        // Soft levitation plasma column under thruster
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(
                    emissiveColor.copy(alpha = 0.34f * breathGlow),
                    emissiveColor.copy(alpha = 0.10f),
                    Color.Transparent,
                ),
                center = Offset(cx, ringY),
                radius = ringRx * 1.45f,
            ),
            topLeft = Offset(cx - ringRx * 1.45f, ringY - ringRy * 2.2f),
            size = Size(ringRx * 2.9f, ringRy * 4.4f),
        )
        // Outer magnetic ring + bright core ring
        drawOval(
            color = emissiveColor.copy(alpha = 0.38f * breathGlow),
            topLeft = Offset(cx - ringRx * 1.18f, ringY - ringRy * 1.18f),
            size = Size(ringRx * 2.36f, ringRy * 2.36f),
            style = Stroke(width = s * 0.008f),
        )
        drawOval(
            brush = Brush.horizontalGradient(
                listOf(
                    emissiveColor.copy(alpha = 0.35f),
                    Color.White.copy(alpha = 0.92f),
                    emissiveColor,
                    Color.White.copy(alpha = 0.92f),
                    emissiveColor.copy(alpha = 0.35f),
                ),
            ),
            topLeft = Offset(cx - ringRx, ringY - ringRy),
            size = Size(ringRx * 2f, ringRy * 2f),
            style = Stroke(width = s * 0.016f),
        )

        // Optional celebratory burst ring pulse (Success)
        if (burstProgress.value < 0.99f) {
            val p = burstProgress.value
            val burstR = s * (0.14f + p * 0.36f)
            val burstAlpha = (1f - p).coerceIn(0f, 1f) * 0.85f
            drawCircle(
                color = emissiveColor.copy(alpha = burstAlpha),
                radius = burstR,
                center = Offset(cx, cy),
                style = Stroke(width = s * (0.020f * (1f - p * 0.7f))),
            )
            drawOval(
                color = Color.White.copy(alpha = burstAlpha * 0.7f),
                topLeft = Offset(cx - ringRx * (1f + p * 1.3f), ringY - ringRy * (1f + p * 1.3f)),
                size = Size(ringRx * 2f * (1f + p * 1.3f), ringRy * 2f * (1f + p * 1.3f)),
                style = Stroke(width = s * 0.010f),
            )
        }

        // 2. Torso + Glowing Circular Chest Core + Neck
        val torsoCenterY = cy + s * 0.11f
        rotate(degrees = torsoLeanDeg, pivot = Offset(cx, torsoCenterY)) {
            val torsoW = s * 0.27f
            val torsoH = s * 0.24f
            val torsoTop = torsoCenterY - torsoH * 0.48f

            // Lower slate magnetic thruster cone
            val thrusterW = torsoW * 0.56f
            val thrusterH = s * 0.075f
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(ArmorSlateLight, ArmorSlateDark, ArmorSlateDeep),
                    startY = torsoTop + torsoH * 0.74f,
                    endY = torsoTop + torsoH + thrusterH * 0.65f,
                ),
                topLeft = Offset(cx - thrusterW / 2f, torsoTop + torsoH * 0.74f),
                size = Size(thrusterW, thrusterH),
                cornerRadius = CornerRadius(thrusterW * 0.38f, thrusterW * 0.38f),
            )

            // Armored torso silhouette (glossy white upper shell + slate lower chassis + crisp rim)
            val torsoPath = Path().apply {
                moveTo(cx - torsoW * 0.48f, torsoTop + torsoH * 0.12f)
                quadraticTo(cx, torsoTop - torsoH * 0.06f, cx + torsoW * 0.48f, torsoTop + torsoH * 0.12f)
                cubicTo(
                    cx + torsoW * 0.54f, torsoTop + torsoH * 0.48f,
                    cx + torsoW * 0.38f, torsoTop + torsoH * 0.92f,
                    cx + torsoW * 0.24f, torsoTop + torsoH,
                )
                lineTo(cx - torsoW * 0.24f, torsoTop + torsoH)
                cubicTo(
                    cx - torsoW * 0.38f, torsoTop + torsoH * 0.92f,
                    cx - torsoW * 0.54f, torsoTop + torsoH * 0.48f,
                    cx - torsoW * 0.48f, torsoTop + torsoH * 0.12f,
                )
                close()
            }
            // Slate base layer
            drawPath(
                path = torsoPath,
                brush = Brush.linearGradient(
                    colors = listOf(ArmorSlateLight, ArmorSlateDark, ArmorSlateDeep),
                    start = Offset(cx - torsoW * 0.5f, torsoTop),
                    end = Offset(cx + torsoW * 0.5f, torsoTop + torsoH),
                ),
            )
            // Glossy white chest armor plate overlay
            val chestPlate = Path().apply {
                moveTo(cx - torsoW * 0.43f, torsoTop + torsoH * 0.14f)
                quadraticTo(cx, torsoTop - torsoH * 0.02f, cx + torsoW * 0.43f, torsoTop + torsoH * 0.14f)
                cubicTo(
                    cx + torsoW * 0.45f, torsoTop + torsoH * 0.46f,
                    cx + torsoW * 0.31f, torsoTop + torsoH * 0.72f,
                    cx, torsoTop + torsoH * 0.76f,
                )
                cubicTo(
                    cx - torsoW * 0.31f, torsoTop + torsoH * 0.72f,
                    cx - torsoW * 0.45f, torsoTop + torsoH * 0.46f,
                    cx - torsoW * 0.43f, torsoTop + torsoH * 0.14f,
                )
                close()
            }
            drawPath(
                path = chestPlate,
                brush = Brush.radialGradient(
                    colors = listOf(ArmorWhiteLight, ArmorWhiteMid, ArmorWhiteShadow),
                    center = Offset(cx - torsoW * 0.18f, torsoTop + torsoH * 0.22f),
                    radius = torsoW * 0.72f,
                ),
            )
            // Crisp studio rim highlight on torso top-left edge
            drawPath(
                path = torsoPath,
                brush = Brush.linearGradient(
                    listOf(StudioRimLight.copy(alpha = 0.85f), Color.Transparent, emissiveColor.copy(alpha = 0.35f)),
                    start = Offset(cx - torsoW * 0.5f, torsoTop),
                    end = Offset(cx + torsoW * 0.5f, torsoTop + torsoH),
                ),
                style = Stroke(width = s * 0.008f),
            )

            // Glowing circular chest reactor core
            val coreCenter = Offset(cx, torsoTop + torsoH * 0.44f)
            val coreR = s * 0.046f
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(emissiveColor.copy(alpha = 0.55f * breathGlow), Color.Transparent),
                    center = coreCenter,
                    radius = coreR * 2.2f,
                ),
                radius = coreR * 2.2f,
                center = coreCenter,
            )
            drawCircle(color = ArmorSlateDark, radius = coreR * 1.15f, center = coreCenter)
            drawCircle(
                color = emissiveColor.copy(alpha = 0.9f),
                radius = coreR * 1.05f,
                center = coreCenter,
                style = Stroke(width = s * 0.009f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color.White, emissiveColor, emissiveColor.copy(alpha = 0.35f)),
                    center = coreCenter,
                    radius = coreR * 0.85f,
                ),
                radius = coreR * (0.66f + 0.12f * pulse01),
                center = coreCenter,
            )

            // Articulated slate neck column
            drawRoundRect(
                brush = Brush.horizontalGradient(listOf(ArmorSlateDark, ArmorSlateLight, ArmorSlateDark)),
                topLeft = Offset(cx - s * 0.042f, torsoTop - s * 0.052f),
                size = Size(s * 0.084f, s * 0.072f),
                cornerRadius = CornerRadius(s * 0.02f, s * 0.02f),
            )

            // 3. Head + Studio Dome + Ear Rings + Curved Visor + Expressions
            val headCy = cy - s * 0.145f + headPitch * s * 0.025f
            val headCx = cx + headYaw * s * 0.018f
            rotate(degrees = headTiltDeg, pivot = Offset(headCx, headCy)) {
                val headW = s * 0.34f
                val headH = s * 0.26f
                val headLeft = headCx - headW / 2f
                val headTop = headCy - headH / 2f

                // Left & Right articulated ear-pods + glowing ear rings (pulse during Listening)
                listOf(-1f, 1f).forEach { side ->
                    val earX = headCx + side * (headW * 0.50f)
                    val earW = s * 0.042f
                    val earH = s * 0.115f
                    drawRoundRect(
                        brush = Brush.verticalGradient(listOf(ArmorSlateLight, ArmorSlateDark, ArmorSlateDeep)),
                        topLeft = Offset(earX - earW / 2f, headCy - earH / 2f),
                        size = Size(earW, earH),
                        cornerRadius = CornerRadius(earW * 0.5f, earW * 0.5f),
                    )
                    // Glowing ear-ring accent band
                    drawRoundRect(
                        color = emissiveColor.copy(alpha = 0.72f + 0.28f * earPulseWeight * pulse01),
                        topLeft = Offset(earX - earW * 0.26f, headCy - earH * 0.34f),
                        size = Size(earW * 0.52f, earH * 0.68f),
                        cornerRadius = CornerRadius(earW * 0.26f, earW * 0.26f),
                    )
                    // Expanding concentric acoustic ear-ring waves when listening
                    if (earPulseWeight > 0.08f) {
                        for (waveIdx in 0..1) {
                            val t = ((loopRad / (2f * PI.toFloat())) + waveIdx * 0.5f) % 1f
                            val waveRadius = s * (0.045f + t * 0.055f)
                            val arcAlpha = (1f - t) * earPulseWeight * 0.75f
                            drawArc(
                                color = emissiveColor.copy(alpha = arcAlpha),
                                startAngle = if (side < 0) 130f else -50f,
                                sweepAngle = 100f,
                                useCenter = false,
                                topLeft = Offset(earX - waveRadius, headCy - waveRadius),
                                size = Size(waveRadius * 2f, waveRadius * 2f),
                                style = Stroke(width = s * 0.008f, cap = StrokeCap.Round),
                            )
                        }
                    }
                }

                // Outer slate bezel of helmet
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(ArmorSlateLight, ArmorSlateDark, ArmorSlateDeep),
                        start = Offset(headLeft, headTop),
                        end = Offset(headLeft + headW, headTop + headH),
                    ),
                    topLeft = Offset(headLeft, headTop),
                    size = Size(headW, headH),
                    cornerRadius = CornerRadius(s * 0.11f, s * 0.11f),
                )
                // Main glossy white armor dome
                val inset = s * 0.012f
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = listOf(ArmorWhiteLight, ArmorWhiteMid, ArmorWhiteShadow),
                        center = Offset(headCx - headW * 0.22f, headTop + headH * 0.20f),
                        radius = headW * 0.86f,
                    ),
                    topLeft = Offset(headLeft + inset, headTop + inset),
                    size = Size(headW - inset * 2f, headH - inset * 2f),
                    cornerRadius = CornerRadius(s * 0.10f, s * 0.10f),
                )
                // Crisp studio top-left rim highlight
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(StudioRimLight.copy(alpha = 0.92f), Color.Transparent, emissiveColor.copy(alpha = 0.35f)),
                        start = Offset(headLeft, headTop),
                        end = Offset(headLeft + headW, headTop + headH),
                    ),
                    topLeft = Offset(headLeft, headTop),
                    size = Size(headW, headH),
                    cornerRadius = CornerRadius(s * 0.11f, s * 0.11f),
                    style = Stroke(width = s * 0.009f),
                )

                // Dark obsidian glass visor shifted slightly with headYaw for 3D depth
                val visorW = headW * 0.78f
                val visorH = headH * 0.62f
                val visorLeft = headCx - visorW / 2f + headYaw * s * 0.022f
                val visorTop = headCy - visorH * 0.44f + headPitch * s * 0.014f
                drawRoundRect(
                    color = VisorObsidian,
                    topLeft = Offset(visorLeft, visorTop),
                    size = Size(visorW, visorH),
                    cornerRadius = CornerRadius(s * 0.068f, s * 0.068f),
                )
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(
                            ArmorSlateLight.copy(alpha = 0.9f),
                            emissiveColor.copy(alpha = 0.55f),
                            ArmorSlateDark,
                        ),
                    ),
                    topLeft = Offset(visorLeft, visorTop),
                    size = Size(visorW, visorH),
                    cornerRadius = CornerRadius(s * 0.068f, s * 0.068f),
                    style = Stroke(width = s * 0.008f),
                )

                // Visor specular curved reflection streak
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.22f), Color.Transparent),
                    ),
                    start = Offset(visorLeft + visorW * 0.14f, visorTop + visorH * 0.14f),
                    end = Offset(visorLeft + visorW * 0.68f, visorTop + visorH * 0.10f),
                    strokeWidth = s * 0.009f,
                    cap = StrokeCap.Round,
                )

                // Visor scan lines + HUD glyphs during THINKING / COMPUTER_TASKS
                if (scanHudWeight > 0.04f) {
                    val scanY = visorTop + ((loopRad / (2f * PI.toFloat())) * visorH)
                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(Color.Transparent, emissiveColor.copy(alpha = 0.72f * scanHudWeight), Color.Transparent),
                        ),
                        start = Offset(visorLeft + visorW * 0.08f, scanY),
                        end = Offset(visorLeft + visorW * 0.92f, scanY),
                        strokeWidth = s * 0.006f,
                    )
                    val hudAlpha = 0.55f * scanHudWeight
                    val bracketLen = s * 0.018f
                    val m = s * 0.016f
                    drawLine(emissiveColor.copy(alpha = hudAlpha), Offset(visorLeft + m, visorTop + m), Offset(visorLeft + m + bracketLen, visorTop + m), s * 0.005f)
                    drawLine(emissiveColor.copy(alpha = hudAlpha), Offset(visorLeft + m, visorTop + m), Offset(visorLeft + m, visorTop + m + bracketLen), s * 0.005f)
                    drawLine(emissiveColor.copy(alpha = hudAlpha), Offset(visorLeft + visorW - m, visorTop + m), Offset(visorLeft + visorW - m - bracketLen, visorTop + m), s * 0.005f)
                    drawLine(emissiveColor.copy(alpha = hudAlpha), Offset(visorLeft + visorW - m, visorTop + m), Offset(visorLeft + visorW - m, visorTop + m + bracketLen), s * 0.005f)
                    for (i in 0..3) {
                        val barW = visorW * (0.08f + 0.05f * sin(fastCycle + i))
                        drawLine(
                            color = emissiveColor.copy(alpha = hudAlpha * 0.8f),
                            start = Offset(visorLeft + visorW * 0.14f, visorTop + visorH * (0.72f + i * 0.055f)),
                            end = Offset(visorLeft + visorW * 0.14f + barW, visorTop + visorH * (0.72f + i * 0.055f)),
                            strokeWidth = s * 0.004f,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                // Visor Expressions: Waveform (Speaking) OR Arc-Smile / Time-evolving Slight Happy / Natural Blink
                val vCx = visorLeft + visorW / 2f + headYaw * s * 0.015f
                val vCy = visorTop + visorH * 0.50f
                if (waveWeight > 0.35f) {
                    val barCount = 9
                    val totalW = visorW * 0.68f
                    val step = totalW / (barCount - 1)
                    for (i in 0 until barCount) {
                        val distFromCenter = abs(i - barCount / 2) / (barCount / 2f)
                        val envelope = 1f - distFromCenter * 0.55f
                        val animWave = abs(sin(fastCycle * 1.4f + i * 0.72f))
                        val barH = s * (0.016f + (0.044f * animWave * (0.45f + smoothedAudio * 0.85f)) * envelope) * waveWeight
                        val bx = vCx - totalW / 2f + i * step
                        drawLine(
                            brush = Brush.verticalGradient(listOf(Color.White, emissiveColor)),
                            start = Offset(bx, vCy - barH),
                            end = Offset(bx, vCy + barH),
                            strokeWidth = s * 0.012f,
                            cap = StrokeCap.Round,
                        )
                    }
                } else {
                    val eyeSpacing = visorW * 0.24f
                    if (smileWeight > 0.45f) {
                        // Joyful happy upward arcs ^ ^ + bright smile arc + blink
                        val arcScaleY = (1f - blinkProgress * 0.82f).coerceAtLeast(0.15f)
                        listOf(-1f, 1f).forEach { side ->
                            val ex = vCx + side * eyeSpacing
                            val arcW = s * 0.046f
                            val arcH = s * 0.032f * arcScaleY
                            drawArc(
                                color = Color.White,
                                startAngle = 200f,
                                sweepAngle = 140f,
                                useCenter = false,
                                topLeft = Offset(ex - arcW / 2f, vCy - arcH * 0.9f),
                                size = Size(arcW, arcH.coerceAtLeast(2f)),
                                style = Stroke(width = s * 0.013f, cap = StrokeCap.Round),
                            )
                        }
                        val smW = s * 0.058f
                        val smH = s * 0.028f
                        drawArc(
                            color = emissiveColor,
                            startAngle = 20f,
                            sweepAngle = 140f,
                            useCenter = false,
                            topLeft = Offset(vCx - smW / 2f, vCy + s * 0.008f),
                            size = Size(smW, smH),
                            style = Stroke(width = s * 0.009f, cap = StrokeCap.Round),
                        )
                    } else {
                        val openFactor = (1f - blinkProgress * 0.90f).coerceAtLeast(0.10f)
                        val eyeW = s * 0.032f
                        val fullEyeH = s * (0.048f - 0.012f * alertWeight - 0.008f * slightHappyWeight)
                        val eyeH = fullEyeH * openFactor
                        listOf(-1f, 1f).forEach { side ->
                            val ex = vCx + side * eyeSpacing
                            val ey = vCy - slightHappyWeight * s * 0.006f
                            drawCircle(
                                brush = Brush.radialGradient(
                                    listOf(emissiveColor.copy(alpha = 0.55f), Color.Transparent),
                                    center = Offset(ex, ey),
                                    radius = s * 0.046f,
                                ),
                                radius = s * 0.046f,
                                center = Offset(ex, ey),
                            )
                            drawRoundRect(
                                brush = Brush.verticalGradient(listOf(Color.White, emissiveColor)),
                                topLeft = Offset(ex - eyeW / 2f, ey - eyeH / 2f),
                                size = Size(eyeW, eyeH),
                                cornerRadius = CornerRadius(eyeW * 0.5f, eyeW * 0.5f),
                            )
                            // Gentle upward lower-eyelid curve during time-varying slight happy phase
                            if (slightHappyWeight > 0.12f && blinkProgress < 0.5f) {
                                val cheekR = s * 0.020f
                                drawArc(
                                    color = Color.White.copy(alpha = 0.65f * slightHappyWeight),
                                    startAngle = 200f,
                                    sweepAngle = 140f,
                                    useCenter = false,
                                    topLeft = Offset(ex - cheekR, ey + eyeH * 0.12f),
                                    size = Size(cheekR * 2f, cheekR * 1.1f),
                                    style = Stroke(width = s * 0.0055f, cap = StrokeCap.Round),
                                )
                            }
                            if (alertWeight > 0.1f) {
                                val slope = if (alertBrowAngle(mood)) side * s * 0.008f else -side * s * 0.004f
                                drawLine(
                                    color = emissiveColor.copy(alpha = 0.92f * alertWeight),
                                    start = Offset(ex - eyeW * 0.72f, ey - eyeH * 0.72f - slope),
                                    end = Offset(ex + eyeW * 0.72f, ey - eyeH * 0.72f + slope),
                                    strokeWidth = s * 0.008f,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                        // Slight happy gentle mouth smile arc fading in/out with time during IDLE
                        if (slightHappyWeight > 0.06f) {
                            val smW = s * (0.036f + 0.012f * slightHappyWeight)
                            val smH = s * 0.018f * slightHappyWeight
                            drawArc(
                                color = emissiveColor.copy(alpha = 0.85f * slightHappyWeight),
                                startAngle = 20f,
                                sweepAngle = 140f,
                                useCenter = false,
                                topLeft = Offset(vCx - smW / 2f, vCy + s * 0.026f),
                                size = Size(smW, smH.coerceAtLeast(2f)),
                                style = Stroke(width = s * 0.0065f, cap = StrokeCap.Round),
                            )
                        }
                    }
                }
            }

            // 4. Articulated Mechanical Arms & Hands
            val typingJitterL = if (panelWeight > 0.2f) sin(fastCycle * 2.2f) * 9f * panelWeight else 0f
            val typingJitterR = if (panelWeight > 0.2f) cos(fastCycle * 2.2f) * 9f * panelWeight else 0f

            drawArticulatedArm(
                shoulderAnchor = Offset(cx - torsoW * 0.52f, torsoTop + torsoH * 0.24f),
                side = -1f,
                scaleUnit = s,
                shoulderRaiseDeg = leftShoulder + typingJitterL * 0.5f,
                elbowBendDeg = leftElbow + typingJitterL,
                openPalm = leftOpen,
                emissive = emissiveColor,
            )
            drawArticulatedArm(
                shoulderAnchor = Offset(cx + torsoW * 0.52f, torsoTop + torsoH * 0.24f),
                side = 1f,
                scaleUnit = s,
                shoulderRaiseDeg = rightShoulder + typingJitterR * 0.5f,
                elbowBendDeg = rightElbow + typingJitterR,
                openPalm = rightOpen,
                emissive = emissiveColor,
            )
        }

        // 5. Floating Holographic Desktop / Code Window + Data Trails (Doing Computer Tasks)
        if (panelWeight > 0.03f) {
            drawHolographicComputerWorkspace(
                center = Offset(cx - s * 0.22f, cy + s * 0.02f),
                scaleUnit = s,
                alphaWeight = panelWeight,
                cycleRad = fastCycle,
                emissive = emissiveColor,
            )
        }
    }
}

private fun alertBrowAngle(mood: HomeAgentMood): Boolean = mood == HomeAgentMood.ALERT_RETRY

private fun DrawScope.drawArticulatedArm(
    shoulderAnchor: Offset,
    side: Float, // -1f = left, +1f = right
    scaleUnit: Float,
    shoulderRaiseDeg: Float,
    elbowBendDeg: Float,
    openPalm: Float,
    emissive: Color,
) {
    val s = scaleUnit
    val upperLen = s * 0.115f
    val foreLen = s * 0.105f

    // Shoulder base angle: straight down is +90 deg; raising outward lifts angle toward upper hemisphere
    val downAngleRad = PI.toFloat() / 2f
    val shoulderRad = downAngleRad + side * (-shoulderRaiseDeg * PI.toFloat() / 180f)
    val elbowPos = Offset(
        shoulderAnchor.x + cos(shoulderRad) * upperLen,
        shoulderAnchor.y + sin(shoulderRad) * upperLen,
    )

    // Elbow bends inward (up toward visor/chest/panel)
    val foreRad = shoulderRad + side * (-elbowBendDeg * PI.toFloat() / 180f)
    val wristPos = Offset(
        elbowPos.x + cos(foreRad) * foreLen,
        elbowPos.y + sin(foreRad) * foreLen,
    )

    // 1. Shoulder mechanical joint ball
    drawCircle(
        brush = Brush.radialGradient(listOf(ArmorSlateLight, ArmorSlateDark)),
        radius = s * 0.028f,
        center = shoulderAnchor,
    )
    // Shoulder white pauldron cap
    drawCircle(
        brush = Brush.radialGradient(listOf(ArmorWhiteLight, ArmorWhiteShadow)),
        radius = s * 0.022f,
        center = shoulderAnchor + Offset(side * s * 0.004f, -s * 0.006f),
    )

    // 2. Upper-arm metallic slate strut
    drawLine(
        color = ArmorSlateDark,
        start = shoulderAnchor,
        end = elbowPos,
        strokeWidth = s * 0.026f,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = ArmorSlateLight,
        start = shoulderAnchor,
        end = elbowPos,
        strokeWidth = s * 0.012f,
        cap = StrokeCap.Round,
    )

    // 3. Elbow hinge joint with subtle emissive pinpoint
    drawCircle(color = ArmorSlateDark, radius = s * 0.020f, center = elbowPos)
    drawCircle(color = emissive.copy(alpha = 0.65f), radius = s * 0.006f, center = elbowPos)

    // 4. Glossy white armored forearm cuff
    drawLine(
        color = ArmorWhiteShadow,
        start = elbowPos,
        end = wristPos,
        strokeWidth = s * 0.030f,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = ArmorWhiteLight,
        start = elbowPos + Offset(-s * 0.002f, -s * 0.002f),
        end = wristPos + Offset(-s * 0.002f, -s * 0.002f),
        strokeWidth = s * 0.018f,
        cap = StrokeCap.Round,
    )

    // 5. Articulated Mechanical Hand (palm + thumb + 3 articulated fingers)
    val palmR = s * 0.024f
    val palmCenter = Offset(
        wristPos.x + cos(foreRad) * palmR * 0.85f,
        wristPos.y + sin(foreRad) * palmR * 0.85f,
    )
    // Wrist ring
    drawCircle(color = ArmorSlateDark, radius = s * 0.015f, center = wristPos)
    // Palm shell
    drawCircle(
        brush = Brush.radialGradient(listOf(ArmorWhiteLight, ArmorWhiteMid, ArmorSlateLight)),
        radius = palmR,
        center = palmCenter,
    )
    drawCircle(
        color = emissive.copy(alpha = 0.82f),
        radius = palmR * 0.36f,
        center = palmCenter,
    )

    // 3 fingers + thumb splayed cleanly by openPalm
    val spreadBase = 0.22f + openPalm * 0.42f
    val fingerLen = s * (0.024f + openPalm * 0.010f)
    for (fIdx in -1..1) {
        val fRad = foreRad + fIdx * spreadBase
        val fStart = Offset(
            palmCenter.x + cos(fRad) * palmR * 0.8f,
            palmCenter.y + sin(fRad) * palmR * 0.8f,
        )
        val fEnd = Offset(
            fStart.x + cos(fRad) * fingerLen,
            fStart.y + sin(fRad) * fingerLen,
        )
        drawLine(
            color = ArmorWhiteLight,
            start = fStart,
            end = fEnd,
            strokeWidth = s * 0.009f,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = emissive.copy(alpha = 0.7f),
            radius = s * 0.0035f,
            center = fEnd,
        )
    }
    // Thumb
    val thumbRad = foreRad - side * (0.72f + openPalm * 0.25f)
    val thumbStart = Offset(
        palmCenter.x + cos(thumbRad) * palmR * 0.7f,
        palmCenter.y + sin(thumbRad) * palmR * 0.7f,
    )
    val thumbEnd = Offset(
        thumbStart.x + cos(thumbRad) * fingerLen * 0.8f,
        thumbStart.y + sin(thumbRad) * fingerLen * 0.8f,
    )
    drawLine(
        color = ArmorWhiteMid,
        start = thumbStart,
        end = thumbEnd,
        strokeWidth = s * 0.009f,
        cap = StrokeCap.Round,
    )
}

/**
 * Floating holographic desktop / code window + secondary floating UI tile + rising data trails
 * shown smoothly when Stardive is actively performing computer tasks. Zero readable text labels.
 */
private fun DrawScope.drawHolographicComputerWorkspace(
    center: Offset,
    scaleUnit: Float,
    alphaWeight: Float,
    cycleRad: Float,
    emissive: Color,
) {
    val s = scaleUnit
    val panelW = s * 0.28f
    val panelH = s * 0.19f
    val left = center.x - panelW / 2f
    val top = center.y - panelH / 2f

    // Holographic backdrop aura
    drawRoundRect(
        color = emissive.copy(alpha = 0.12f * alphaWeight),
        topLeft = Offset(left - s * 0.01f, top - s * 0.01f),
        size = Size(panelW + s * 0.02f, panelH + s * 0.02f),
        cornerRadius = CornerRadius(s * 0.026f, s * 0.026f),
    )

    // Main translucent code/desktop window glass
    drawRoundRect(
        color = Color(0xFF0A0D18).copy(alpha = 0.84f * alphaWeight),
        topLeft = Offset(left, top),
        size = Size(panelW, panelH),
        cornerRadius = CornerRadius(s * 0.020f, s * 0.020f),
    )
    drawRoundRect(
        color = emissive.copy(alpha = 0.85f * alphaWeight),
        topLeft = Offset(left, top),
        size = Size(panelW, panelH),
        cornerRadius = CornerRadius(s * 0.020f, s * 0.020f),
        style = Stroke(width = s * 0.0055f),
    )

    // Window header chrome dots
    for (dotIdx in 0..2) {
        drawCircle(
            color = emissive.copy(alpha = 0.65f * alphaWeight),
            radius = s * 0.0045f,
            center = Offset(left + s * (0.022f + dotIdx * 0.016f), top + s * 0.020f),
        )
    }

    // Animated syntax-like holographic code bars (pure abstract geometry)
    val lineFractions = listOf(0.55f, 0.78f, 0.42f, 0.84f, 0.62f)
    lineFractions.forEachIndexed { idx, frac ->
        val ly = top + s * (0.048f + idx * 0.024f)
        val pulseShift = 0.85f + 0.15f * sin(cycleRad + idx * 0.9f)
        drawLine(
            color = (if (idx % 2 == 0) emissive else Color(0xFF66E0FF)).copy(alpha = 0.78f * alphaWeight),
            start = Offset(left + s * 0.024f, ly),
            end = Offset(left + s * 0.024f + (panelW * 0.76f * frac * pulseShift), ly),
            strokeWidth = s * 0.0065f,
            cap = StrokeCap.Round,
        )
    }

    // Secondary floating mini UI card angled right of the window
    val miniW = s * 0.12f
    val miniH = s * 0.085f
    val miniLeft = left + panelW + s * 0.018f
    val miniTop = top + panelH * 0.35f + sin(cycleRad) * s * 0.006f
    drawRoundRect(
        color = Color(0xFF0A0D18).copy(alpha = 0.78f * alphaWeight),
        topLeft = Offset(miniLeft, miniTop),
        size = Size(miniW, miniH),
        cornerRadius = CornerRadius(s * 0.014f, s * 0.014f),
    )
    drawRoundRect(
        color = Color(0xFF66E0FF).copy(alpha = 0.72f * alphaWeight),
        topLeft = Offset(miniLeft, miniTop),
        size = Size(miniW, miniH),
        cornerRadius = CornerRadius(s * 0.014f, s * 0.014f),
        style = Stroke(width = s * 0.0045f),
    )
    // Mini chart sparkline inside mini card
    val sparkPath = Path().apply {
        moveTo(miniLeft + miniW * 0.15f, miniTop + miniH * 0.7f)
        lineTo(miniLeft + miniW * 0.42f, miniTop + miniH * 0.4f)
        lineTo(miniLeft + miniW * 0.65f, miniTop + miniH * 0.58f)
        lineTo(miniLeft + miniW * 0.88f, miniTop + miniH * 0.24f)
    }
    drawPath(
        path = sparkPath,
        color = emissive.copy(alpha = 0.9f * alphaWeight),
        style = Stroke(width = s * 0.0045f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    // Subtle rising holographic data trails between fingertips & floating UI panel
    for (pIdx in 0..4) {
        val t = ((cycleRad / (2f * PI.toFloat())) + pIdx * 0.2f) % 1f
        val px = left + panelW * (0.20f + pIdx * 0.16f)
        val py = top + panelH + s * 0.03f - t * (panelH + s * 0.06f)
        val pAlpha = sin(t * PI.toFloat()) * alphaWeight * 0.85f
        drawCircle(
            color = emissive.copy(alpha = pAlpha),
            radius = s * 0.0055f,
            center = Offset(px, py),
        )
    }
}

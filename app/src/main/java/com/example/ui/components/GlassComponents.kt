package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.GlassFillBottom
import com.example.ui.theme.GlassFillTop
import com.example.ui.theme.GlassOverlayBar
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MutedSlate
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.Obsidian
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

/**
 * Standard minimum height for scrollable item rectangles, matching Settings' API Setup & Keys card.
 */
val ScrollableRectMinHeight: Dp = 68.dp

/**
 * Solar Cosmos obsidian background (#0B0502 -> #030201 -> #000000) shared across all pages.
 */
@Composable
fun NeonGlassBackground(
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") showTopAura: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to DeepSpace,
                    0.35f to Obsidian,
                    1.0f to Color.Black,
                ),
            ),
        content = content,
    )
}

/**
 * Reusable Solar obsidian glass surface matching SolarGlassCard (18.dp radius by default).
 */
fun Modifier.neonGlassSurface(
    cornerRadius: Dp = 18.dp,
    accent: Color = HorizonCyan,
    secondaryAccent: Color = NeonBlue,
    highlighted: Boolean = false,
    fillTop: Color = GlassFillTop,
    fillBottom: Color = GlassFillBottom,
    @Suppress("UNUSED_PARAMETER") glowEnabled: Boolean = false,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .drawWithCache {
            val radiusPx = cornerRadius.toPx()
            val cr = CornerRadius(radiusPx, radiusPx)
            val borderStrokeWidth = (if (highlighted) 1.5.dp else 1.dp).toPx()
            val bgBrush = Brush.linearGradient(
                colors = listOf(
                    accent.copy(alpha = if (highlighted) 0.18f else 0.09f),
                    fillTop,
                    fillBottom,
                ),
            )
            val borderBrush = if (highlighted) {
                Brush.linearGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.88f),
                        secondaryAccent.copy(alpha = 0.68f),
                        accent.copy(alpha = 0.62f),
                    ),
                )
            } else {
                Brush.linearGradient(
                    colors = listOf(
                        BorderSubtle,
                        BorderSubtle.copy(alpha = 0.85f),
                        BorderSubtle,
                    ),
                )
            }
            val inset = radiusPx * 0.55f
            val canDrawHighlight = size.width > inset * 2f
            val highlightBrush = if (canDrawHighlight) {
                Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = if (highlighted) 0.22f else 0.12f),
                        accent.copy(alpha = if (highlighted) 0.24f else 0.14f),
                        Color.Transparent,
                    ),
                    startX = inset,
                    endX = size.width - inset,
                )
            } else {
                null
            }
            val highlightY = 1.dp.toPx()

            onDrawWithContent {
                drawRoundRect(
                    brush = bgBrush,
                    cornerRadius = cr,
                )
                drawContent()
                if (highlightBrush != null) {
                    drawLine(
                        brush = highlightBrush,
                        start = Offset(inset, highlightY),
                        end = Offset(size.width - inset, highlightY),
                        strokeWidth = highlightY,
                    )
                }
                drawRoundRect(
                    brush = borderBrush,
                    cornerRadius = cr,
                    style = Stroke(width = borderStrokeWidth),
                )
            }
        }
}

/**
 * Interactive gradient glass card with optional click handling, spring press scale,
 * and crisp border highlight when selected (no outer glow).
 */
@Composable
fun NeonGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    accent: Color = HorizonCyan,
    secondaryAccent: Color = NeonBlue,
    highlighted: Boolean = false,
    fillTop: Color = GlassFillTop,
    fillBottom: Color = GlassFillBottom,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") glowEnabled: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (onClick == null) {
        Column(
            modifier = modifier.neonGlassSurface(
                cornerRadius = cornerRadius,
                accent = accent,
                secondaryAccent = secondaryAccent,
                highlighted = highlighted,
                fillTop = fillTop,
                fillBottom = fillBottom,
                glowEnabled = false,
            ),
            content = content,
        )
        return
    }

    val animatedAccent by animateColorAsState(
        targetValue = accent,
        animationSpec = tween(220),
        label = "glass_accent",
    )
    val animatedSecondary by animateColorAsState(
        targetValue = secondaryAccent,
        animationSpec = tween(220),
        label = "glass_secondary_accent",
    )
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
        label = "glass_press_scale",
    )
    val baseModifier = modifier
        .scale(scale)
        .neonGlassSurface(
            cornerRadius = cornerRadius,
            accent = animatedAccent,
            secondaryAccent = animatedSecondary,
            highlighted = highlighted,
            fillTop = fillTop,
            fillBottom = fillBottom,
            glowEnabled = false,
        )
        .clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = androidx.compose.material3.ripple(color = animatedAccent.copy(alpha = 0.3f)),
            onClick = onClick,
        )
    Column(modifier = baseModifier, content = content)
}

/**
 * Clean circular neon green checkmark badge (#00E879) without outer glow halo.
 */
@Composable
fun NeonSelectedCheckmark(
    modifier: Modifier = Modifier,
    accent: Color = SignalEmerald,
    contentDescription: String? = "Selected",
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.16f))
            .border(1.2.dp, accent, CircleShape),
    ) {
        Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = contentDescription,
            tint = accent,
            modifier = Modifier.size(16.dp),
        )
    }
}

/**
 * Clean animated pagination indicator dots (no outer glow halo) for the Settings engine slider.
 */
@Composable
fun NeonPaginationDots(
    pageCount: Int,
    currentPage: Int,
    modifier: Modifier = Modifier,
    activeColor: Color = HorizonCyan,
    onSelectPage: ((Int) -> Unit)? = null,
) {
    if (pageCount <= 1) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        repeat(pageCount) { index ->
            val selected = index == currentPage
            val width by animateDpAsState(
                targetValue = if (selected) 24.dp else 8.dp,
                animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMediumLow),
                label = "page_dot_width",
            )
            val color by animateColorAsState(
                targetValue = if (selected) activeColor else MutedSlate,
                animationSpec = tween(220),
                label = "page_dot_color",
            )
            val dotModifier = Modifier
                .then(
                    if (onSelectPage != null) {
                        Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { onSelectPage(index) }
                    } else {
                        Modifier
                    },
                )
                .width(width)
                .height(8.dp)
                .clip(CircleShape)
                .background(color)
            Box(modifier = dotModifier)
        }
    }
}

/**
 * Frosted glass top app bar with crisp hairline divider and 48dp glass back button.
 */
@Composable
fun NeonGlassTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = StarlightMuted,
    onBack: (() -> Unit)? = null,
    backTestTag: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(DeepSpace.copy(alpha = 0.85f))
            .statusBarsPadding(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .align(Alignment.CenterHorizontally)
                .heightIn(min = 60.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (onBack != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(GlassFillTop)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
                        .clickable(onClick = onBack)
                        .then(if (backTestTag != null) Modifier.testTag(backTestTag) else Modifier),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = NeonBlue,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
            } else {
                Spacer(Modifier.width(4.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                    color = StarlightWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                content = actions,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(BorderSubtle.copy(alpha = 0.55f)),
        )
    }
}

/**
 * Circular 48dp minimum interactive dark-blue glass icon button (no outer glow).
 */
@Composable
fun NeonGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = HorizonCyan,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.9f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "icon_btn_scale",
    )
    IconButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier
            .scale(scale)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        DeepSpace.copy(alpha = if (enabled) 0.85f else 0.45f),
                        Obsidian.copy(alpha = if (enabled) 0.90f else 0.45f),
                    ),
                ),
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        accent.copy(alpha = if (enabled) 0.55f else 0.24f),
                        NeonBlue.copy(alpha = if (enabled) 0.35f else 0.14f),
                    ),
                ),
                shape = CircleShape,
            ),
        content = content,
    )
}

/**
 * Pill-shaped futuristic primary button. Outer neon glow is strictly disabled by default
 * and enabled ONLY on the Talk/Stop button on the Home screen.
 */
@Composable
fun NeonPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    startColor: Color = HorizonCyan,
    endColor: Color = NeonBlue,
    contentColor: Color = startColor,
    shape: Shape = CircleShape,
    glowEnabled: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.965f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
        label = "primary_btn_scale",
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (glowEnabled && enabled) (if (pressed) 0.50f else 0.26f) else 0f,
        animationSpec = tween(180),
        label = "primary_btn_glow",
    )
    Box(
        modifier = modifier
            .scale(scale)
            .then(
                if (glowEnabled) {
                    Modifier.drawBehind {
                        if (glowAlpha > 0f) {
                            val cr = size.height / 2f
                            drawRoundRect(
                                color = startColor.copy(alpha = glowAlpha * 0.65f),
                                cornerRadius = CornerRadius(cr, cr),
                                style = Stroke(width = 9.dp.toPx()),
                            )
                            drawRoundRect(
                                color = endColor.copy(alpha = glowAlpha),
                                cornerRadius = CornerRadius(cr, cr),
                                style = Stroke(width = 4.dp.toPx()),
                            )
                        }
                    }
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(
                brush = if (enabled) {
                    Brush.horizontalGradient(
                        listOf(
                            startColor.copy(alpha = if (pressed) 0.28f else 0.16f),
                            DeepSpace.copy(alpha = 0.88f),
                            endColor.copy(alpha = if (pressed) 0.28f else 0.18f),
                        ),
                    )
                } else {
                    Brush.horizontalGradient(listOf(MutedSlate.copy(alpha = 0.45f), DeepSpace.copy(alpha = 0.65f)))
                },
                shape = shape,
            )
            .border(
                width = if (pressed && enabled) 1.5.dp else 1.2.dp,
                brush = Brush.horizontalGradient(
                    if (enabled) {
                        listOf(startColor.copy(alpha = 0.90f), endColor.copy(alpha = 0.78f))
                    } else {
                        listOf(MutedSlate.copy(alpha = 0.5f), MutedSlate.copy(alpha = 0.4f))
                    },
                ),
                shape = shape,
            ),
    ) {
        Button(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interactionSource,
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.Transparent,
                contentColor = contentColor,
                disabledContainerColor = Color.Transparent,
                disabledContentColor = StarlightMuted.copy(alpha = 0.55f),
            ),
            contentPadding = contentPadding,
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            content = content,
        )
    }
}

/**
 * Secondary pill-shaped transparent dark-blue glass button with cyan text (no outer glow).
 */
@Composable
fun NeonGlassOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = HorizonCyan,
    shape: Shape = CircleShape,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.965f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "outlined_btn_scale",
    )
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = shape,
        border = BorderStroke(
            width = if (pressed && enabled) 1.4.dp else 1.dp,
            brush = Brush.horizontalGradient(
                listOf(
                    accent.copy(alpha = if (enabled) (if (pressed) 0.90f else 0.62f) else 0.25f),
                    NeonBlue.copy(alpha = if (enabled) 0.52f else 0.18f),
                ),
            ),
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = DeepSpace.copy(alpha = if (pressed && enabled) 0.92f else 0.72f),
            contentColor = accent,
            disabledContentColor = StarlightMuted.copy(alpha = 0.5f),
        ),
        contentPadding = contentPadding,
        modifier = modifier
            .scale(scale)
            .heightIn(min = 48.dp),
        content = content,
    )
}

/**
 * Clean 2-option pill segmented toggle (tap-only by default; horizontal swipe disabled
 * so sliding is reserved exclusively for Engines in Settings).
 */
@Composable
fun NeonSegmentedToggle(
    selectedIndex: Int,
    firstLabel: String,
    secondLabel: String,
    firstAccent: Color = HorizonCyan,
    secondAccent: Color = AuroraIndigo,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    swipeEnabled: Boolean = false,
    firstIcon: (@Composable (Color) -> Unit)? = null,
    secondIcon: (@Composable (Color) -> Unit)? = null,
    firstTestTag: String? = null,
    secondTestTag: String? = null,
) {
    var dragAccum by remember { mutableFloatStateOf(0f) }
    val activeAccent by animateColorAsState(
        targetValue = if (selectedIndex == 0) firstAccent else secondAccent,
        animationSpec = tween(220),
        label = "seg_accent",
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .neonGlassSurface(
                cornerRadius = 999.dp,
                accent = activeAccent,
                secondaryAccent = NeonBlue,
                highlighted = false,
                glowEnabled = false,
            )
            .then(
                if (swipeEnabled) {
                    Modifier.pointerInput(selectedIndex) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragAccum = 0f },
                            onDragEnd = {
                                if (dragAccum > 36f && selectedIndex == 0) onSelect(1)
                                else if (dragAccum < -36f && selectedIndex == 1) onSelect(0)
                                dragAccum = 0f
                            },
                            onHorizontalDrag = { _, dragAmount ->
                                dragAccum += dragAmount
                            },
                        )
                    }
                } else {
                    Modifier
                },
            )
            .padding(4.dp),
    ) {
        val tabWidth = (maxWidth - 4.dp) / 2f
        val indicatorOffset by animateDpAsState(
            targetValue = if (selectedIndex == 0) 0.dp else tabWidth + 4.dp,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
            label = "seg_indicator",
        )

        // Clean pill selection indicator (no outer glow)
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(tabWidth)
                .height(48.dp)
                .clip(CircleShape)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            activeAccent.copy(alpha = 0.24f),
                            NeonBlue.copy(alpha = 0.14f),
                        ),
                    ),
                )
                .border(
                    width = 1.2.dp,
                    brush = Brush.linearGradient(
                        listOf(activeAccent.copy(alpha = 0.85f), activeAccent.copy(alpha = 0.40f)),
                    ),
                    shape = CircleShape,
                ),
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            SegmentTabItem(
                label = firstLabel,
                selected = selectedIndex == 0,
                accent = firstAccent,
                icon = firstIcon,
                onClick = { onSelect(0) },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .then(if (firstTestTag != null) Modifier.testTag(firstTestTag) else Modifier),
            )
            SegmentTabItem(
                label = secondLabel,
                selected = selectedIndex == 1,
                accent = secondAccent,
                icon = secondIcon,
                onClick = { onSelect(1) },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .then(if (secondTestTag != null) Modifier.testTag(secondTestTag) else Modifier),
            )
        }
    }
}

@Composable
private fun SegmentTabItem(
    label: String,
    selected: Boolean,
    accent: Color,
    icon: (@Composable (Color) -> Unit)?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor by animateColorAsState(
        targetValue = if (selected) StarlightWhite else StarlightMuted,
        animationSpec = tween(200),
        label = "seg_text_color",
    )
    val iconColor by animateColorAsState(
        targetValue = if (selected) accent else StarlightMuted,
        animationSpec = tween(200),
        label = "seg_icon_color",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
    ) {
        if (icon != null) {
            icon(iconColor)
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Uppercase monospaced technical section header with a clean dot indicator (no outer glow).
 */
@Composable
fun NeonSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    accent: Color = HorizonCyan,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.padding(start = 2.dp, bottom = 2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 3.dp, height = 13.dp)
                .clip(CircleShape)
                .background(accent),
        )
        Text(
            text = title.uppercase(),
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            letterSpacing = 1.2.sp,
            color = NeonBlue,
        )
    }
}

/**
 * Clean hairline divider for inside glass cards.
 */
@Composable
fun NeonGlassDivider(
    modifier: Modifier = Modifier,
) {
    HorizontalDivider(
        color = BorderSubtle.copy(alpha = 0.5f),
        thickness = 1.dp,
        modifier = modifier,
    )
}

/**
 * Pill badge for statuses, tags, and technical metadata.
 */
@Composable
fun NeonGlowBadge(
    text: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = accent.copy(alpha = 0.14f),
        shape = CircleShape,
        modifier = modifier.border(
            width = 1.dp,
            color = accent.copy(alpha = 0.55f),
            shape = CircleShape,
        ),
    ) {
        Text(
            text = text,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            letterSpacing = 0.4.sp,
            color = accent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/**
 * Consistent dark-navy glass color styling for OutlinedTextFields.
 */
@Composable
fun neonTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = StarlightWhite,
    unfocusedTextColor = StarlightWhite,
    disabledTextColor = StarlightMuted,
    focusedContainerColor = DeepSpace.copy(alpha = 0.85f),
    unfocusedContainerColor = Obsidian.copy(alpha = 0.72f),
    disabledContainerColor = DeepSpace.copy(alpha = 0.40f),
    focusedBorderColor = HorizonCyan,
    unfocusedBorderColor = BorderSubtle,
    cursorColor = HorizonCyan,
    focusedLabelColor = HorizonCyan,
    unfocusedLabelColor = StarlightMuted,
    focusedPlaceholderColor = StarlightMuted.copy(alpha = 0.68f),
    unfocusedPlaceholderColor = StarlightMuted.copy(alpha = 0.68f),
    focusedLeadingIconColor = HorizonCyan,
    unfocusedLeadingIconColor = StarlightMuted,
    focusedTrailingIconColor = HorizonCyan,
    unfocusedTrailingIconColor = StarlightMuted,
)

/**
 * Tactile animated sliding pill toggle with both tap-to-toggle and horizontal thumb-drag
 * slider gesture support, guaranteeing a >=48dp minimum touch target without outer glow.
 */
@Composable
fun StardiveSliderSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    checkedAccent: Color = SignalEmerald,
    uncheckedAccent: Color = StarlightMuted,
    contentDescription: String? = null,
) {
    val trackWidth = 54.dp
    val trackHeight = 30.dp
    val thumbSize = 22.dp
    val thumbPadding = 4.dp
    val maxOffset = trackWidth - thumbSize - (thumbPadding * 2)

    val thumbOffset by animateDpAsState(
        targetValue = if (checked) maxOffset else 0.dp,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMediumLow),
        label = "slider_switch_offset",
    )
    val trackFill by animateColorAsState(
        targetValue = when {
            !enabled -> DeepSpace.copy(alpha = 0.45f)
            checked -> checkedAccent.copy(alpha = 0.30f)
            else -> DeepSpace.copy(alpha = 0.85f)
        },
        animationSpec = tween(200),
        label = "slider_switch_track",
    )
    val trackBorder by animateColorAsState(
        targetValue = when {
            !enabled -> BorderSubtle.copy(alpha = 0.45f)
            checked -> checkedAccent.copy(alpha = 0.90f)
            else -> uncheckedAccent.copy(alpha = 0.42f)
        },
        animationSpec = tween(200),
        label = "slider_switch_border",
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            !enabled -> StarlightMuted.copy(alpha = 0.55f)
            checked -> checkedAccent
            else -> StarlightWhite.copy(alpha = 0.88f)
        },
        animationSpec = tween(200),
        label = "slider_switch_thumb",
    )

    var dragAccum by remember { mutableFloatStateOf(0f) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .semantics(mergeDescendants = true) {
                toggleableState = ToggleableState(checked)
                role = Role.Switch
                if (!contentDescription.isNullOrBlank()) {
                    this.contentDescription = contentDescription
                }
            }
            .then(
                if (enabled) {
                    Modifier
                        .clickable { onCheckedChange(!checked) }
                        .pointerInput(checked) {
                            detectHorizontalDragGestures(
                                onDragStart = { dragAccum = 0f },
                                onDragEnd = {
                                    if (dragAccum > 14f && !checked) {
                                        onCheckedChange(true)
                                    } else if (dragAccum < -14f && checked) {
                                        onCheckedChange(false)
                                    }
                                    dragAccum = 0f
                                },
                                onDragCancel = { dragAccum = 0f },
                                onHorizontalDrag = { _, delta -> dragAccum += delta },
                            )
                        }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 2.dp, vertical = 6.dp),
    ) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .size(width = trackWidth, height = trackHeight)
                .clip(CircleShape)
                .background(trackFill)
                .border(1.2.dp, trackBorder, CircleShape)
                .padding(thumbPadding),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(thumbColor),
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 3.dp, height = 9.dp)
                        .clip(CircleShape)
                        .background(
                            if (checked) Obsidian.copy(alpha = 0.65f) else DeepSpace.copy(alpha = 0.55f),
                        ),
                )
            }
        }
    }
}

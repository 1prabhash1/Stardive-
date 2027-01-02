package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.gaming.GamingModeState
import com.example.core.gaming.GestureType
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

/**
 * Compact Neon Glass HUD panel displayed only when Gaming Mode is active.
 * Keeps gameplay visibility clean while surfacing touch controller status,
 * quick multi-touch gesture actions, short confirmation mute toggle, and
 * an immediate Exit Gaming Mode control.
 */
@Composable
fun GamingModeCard(
    gamingState: GamingModeState,
    onToggleShortConfirmations: (Boolean) -> Unit,
    onQuickGesture: (GestureType) -> Unit,
    onExitGamingMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NeonGlassCard(
        cornerRadius = 22.dp,
        accent = if (gamingState.touchControllerReady) SignalEmerald else SignalAmber,
        highlighted = true,
        fillTop = DeepSpace.copy(alpha = 0.90f),
        fillBottom = DeepSpace.copy(alpha = 0.80f),
        modifier = modifier
            .fillMaxWidth()
            .testTag("gaming_mode_card"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            // Header: Gaming Mode ON badge + active game label + Exit button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(SignalEmerald.copy(alpha = 0.18f)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Gamepad,
                        contentDescription = "Gaming Mode active",
                        tint = SignalEmerald,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Gaming Mode ON",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = StarlightWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = gamingState.activeGameLabel.ifBlank { "Active game" },
                        style = MaterialTheme.typography.bodySmall,
                        color = HorizonCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                NeonGlassOutlinedButton(
                    onClick = onExitGamingMode,
                    accent = SignalCrimson,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("exit_gaming_mode_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Exit Gaming Mode",
                        tint = SignalCrimson,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Exit",
                        style = MaterialTheme.typography.labelLarge,
                        color = StarlightWhite,
                    )
                }
            }

            // Status pills row
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                MiniStatusBadge(
                    label = if (gamingState.voiceListening) "Voice Live" else "Voice Standby",
                    color = if (gamingState.voiceListening) SignalEmerald else StarlightMuted,
                )
                MiniStatusBadge(
                    label = if (gamingState.touchControllerReady) "Touch Ready" else "Enable Access",
                    color = if (gamingState.touchControllerReady) SignalEmerald else SignalAmber,
                )
                MiniStatusBadge(
                    label = if (gamingState.screenPerceptionReady) "Perception Ready" else "Perception Off",
                    color = if (gamingState.screenPerceptionReady) HorizonCyan else StarlightMuted,
                )
            }

            // Current task / last action / error
            val statusLine = when {
                gamingState.currentTask.isNotBlank() -> "Running: ${gamingState.currentTask}"
                gamingState.lastError != null -> gamingState.lastError
                gamingState.lastCompletedAction.isNotBlank() -> "Last: ${gamingState.lastCompletedAction}"
                else -> gamingState.touchControllerNote
            }
            val statusColor = when {
                gamingState.currentTask.isNotBlank() -> HorizonCyan
                gamingState.lastError != null -> SignalAmber
                gamingState.lastCompletedAction.isNotBlank() -> SignalEmerald
                else -> StarlightMuted
            }
            Text(
                text = statusLine,
                style = MaterialTheme.typography.bodySmall,
                color = statusColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("gaming_status_text"),
            )

            // Quick multi-touch gesture chips (>= 48.dp touch target)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                QuickGestureChip(
                    label = "Hold",
                    icon = Icons.Rounded.TouchApp,
                    contentDesc = "Long press center",
                    tag = "gaming_chip_long_press",
                    onClick = { onQuickGesture(GestureType.LONG_PRESS) },
                )
                QuickGestureChip(
                    label = "2× Tap",
                    icon = Icons.Rounded.TouchApp,
                    contentDesc = "Double tap center",
                    tag = "gaming_chip_double_tap",
                    onClick = { onQuickGesture(GestureType.DOUBLE_TAP) },
                )
                QuickGestureChip(
                    label = "Zoom +",
                    icon = Icons.Rounded.ZoomIn,
                    contentDesc = "Pinch zoom in",
                    tag = "gaming_chip_zoom_in",
                    onClick = { onQuickGesture(GestureType.PINCH_ZOOM_IN) },
                )
                QuickGestureChip(
                    label = "Zoom −",
                    icon = Icons.Rounded.ZoomOut,
                    contentDesc = "Pinch zoom out",
                    tag = "gaming_chip_zoom_out",
                    onClick = { onQuickGesture(GestureType.PINCH_ZOOM_OUT) },
                )
                QuickGestureChip(
                    label = "Shot",
                    icon = Icons.Rounded.Screenshot,
                    contentDesc = "Three-finger screenshot",
                    tag = "gaming_chip_screenshot",
                    onClick = { onQuickGesture(GestureType.THREE_FINGER_SCREENSHOT) },
                )
            }

            // Short voice confirmations toggle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Short voice confirmations",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StarlightWhite,
                    )
                    Text(
                        text = "Latency avg: ${gamingState.metrics.averageCommandToActionMs} ms · ${gamingState.metrics.verifiedGestures}/${gamingState.metrics.totalGestures} verified",
                        style = MaterialTheme.typography.labelSmall,
                        color = StarlightMuted,
                    )
                }
                Switch(
                    checked = gamingState.shortConfirmationsEnabled,
                    onCheckedChange = onToggleShortConfirmations,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = DeepSpace,
                        checkedTrackColor = HorizonCyan,
                        uncheckedThumbColor = StarlightMuted,
                        uncheckedTrackColor = DeepSpace,
                    ),
                    modifier = Modifier.testTag("gaming_confirmations_switch"),
                )
            }
        }
    }
}

@Composable
private fun MiniStatusBadge(
    label: String,
    color: Color,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.14f),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = StarlightWhite,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun QuickGestureChip(
    label: String,
    icon: ImageVector,
    contentDesc: String,
    tag: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = HorizonCyan.copy(alpha = 0.12f),
        modifier = Modifier
            .height(48.dp)
            .testTag(tag),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDesc,
                tint = HorizonCyan,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = StarlightWhite,
                maxLines = 1,
            )
        }
    }
}

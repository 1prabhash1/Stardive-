package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.Obsidian
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarGold
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

private enum class OemGuideTab(
    val wire: String,
    val label: String,
    val steps: List<String>,
    val note: String? = null,
) {
    PIXEL(
        wire = "pixel",
        label = "Pixel / Stock",
        steps = listOf(
            "Tap Open Accessibility Settings below.",
            "Scroll to Downloaded apps and select Stardive Voice Control.",
            "Turn on Use Stardive Voice Control, then tap Allow.",
        ),
    ),
    SAMSUNG(
        wire = "samsung",
        label = "Samsung One UI",
        steps = listOf(
            "Tap Open Accessibility Settings below.",
            "Select Installed apps -> Stardive Voice Control.",
            "Toggle it On and confirm Allow full control.",
            "Optional: Disable Sleep for Stardive in Battery settings so triggers stay active.",
        ),
    ),
    XIAOMI(
        wire = "xiaomi",
        label = "Xiaomi / HyperOS",
        steps = listOf(
            "If the toggle is greyed out with 'Restricted setting', tap Open App Info below.",
            "Tap the 3-dot menu (top-right) -> Allow restricted settings, and confirm with your PIN or fingerprint.",
            "Return and tap Open Accessibility Settings -> Downloaded apps -> Stardive Voice Control -> On.",
        ),
        note = "Android 13+ on MIUI / HyperOS requires 'Allow restricted settings' inside App Info first.",
    ),
    ONEPLUS_VIVO(
        wire = "oneplus_vivo",
        label = "OnePlus / Vivo",
        steps = listOf(
            "If restricted, tap Open App Info -> 3-dot menu -> Allow restricted settings.",
            "Tap Open Accessibility Settings -> Downloaded services -> Stardive Voice Control.",
            "Enable the main toggle and confirm the safety prompt.",
        ),
    ),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HintTourScreen(
    accessibilityConnected: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onOpenLiveCallTranslate: () -> Unit = {},
    onOpenOfflineModels: () -> Unit = {},
    onBack: () -> Unit,
) {
    var selectedOem by remember { mutableStateOf(OemGuideTab.XIAOMI) }

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = "Hint Tour",
                subtitle = "Quick visual guide to every Stardive feature",
                onBack = onBack,
                backTestTag = "hint_tour_back_btn",
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // 1. Accessibility Service OEM Setup
                item(key = "tour_accessibility") {
                    val statusAccent = if (accessibilityConnected) SignalEmerald else SignalAmber
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(title = "1 · ACCESSIBILITY SETUP", accent = statusAccent)
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = statusAccent,
                            highlighted = !accessibilityConnected,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("hint_tour_accessibility_card"),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(statusAccent.copy(alpha = 0.18f)),
                                    ) {
                                        Icon(
                                            imageVector = if (accessibilityConnected) Icons.Rounded.CheckCircle else Icons.Rounded.AccessibilityNew,
                                            contentDescription = null,
                                            tint = statusAccent,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Accessibility Service Setup",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = StarlightWhite,
                                        )
                                        Text(
                                            text = "Required so Stardive can read buttons, draw rings, or tap safely.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightMuted,
                                        )
                                    }
                                    NeonGlowBadge(
                                        text = if (accessibilityConnected) "Connected" else "Setup Needed",
                                        accent = statusAccent,
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                ) {
                                    OemGuideTab.entries.forEach { tab ->
                                        val isSelected = selectedOem == tab
                                        Surface(
                                            onClick = { selectedOem = tab },
                                            shape = RoundedCornerShape(999.dp),
                                            color = if (isSelected) HorizonCyan.copy(alpha = 0.22f) else DeepSpace.copy(alpha = 0.72f),
                                            border = BorderStroke(
                                                width = if (isSelected) 1.5.dp else 1.dp,
                                                color = if (isSelected) HorizonCyan else NeonBlue.copy(alpha = 0.35f),
                                            ),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("oem_tab_${tab.wire}"),
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            ) {
                                                Text(
                                                    text = tab.label,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSelected) HorizonCyan else StarlightMuted,
                                                )
                                            }
                                        }
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    selectedOem.steps.forEachIndexed { index, stepText ->
                                        Row(
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                                    .background(HorizonCyan.copy(alpha = 0.2f)),
                                            ) {
                                                Text(
                                                    text = "${index + 1}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = HorizonCyan,
                                                )
                                            }
                                            Text(
                                                text = stepText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = StarlightWhite,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                    selectedOem.note?.let { noteText ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(SignalAmber.copy(alpha = 0.12f))
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Info,
                                                contentDescription = null,
                                                tint = SignalAmber,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = noteText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SignalAmber,
                                            )
                                        }
                                    }
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Button(
                                        onClick = onOpenAccessibilitySettings,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (accessibilityConnected) HorizonCyan else SignalEmerald,
                                            contentColor = Obsidian,
                                        ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("hint_tour_open_accessibility_btn"),
                                    ) {
                                        Icon(Icons.Rounded.AccessibilityNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Open Accessibility Settings", fontWeight = FontWeight.Bold)
                                    }
                                    NeonGlassOutlinedButton(
                                        onClick = onOpenAppInfoSettings,
                                        accent = HorizonCyan,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("hint_tour_open_app_info_btn"),
                                    ) {
                                        Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Open App Info")
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Talk, Stop & Floating Pill
                item(key = "tour_talk_pill") {
                    TourFeatureCard(
                        icon = Icons.Rounded.GraphicEq,
                        accent = HorizonCyan,
                        badge = "Voice & Pill",
                        title = "Talk, Stop & Floating Pill",
                        summary = "Tap Talk on Home (or say your wake word) to control any app hands-free. While running, a slim floating pill stays on top of apps so you can pause, switch Act/Hint, or tap Stop anytime.",
                        highlights = listOf(
                            "Say commands naturally like 'Open WhatsApp and message Ravi' or 'Switch to Hint mode'.",
                            "Say 'Go to rest' or tap Stop to close microphone and screen capture immediately.",
                            "When a risk prompt appears, say 'OK' / 'Allow' or tap Allow on the floating card.",
                        ),
                        testTag = "hint_tour_talk_card",
                    )
                }

                // 3. Act vs Hint Mode
                item(key = "tour_act_hint") {
                    TourFeatureCard(
                        icon = Icons.Rounded.TouchApp,
                        accent = NeonBlue,
                        badge = "2 Modes",
                        title = "Act Mode vs Hint Mode",
                        summary = "Switch modes right on Home or inside the floating pill—even mid-conversation.",
                        highlights = listOf(
                            "Act Mode: Stardive taps, scrolls, types searches, and runs multi-step tasks autonomously with a visible pointer.",
                            "Hint Mode: Never touches the screen—draws glowing numbered rings labeled Click, Type, or Open so you tap safely.",
                        ),
                        testTag = "hint_tour_act_hint_card",
                    )
                }

                // 4. Offline Mode
                item(key = "tour_offline") {
                    TourFeatureCard(
                        icon = Icons.Rounded.CloudOff,
                        accent = SignalEmerald,
                        badge = "Private",
                        title = "100% On-Device Offline Mode",
                        summary = "Switch Settings to Offline for zero cloud calls. Download GGUF models from Hugging Face, Vosk speech input, Piper voices, and My Voice cloning directly inside the app.",
                        highlights = listOf(
                            "Protected screens in Online mode also automatically fall back to your downloaded offline model without uploading pixels.",
                            "You can say 'Switch app logo to Emerald' or 'Open Hint Tour' hands-free.",
                        ),
                        actionLabel = "Browse Offline Models",
                        onAction = onOpenOfflineModels,
                        testTag = "hint_tour_offline_card",
                    )
                }

                // 5. Live Call Translate
                item(key = "tour_live_call_translate") {
                    TourFeatureCard(
                        icon = Icons.Rounded.Call,
                        accent = AuroraIndigo,
                        badge = "9 Languages",
                        title = "Live Call Translate",
                        summary = "Put a regular phone call or WhatsApp call on speaker on a second phone. Stardive listens through your microphone, translates on-device into chat bubbles, and optionally speaks aloud.",
                        highlights = listOf(
                            "Zero call recording or network audio streaming—audio stays strictly in memory.",
                            "Tap Save anytime to store an encrypted transcript locally; Export lets you share text only when you choose.",
                        ),
                        actionLabel = "Open Live Call Translate",
                        onAction = onOpenLiveCallTranslate,
                        testTag = "hint_tour_call_translate_card",
                    )
                }

                // 6. Draw Shapes
                item(key = "tour_draw_shapes") {
                    TourFeatureCard(
                        icon = Icons.Rounded.Brush,
                        accent = StarGold,
                        badge = "Multi-Stroke",
                        title = "Draw Shapes & Canvas Strokes",
                        summary = "Ask Stardive to sketch shapes inside Paint/Notes apps or annotate on top of any screen.",
                        highlights = listOf(
                            "Supported shapes: house, sun, tree, smiley, heart, cloud, star, checkmark, cross, diamond, hexagon, arrows, circles, triangles & polygons.",
                            "Say 'Draw a house on canvas' in a drawing app for real finger strokes, or 'Circle this button in cyan' for overlay guides.",
                        ),
                        testTag = "hint_tour_draw_shapes_card",
                    )
                }
            }
        }
    }
}

@Composable
private fun TourFeatureCard(
    icon: ImageVector,
    accent: Color,
    badge: String,
    title: String,
    summary: String,
    highlights: List<String>,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    testTag: String,
) {
    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = accent,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(accent.copy(alpha = 0.18f)),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StarlightWhite,
                    modifier = Modifier.weight(1f),
                )
                NeonGlowBadge(text = badge, accent = accent)
            }
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                highlights.forEach { bullet ->
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RadioButtonChecked,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .size(12.dp),
                        )
                        Text(
                            text = bullet,
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightWhite,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            if (actionLabel != null && onAction != null) {
                NeonGlassOutlinedButton(
                    onClick = onAction,
                    accent = accent,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("${testTag}_action_btn"),
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(actionLabel)
                }
            }
        }
    }
}

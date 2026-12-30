package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CustomProviderConfig
import com.example.data.CustomProviderModelsResult
import com.example.data.CustomProviderTestResult
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonPrimaryButton
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.ScrollableRectMinHeight
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.components.neonTextFieldColors
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.Obsidian
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import kotlinx.coroutines.launch

@Composable
fun CustomProviderScreen(
    initialConfig: CustomProviderConfig,
    initiallyKeySaved: Boolean,
    readExistingKey: () -> String?,
    onTestConnection: suspend (CustomProviderConfig, String?) -> CustomProviderTestResult,
    onFetchModels: suspend (CustomProviderConfig, String?) -> CustomProviderModelsResult,
    onSaveAndActivate: (config: CustomProviderConfig, apiKeyUpdate: String?, activateEngine: Boolean) -> Unit,
    onRemoveKey: () -> Boolean,
    onBack: () -> Unit,
) {
    var providerName by remember(initialConfig) { mutableStateOf(initialConfig.providerName) }
    var baseUrl by remember(initialConfig) { mutableStateOf(initialConfig.baseUrl) }
    var modelId by remember(initialConfig) { mutableStateOf(initialConfig.modelId) }
    var apiKeyDraft by remember { mutableStateOf(readExistingKey().orEmpty()) }
    var keySaved by remember(initiallyKeySaved) { mutableStateOf(initiallyKeySaved) }
    var revealKey by remember { mutableStateOf(false) }

    var unrestrictedMode by remember(initialConfig) { mutableStateOf(initialConfig.unrestrictedMode) }
    var sendScreenshots by remember(initialConfig) { mutableStateOf(initialConfig.sendScreenshots) }
    var speakReplies by remember(initialConfig) { mutableStateOf(initialConfig.speakReplies) }
    var customHeadersJson by remember(initialConfig) { mutableStateOf(initialConfig.customHeadersJson) }
    var systemPromptOverride by remember(initialConfig) { mutableStateOf(initialConfig.systemPromptOverride) }
    var timeoutDraft by remember(initialConfig) { mutableStateOf(initialConfig.timeoutSeconds.toString()) }

    var showAdvanced by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var fetchingModels by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var discoveredModels by remember { mutableStateOf<List<String>>(emptyList()) }

    val scope = rememberCoroutineScope()

    fun currentConfig(): CustomProviderConfig = CustomProviderConfig(
        providerName = providerName.trim().ifBlank { "My Self-Hosted AI" },
        baseUrl = baseUrl.trim(),
        modelId = modelId.trim(),
        sendScreenshots = sendScreenshots,
        speakReplies = speakReplies,
        unrestrictedMode = unrestrictedMode,
        customHeadersJson = customHeadersJson.trim(),
        systemPromptOverride = systemPromptOverride.trim(),
        timeoutSeconds = timeoutDraft.toIntOrNull()?.coerceIn(10, 180) ?: 60,
    )

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding(),
        ) {
            NeonGlassTopBar(
                title = stringResource(R.string.custom_provider_title),
                subtitle = "OpenAI-compatible endpoint setup",
                onBack = onBack,
                backTestTag = "custom_provider_back_button",
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Quick presets
                item {
                    val quickPresets = remember {
                        listOf(
                            Triple("Ollama (Local)", "My Ollama", "http://10.0.2.2:11434/v1" to "qwen2.5-vl:7b"),
                            Triple("LM Studio / vLLM", "Self-Hosted vLLM", "http://localhost:8000/v1" to null),
                            Triple("Self-Hosted HTTPS", "Private AI Server", "https://your-ai-domain.com/v1" to null),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(title = "Quick Presets", accent = AuroraIndigo)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            quickPresets.forEach { (chipLabel, defaultName, urlAndModel) ->
                                GlassPillChip(chipLabel, selected = false) {
                                    providerName = defaultName
                                    if (baseUrl.isBlank()) baseUrl = urlAndModel.first
                                    val suggestedModel = urlAndModel.second
                                    if (suggestedModel != null && modelId.isBlank()) modelId = suggestedModel
                                }
                            }
                        }
                    }
                }

                // Connection details card
                item {
                    NeonGlassCard(
                        cornerRadius = 18.dp,
                        accent = HorizonCyan,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(18.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.custom_provider_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightMuted,
                            )

                            OutlinedTextField(
                                value = providerName,
                                onValueChange = { providerName = it },
                                label = { Text("Provider Name") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = neonTextFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("custom_provider_name_input"),
                            )

                            OutlinedTextField(
                                value = baseUrl,
                                onValueChange = {
                                    baseUrl = it
                                    statusBanner = null
                                },
                                label = { Text("OpenAI-Compatible Base URL") },
                                placeholder = { Text("https://ai.mydomain.com/v1 or http://10.0.2.2:11434/v1") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = neonTextFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("custom_provider_url_input"),
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                OutlinedTextField(
                                    value = modelId,
                                    onValueChange = {
                                        modelId = it
                                        statusBanner = null
                                    },
                                    label = { Text("Model ID") },
                                    placeholder = { Text("llama3.3:70b, qwen2.5-vl, etc.") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = neonTextFieldColors(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("custom_provider_model_input"),
                                )
                                NeonGlassOutlinedButton(
                                    enabled = !fetchingModels && baseUrl.isNotBlank(),
                                    accent = HorizonCyan,
                                    onClick = {
                                        fetchingModels = true
                                        statusBanner = null
                                        scope.launch {
                                            val res = onFetchModels(currentConfig(), apiKeyDraft)
                                            fetchingModels = false
                                            if (res.ok && res.models.isNotEmpty()) {
                                                discoveredModels = res.models
                                                if (modelId.isBlank()) modelId = res.models.first()
                                                statusBanner = true to "Loaded ${res.models.size} model(s) from server."
                                            } else {
                                                statusBanner = false to (res.error ?: "No models returned by server.")
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                                    modifier = Modifier
                                        .heightIn(min = 52.dp)
                                        .testTag("custom_provider_fetch_models_button"),
                                ) {
                                    if (fetchingModels) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = HorizonCyan,
                                        )
                                    } else {
                                        Icon(
                                            Icons.Rounded.Refresh,
                                            contentDescription = "Fetch models",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    Text("Fetch", fontWeight = FontWeight.SemiBold)
                                }
                            }

                            if (discoveredModels.isNotEmpty()) {
                                val orderedModels = remember(discoveredModels, modelId) {
                                    val trimmed = modelId.trim()
                                    val match = discoveredModels.firstOrNull { it == trimmed }
                                    if (match != null) listOf(match) + discoveredModels.filterNot { it == match } else discoveredModels
                                }
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    items(orderedModels, key = { it }) { id ->
                                        GlassPillChip(
                                            label = id,
                                            selected = modelId.trim() == id,
                                            onClick = { modelId = id },
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = apiKeyDraft,
                                onValueChange = {
                                    apiKeyDraft = it
                                    statusBanner = null
                                },
                                label = { Text("API Key (Optional for self-hosted servers)") },
                                singleLine = true,
                                visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    Row {
                                        if (keySaved || apiKeyDraft.isNotBlank()) {
                                            IconButton(onClick = {
                                                apiKeyDraft = ""
                                                if (keySaved && onRemoveKey()) keySaved = false
                                            }) {
                                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear key")
                                            }
                                        }
                                        IconButton(onClick = { revealKey = !revealKey }) {
                                            Icon(
                                                if (revealKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (revealKey) "Hide key" else "Show key",
                                            )
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(16.dp),
                                colors = neonTextFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("custom_provider_key_input"),
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = StarlightMuted,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "Optional key is encrypted in Android Keystore. HTTPS or localhost/.local hosts supported.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                )
                            }
                        }
                    }
                }

                // Autonomous execution toggles
                item {
                    NeonGlassCard(
                        cornerRadius = 18.dp,
                        accent = NeonBlue,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            ToggleOptionRow(
                                title = "Unrestricted Autonomous Mode",
                                subtitle = "Act on your behalf without confirmation blocks across forms, apps, drawing, settings, and tasks.",
                                checked = unrestrictedMode,
                                onCheckedChange = { unrestrictedMode = it },
                                checkedColor = SignalAmber,
                                testTag = "custom_provider_unrestricted_switch",
                            )
                            NeonGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            ToggleOptionRow(
                                title = "Send Screen Screenshots (Vision)",
                                subtitle = "Attach live screen images alongside UI element trees for vision-capable models.",
                                checked = sendScreenshots,
                                onCheckedChange = { sendScreenshots = it },
                                checkedColor = HorizonCyan,
                                testTag = "custom_provider_vision_switch",
                            )
                            NeonGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            ToggleOptionRow(
                                title = "Speak Replies Aloud (TTS)",
                                subtitle = "Use Android Text-to-Speech to read your custom AI's replies out loud.",
                                checked = speakReplies,
                                onCheckedChange = { speakReplies = it },
                                checkedColor = SignalEmerald,
                                testTag = "custom_provider_tts_switch",
                            )
                        }
                    }
                }

                // Expandable advanced settings
                item {
                    NeonGlassCard(
                        cornerRadius = 18.dp,
                        accent = AuroraIndigo,
                        highlighted = showAdvanced,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = ScrollableRectMinHeight)
                                    .clickable { showAdvanced = !showAdvanced }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.AutoFixHigh,
                                    contentDescription = null,
                                    tint = AuroraIndigo,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    "Advanced Server Settings",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = StarlightWhite,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = "Toggle advanced settings",
                                    tint = StarlightMuted,
                                )
                            }
                            AnimatedVisibility(
                                visible = showAdvanced,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically(),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                ) {
                                    OutlinedTextField(
                                        value = systemPromptOverride,
                                        onValueChange = { systemPromptOverride = it },
                                        label = { Text("Extra System Instructions (Optional)") },
                                        minLines = 2,
                                        maxLines = 4,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = neonTextFieldColors(),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    OutlinedTextField(
                                        value = customHeadersJson,
                                        onValueChange = { customHeadersJson = it },
                                        label = { Text("Custom Headers JSON (Optional)") },
                                        placeholder = { Text("""{"CF-Access-Client-Id":"..."}""") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = neonTextFieldColors(),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    OutlinedTextField(
                                        value = timeoutDraft,
                                        onValueChange = { timeoutDraft = it.filter { ch -> ch.isDigit() } },
                                        label = { Text("Request Timeout (seconds)") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = neonTextFieldColors(),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }

                // Connection test status
                statusBanner?.let { (ok, message) ->
                    item {
                        val accent = if (ok) SignalEmerald else SignalAmber
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = accent,
                            highlighted = true,
                            fillTop = accent.copy(alpha = 0.20f),
                            fillBottom = DeepSpace.copy(alpha = 0.85f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_provider_status_banner"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(14.dp),
                            ) {
                                Icon(
                                    if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.CloudDone,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = StarlightWhite,
                                )
                            }
                        }
                    }
                }

                // Action buttons
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        NeonGlassOutlinedButton(
                            enabled = !testing && baseUrl.isNotBlank(),
                            accent = HorizonCyan,
                            onClick = {
                                testing = true
                                statusBanner = null
                                scope.launch {
                                    val res = onTestConnection(currentConfig(), apiKeyDraft)
                                    testing = false
                                    if (res.discoveredModels.isNotEmpty()) {
                                        discoveredModels = res.discoveredModels
                                        if (modelId.isBlank()) modelId = res.discoveredModels.first()
                                    }
                                    statusBanner = res.ok to res.message
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .testTag("custom_provider_test_button"),
                        ) {
                            if (testing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = HorizonCyan,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Testing…")
                            } else {
                                Text(
                                    stringResource(R.string.custom_provider_test_connection),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        NeonPrimaryButton(
                            enabled = baseUrl.isNotBlank() && modelId.isNotBlank(),
                            onClick = {
                                onSaveAndActivate(currentConfig(), apiKeyDraft, true)
                                onBack()
                            },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .testTag("custom_provider_save_button"),
                        ) {
                            Text(
                                stringResource(R.string.custom_provider_save_activate),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }
}

@Composable
private fun GlassPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (selected) {
                    Brush.horizontalGradient(listOf(HorizonCyan.copy(alpha = 0.28f), NeonBlue.copy(alpha = 0.18f)))
                } else {
                    Brush.horizontalGradient(listOf(DeepSpace.copy(alpha = 0.72f), DeepSpace.copy(alpha = 0.55f)))
                },
            )
            .border(
                width = if (selected) 1.3.dp else 1.dp,
                color = if (selected) HorizonCyan.copy(alpha = 0.9f) else HorizonCyan.copy(alpha = 0.32f),
                shape = RoundedCornerShape(999.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) StarlightWhite else HorizonCyan,
        )
    }
}

@Composable
private fun ToggleOptionRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    checkedColor: Color,
    testTag: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = StarlightWhite)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = StarlightMuted)
        }
        Spacer(Modifier.width(12.dp))
        StardiveSliderSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            checkedAccent = checkedColor,
            contentDescription = title,
            modifier = Modifier.testTag(testTag),
        )
    }
}

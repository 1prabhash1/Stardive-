package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.live.GeminiModelCatalog
import com.example.core.protocol.AssistantFeature
import com.example.core.protocol.ExternalAssistantPrefs
import com.example.core.protocol.ExternalAssistantSettings
import com.example.data.FetchedModelOption
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

private sealed interface SpecChipItem {
    val key: String
    val label: String
    val badge: String?

    data class SelectedEngine(
        val engineName: String,
        val isLive: Boolean,
    ) : SpecChipItem {
        override val key: String = "spec_selected_engine"
        override val label: String = engineName
        override val badge: String = if (isLive) "Live" else "Engine"
    }

    data object NotNeeded : SpecChipItem {
        override val key: String = "spec_not_needed"
        override val label: String = "Not needed"
        override val badge: String? = null
    }

    data class WorkingModel(val model: FetchedModelOption) : SpecChipItem {
        override val key: String = "model_${model.id}"
        override val label: String = model.displayName
        override val badge: String = model.provider
    }
}

/**
 * Flattened, lazy-recycled **Model Specification** section for smooth Settings scrolling:
 * - Only shows the **currently selected engine** as `Live` (when Live is active) or `Engine`.
 * - Other selectable model options are strictly verified **static** models (Gemini Static & OpenRouter),
 *   excluding unrelated Gemini Live models.
 * - No "General" capability row (general tasks run directly on the selected engine).
 */
fun LazyListScope.modelSpecificationSection(
    settings: ExternalAssistantSettings,
    fetchedModels: List<FetchedModelOption>,
    activeEngineName: String,
    activeEngineIsLive: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSetSpecificationEnabled: (Boolean) -> Unit,
    onSetFeatureNotNeeded: (AssistantFeature, Boolean) -> Unit,
    onSetFeatureModelOverride: (AssistantFeature, String?) -> Unit,
) {
    val enabled = settings.specificationEnabled
    val staticModels = fetchedModels.filterNot { model ->
        model.provider.equals("Gemini Live", ignoreCase = true) ||
            GeminiModelCatalog.isLiveModelId(model.id)
    }

    item(key = "spec_header_card", contentType = "spec_header") {
        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            NeonSectionHeader(
                title = stringResource(R.string.section_model_specification),
                accent = HorizonCyan,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            NeonGlassCard(
                cornerRadius = 18.dp,
                accent = HorizonCyan,
                secondaryAccent = NeonBlue,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = ScrollableRectMinHeight)
                            .clickable { onSetSpecificationEnabled(!enabled) }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("specification_master_row"),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (enabled) HorizonCyan.copy(alpha = 0.16f)
                                    else StarlightMuted.copy(alpha = 0.12f),
                                ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = if (enabled) HorizonCyan else StarlightMuted,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Model Specification",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = StarlightWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (enabled) {
                                    "Pick a static model per capability, use active engine, or mark Not needed"
                                } else {
                                    "Off — uses selected engine ($activeEngineName) for everything"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        StardiveSliderSwitch(
                            checked = enabled,
                            onCheckedChange = onSetSpecificationEnabled,
                            checkedAccent = HorizonCyan,
                            modifier = Modifier.testTag("specification_master_switch"),
                        )
                    }

                    if (enabled) {
                        NeonGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            placeholder = { Text("Search static models…") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = StarlightMuted,
                                )
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { onSearchQueryChange("") },
                                        modifier = Modifier.testTag("specification_model_search_clear"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear search",
                                            tint = StarlightMuted,
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = neonTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .testTag("specification_model_search_input"),
                        )
                        if (staticModels.isEmpty()) {
                            Text(
                                text = "No verified static models yet. Check Gemini Static or OpenRouter models in API Keys to add static choices.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SignalAmber,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (enabled) {
        itemsIndexed(
            items = AssistantFeature.entries,
            key = { _, feature -> "spec_feature_${feature.wire}" },
            contentType = { _, _ -> "spec_feature_row" },
        ) { _, feature ->
            val cfg = settings.configFor(feature)
            val (icon, accent) = featureVisuals(feature)
            NeonGlassCard(
                cornerRadius = 18.dp,
                accent = accent,
                secondaryAccent = HorizonCyan,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            ) {
                CapabilitySpecificationRow(
                    feature = feature,
                    icon = icon,
                    accent = accent,
                    featureEnabled = cfg.enabled,
                    selectedModelId = cfg.modelOverride,
                    activeEngineName = activeEngineName,
                    activeEngineIsLive = activeEngineIsLive,
                    staticModels = staticModels,
                    searchQuery = searchQuery,
                    onSelectEngineDefault = { onSetFeatureModelOverride(feature, null) },
                    onSelectNotNeeded = { onSetFeatureNotNeeded(feature, true) },
                    onSelectModel = { modelId -> onSetFeatureModelOverride(feature, modelId) },
                )
            }
        }
    }

    item(key = "spec_footer", contentType = "spec_footer") {
        Text(
            text = stringResource(R.string.model_specification_footer),
            style = MaterialTheme.typography.bodySmall,
            color = StarlightMuted,
            modifier = Modifier.padding(horizontal = 28.dp),
        )
    }
}

@Composable
private fun CapabilitySpecificationRow(
    feature: AssistantFeature,
    icon: ImageVector,
    accent: Color,
    featureEnabled: Boolean,
    selectedModelId: String?,
    activeEngineName: String,
    activeEngineIsLive: Boolean,
    staticModels: List<FetchedModelOption>,
    searchQuery: String,
    onSelectEngineDefault: () -> Unit,
    onSelectNotNeeded: () -> Unit,
    onSelectModel: (String) -> Unit,
) {
    val selectedWorking = remember(selectedModelId, staticModels) {
        if (selectedModelId.isNullOrBlank()) null
        else staticModels.firstOrNull { it.id == selectedModelId }
    }

    val isNotNeeded = !featureEnabled

    val selectedKey = when {
        isNotNeeded -> SpecChipItem.NotNeeded.key
        selectedWorking != null -> "model_${selectedWorking.id}"
        else -> "spec_selected_engine"
    }

    val orderedItems = remember(
        staticModels,
        searchQuery,
        selectedKey,
        activeEngineName,
        activeEngineIsLive,
    ) {
        val q = searchQuery.trim().lowercase()
        val matchingModels = if (q.isEmpty()) {
            staticModels
        } else {
            staticModels.filter {
                it.displayName.lowercase().contains(q) ||
                    it.id.lowercase().contains(q) ||
                    it.provider.lowercase().contains(q)
            }
        }
        val engineChip = SpecChipItem.SelectedEngine(
            engineName = activeEngineName,
            isLive = activeEngineIsLive,
        )
        val includeEngine = q.isEmpty() ||
            activeEngineName.lowercase().contains(q) ||
            engineChip.badge.lowercase().contains(q)
        val includeNotNeeded = q.isEmpty() || "not needed".contains(q)

        val candidates = buildList<SpecChipItem> {
            if (includeEngine) add(engineChip)
            matchingModels.forEach { add(SpecChipItem.WorkingModel(it)) }
            if (includeNotNeeded) add(SpecChipItem.NotNeeded)
        }

        val selectedItem = candidates.firstOrNull { it.key == selectedKey }
        if (selectedItem != null) {
            listOf(selectedItem) + candidates.filterNot { it.key == selectedKey }
        } else {
            candidates
        }
    }

    val rowScrollState = rememberScrollState()
    LaunchedEffect(selectedKey) {
        rowScrollState.scrollTo(0)
    }

    val subtitleText = when {
        isNotNeeded -> "Not needed"
        selectedWorking != null -> "${selectedWorking.displayName} · ${selectedWorking.provider}"
        activeEngineIsLive -> "$activeEngineName · Live"
        else -> "$activeEngineName · Active engine"
    }
    val subtitleColor = when {
        isNotNeeded -> SignalAmber
        selectedWorking != null -> accent
        else -> HorizonCyan
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
            .testTag("spec_feature_row_${feature.wire}"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background((if (isNotNeeded) StarlightMuted else accent).copy(alpha = 0.16f)),
            ) {
                Icon(
                    imageVector = if (isNotNeeded) Icons.Rounded.Block else icon,
                    contentDescription = null,
                    tint = if (isNotNeeded) StarlightMuted else accent,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = feature.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = StarlightWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (orderedItems.isEmpty()) {
            Text(
                text = "No matching static models.",
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rowScrollState)
                    .padding(horizontal = 16.dp)
                    .testTag("spec_feature_chips_${feature.wire}"),
            ) {
                orderedItems.forEach { item ->
                    androidx.compose.runtime.key(item.key) {
                        SpecChipItemView(
                            feature = feature,
                            item = item,
                            selectedKey = selectedKey,
                            accent = accent,
                            onSelectEngineDefault = onSelectEngineDefault,
                            onSelectNotNeeded = onSelectNotNeeded,
                            onSelectModel = onSelectModel,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpecChipItemView(
    feature: AssistantFeature,
    item: SpecChipItem,
    selectedKey: String,
    accent: Color,
    onSelectEngineDefault: () -> Unit,
    onSelectNotNeeded: () -> Unit,
    onSelectModel: (String) -> Unit,
) {
    val isSelected = item.key == selectedKey
    val chipAccent = when (item) {
        is SpecChipItem.SelectedEngine -> HorizonCyan
        SpecChipItem.NotNeeded -> SignalAmber
        is SpecChipItem.WorkingModel -> accent
    }
    val badgeColor = when (item) {
        is SpecChipItem.SelectedEngine ->
            if (item.isLive) SignalEmerald else HorizonCyan
        is SpecChipItem.WorkingModel ->
            if (item.model.provider.startsWith("Gemini", ignoreCase = true)) HorizonCyan else SignalEmerald
        SpecChipItem.NotNeeded -> StarlightMuted
    }
    SelectorPillChip(
        label = item.label,
        badge = item.badge,
        selected = isSelected,
        badgeColor = badgeColor,
        accent = chipAccent,
        leadingVerified = item is SpecChipItem.WorkingModel,
        leadingEngine = item is SpecChipItem.SelectedEngine,
        onClick = {
            when (item) {
                is SpecChipItem.SelectedEngine -> onSelectEngineDefault()
                SpecChipItem.NotNeeded -> onSelectNotNeeded()
                is SpecChipItem.WorkingModel -> onSelectModel(item.model.id)
            }
        },
        testTag = "feature_model_${feature.wire}_${item.key.replace('/', '_').replace('.', '_')}",
    )
}

/**
 * Separate **External AI Fallback** card.
 * Controls the preferred installed/web AI app fallback when API calls fail or aren't configured.
 */
@Composable
fun ExternalAssistantFallbackCard(
    settings: ExternalAssistantSettings,
    installedAppAgents: List<String>,
    onSelectAppAssistant: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val orderedChoices = remember(settings.preferredAppAssistant) {
        val all = ExternalAssistantPrefs.appAssistantChoices
        val selected = all.firstOrNull { it.equals(settings.preferredAppAssistant, ignoreCase = true) }
        if (selected != null) listOf(selected) + all.filterNot { it.equals(selected, ignoreCase = true) } else all
    }
    NeonGlassCard(
        cornerRadius = 18.dp,
        accent = NeonBlue,
        secondaryAccent = AuroraIndigo,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhoneAndroid,
                    contentDescription = null,
                    tint = AuroraIndigo,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "OTHER APP ASSISTANT (FALLBACK)",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    color = AuroraIndigo,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                orderedChoices.forEach { choice ->
                    FallbackAssistantChip(
                        choice = choice,
                        preferredAppAssistant = settings.preferredAppAssistant,
                        installedAppAgents = installedAppAgents,
                        onSelect = { onSelectAppAssistant(choice) },
                    )
                }
            }
            Text(
                text = "Used when API fails or isn’t configured.",
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
            )
        }
    }
}

@Composable
private fun FallbackAssistantChip(
    choice: String,
    preferredAppAssistant: String,
    installedAppAgents: List<String>,
    onSelect: () -> Unit,
) {
    val selected = preferredAppAssistant.equals(choice, ignoreCase = true)
    val isAuto = choice.equals("auto", ignoreCase = true)
    val isInstalled = !isAuto && installedAppAgents.any { it.equals(choice, ignoreCase = true) }
    val label = if (isAuto) "Auto Installed" else choice
    val badge = when {
        isAuto -> if (installedAppAgents.isNotEmpty()) "${installedAppAgents.size} Apps" else "Web"
        isInstalled -> "App"
        else -> "Web"
    }
    SelectorPillChip(
        label = label,
        badge = badge,
        selected = selected,
        badgeColor = if (isInstalled || (isAuto && installedAppAgents.isNotEmpty())) SignalEmerald else StarlightMuted,
        accent = AuroraIndigo,
        onClick = onSelect,
        testTag = "app_assistant_chip_${choice.lowercase()}",
    )
}

private fun featureVisuals(feature: AssistantFeature): Pair<ImageVector, Color> = when (feature) {
    AssistantFeature.SUMMARIZE -> Icons.Rounded.Description to HorizonCyan
    AssistantFeature.ANALYZE -> Icons.Rounded.ImageSearch to NeonBlue
    AssistantFeature.CODING -> Icons.Rounded.Code to SignalEmerald
    AssistantFeature.REASONING -> Icons.Rounded.Psychology to AuroraIndigo
    AssistantFeature.LANGUAGE -> Icons.Rounded.Translate to HorizonCyan
    AssistantFeature.IMAGE -> Icons.Rounded.PhotoCamera to SignalAmber
    AssistantFeature.RESEARCH -> Icons.Rounded.TravelExplore to NeonBlue
}

@Composable
private fun SelectorPillChip(
    label: String,
    badge: String?,
    selected: Boolean,
    badgeColor: Color,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
    leadingVerified: Boolean = false,
    leadingEngine: Boolean = false,
) {
    val borderColor = if (selected) accent else BorderSubtle
    val bgColor = if (selected) accent.copy(alpha = 0.16f) else DeepSpace.copy(alpha = 0.72f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(
                if (selected) 1.5.dp else 1.dp,
                borderColor.copy(alpha = if (selected) 0.9f else 0.45f),
                RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(testTag),
    ) {
        if (leadingEngine) {
            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = "Selected engine",
                tint = HorizonCyan,
                modifier = Modifier.size(14.dp),
            )
        } else if (leadingVerified) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Verified working",
                tint = SignalEmerald,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) StarlightWhite else StarlightMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (badge != null) {
            Text(
                text = badge,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = badgeColor,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(badgeColor.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

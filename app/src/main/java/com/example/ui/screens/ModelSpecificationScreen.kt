package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.live.GeminiModelCatalog
import com.example.core.protocol.AssistantFeature
import com.example.core.protocol.ExternalAssistantSettings
import com.example.data.FetchedModelOption
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.theme.InterFontFamily

private sealed interface SolarSpecChipItem {
    val key: String
    val label: String
    val badge: String?

    data class SelectedEngine(
        val engineName: String,
        val isLive: Boolean,
    ) : SolarSpecChipItem {
        override val key: String = "spec_selected_engine"
        override val label: String = engineName
        override val badge: String = if (isLive) "Live" else "Engine"
    }

    data object NotNeeded : SolarSpecChipItem {
        override val key: String = "spec_not_needed"
        override val label: String = "Not needed"
        override val badge: String? = null
    }

    data class WorkingModel(val model: FetchedModelOption) : SolarSpecChipItem {
        override val key: String = "model_${model.id}"
        override val label: String = model.displayName
        override val badge: String = model.provider
    }
}

/**
 * Dedicated Solar-themed Model Specification page launched from the toggle/row
 * inside the Active Engine card in Settings.
 */
@Composable
fun ModelSpecificationScreen(
    settings: ExternalAssistantSettings,
    fetchedModels: List<FetchedModelOption>,
    activeEngineName: String,
    activeEngineIsLive: Boolean,
    onSetSpecificationEnabled: (Boolean) -> Unit,
    onSetFeatureNotNeeded: (AssistantFeature, Boolean) -> Unit,
    onSetFeatureModelOverride: (AssistantFeature, String?) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var searchQuery by remember { mutableStateOf("") }
    val enabled = settings.specificationEnabled
    val staticModels = remember(fetchedModels) {
        fetchedModels.filterNot { model ->
            model.provider.equals("Gemini Live", ignoreCase = true) ||
                GeminiModelCatalog.isLiveModelId(model.id)
        }
    }

    SolarCosmosBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            SolarSettingsTopBar(
                title = "Model Specification",
                subtitle = "Active engine: $activeEngineName",
                onBack = onBack,
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "spec_master") {
                    SolarGlassCard(
                        cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                        accent = SolarPalette.SolarOrange,
                        highlighted = enabled,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 68.dp)
                                    .clickable { onSetSpecificationEnabled(!enabled) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                                    .testTag("specification_master_row"),
                            ) {
                                SolarIconBadge(
                                    icon = Icons.Rounded.Tune,
                                    accent = if (enabled) SolarPalette.SolarOrange else SolarPalette.TextDim,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Custom Model Routing",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = SolarPalette.TextWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (enabled) {
                                            "Assign specific static models per task or mark Not needed"
                                        } else {
                                            "Off — uses $activeEngineName for every task"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SolarPalette.TextWarmMuted,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                StardiveSliderSwitch(
                                    checked = enabled,
                                    onCheckedChange = onSetSpecificationEnabled,
                                    checkedAccent = SolarPalette.SolarOrange,
                                    uncheckedAccent = SolarPalette.TextDim,
                                    modifier = Modifier.testTag("specification_master_switch"),
                                )
                            }

                            if (enabled) {
                                SolarGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(SolarPalette.VoidBlack.copy(alpha = 0.7f))
                                        .border(1.dp, SolarPalette.CardBorder, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 12.dp, vertical = 4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = SolarPalette.TextDim,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.weight(1f)) {
                                        if (searchQuery.isEmpty()) {
                                            Text(
                                                text = "Search static models…",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = SolarPalette.TextDim,
                                            )
                                        }
                                        BasicTextField(
                                            value = searchQuery,
                                            onValueChange = { searchQuery = it },
                                            singleLine = true,
                                            textStyle = TextStyle(
                                                fontFamily = InterFontFamily,
                                                fontSize = 14.sp,
                                                color = SolarPalette.TextWhite,
                                            ),
                                            cursorBrush = SolidColor(SolarPalette.AmberGlow),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 8.dp)
                                                .testTag("specification_model_search_input"),
                                        )
                                    }
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(
                                            onClick = { searchQuery = "" },
                                            modifier = Modifier.testTag("specification_model_search_clear"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Clear search",
                                                tint = SolarPalette.TextWarmMuted,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                                if (staticModels.isEmpty()) {
                                    Text(
                                        text = "No verified static models yet. Check Gemini Static or OpenRouter models in Engine Setup.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SolarPalette.WarningAmber,
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (enabled) {
                    item(key = "spec_capabilities_header") {
                        SolarSectionHeader(
                            title = "Capabilities",
                            accent = SolarPalette.SolarOrange,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    itemsIndexed(
                        items = AssistantFeature.entries,
                        key = { _, feature -> "solar_spec_${feature.wire}" },
                    ) { _, feature ->
                        val cfg = settings.configFor(feature)
                        val icon = solarFeatureIcon(feature)
                        SolarGlassCard(
                            cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                            accent = SolarPalette.SolarOrange,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SolarCapabilityRow(
                                feature = feature,
                                icon = icon,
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

                item(key = "spec_footer") {
                    Text(
                        text = stringResource(R.string.model_specification_footer),
                        style = MaterialTheme.typography.bodySmall,
                        color = SolarPalette.TextDim,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SolarCapabilityRow(
    feature: AssistantFeature,
    icon: ImageVector,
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
        isNotNeeded -> SolarSpecChipItem.NotNeeded.key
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
        val engineChip = SolarSpecChipItem.SelectedEngine(activeEngineName, activeEngineIsLive)
        val includeEngine = q.isEmpty() ||
            activeEngineName.lowercase().contains(q) ||
            engineChip.badge.lowercase().contains(q)
        val includeNotNeeded = q.isEmpty() || "not needed".contains(q)

        val candidates = buildList<SolarSpecChipItem> {
            if (includeEngine) add(engineChip)
            matchingModels.forEach { add(SolarSpecChipItem.WorkingModel(it)) }
            if (includeNotNeeded) add(SolarSpecChipItem.NotNeeded)
        }
        val selectedItem = candidates.firstOrNull { it.key == selectedKey }
        if (selectedItem != null) {
            listOf(selectedItem) + candidates.filterNot { it.key == selectedKey }
        } else {
            candidates
        }
    }

    val scrollState = rememberScrollState()
    LaunchedEffect(selectedKey) {
        scrollState.scrollTo(0)
    }

    val subtitleText = when {
        isNotNeeded -> "Not needed"
        selectedWorking != null -> "${selectedWorking.displayName} · ${selectedWorking.provider}"
        activeEngineIsLive -> "$activeEngineName · Live"
        else -> "$activeEngineName · Active engine"
    }
    val subtitleColor = when {
        isNotNeeded -> SolarPalette.WarningAmber
        selectedWorking != null -> SolarPalette.AmberGlow
        else -> SolarPalette.SolarOrange
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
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
            SolarIconBadge(
                icon = if (isNotNeeded) Icons.Rounded.Block else icon,
                accent = if (isNotNeeded) SolarPalette.TextDim else SolarPalette.SolarOrange,
                size = 34.dp,
                iconSize = 18.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = feature.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = SolarPalette.TextWhite,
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
                color = SolarPalette.TextDim,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState)
                    .padding(horizontal = 16.dp)
                    .testTag("spec_feature_chips_${feature.wire}"),
            ) {
                orderedItems.forEach { item ->
                    val isSelected = item.key == selectedKey
                    val chipAccent = when (item) {
                        is SolarSpecChipItem.SelectedEngine -> SolarPalette.SolarOrange
                        SolarSpecChipItem.NotNeeded -> SolarPalette.WarningAmber
                        is SolarSpecChipItem.WorkingModel -> SolarPalette.AmberGlow
                    }
                    val badgeColor = when (item) {
                        is SolarSpecChipItem.SelectedEngine ->
                            if (item.isLive) SolarPalette.ReadyGreen else SolarPalette.AmberGlow
                        is SolarSpecChipItem.WorkingModel -> SolarPalette.ReadyGreen
                        SolarSpecChipItem.NotNeeded -> SolarPalette.TextWarmMuted
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isSelected) chipAccent.copy(alpha = 0.16f)
                                else SolarPalette.VoidBlack.copy(alpha = 0.72f),
                            )
                            .border(
                                width = if (isSelected) 1.4.dp else 1.dp,
                                color = if (isSelected) chipAccent else SolarPalette.CardBorder,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable {
                                when (item) {
                                    is SolarSpecChipItem.SelectedEngine -> onSelectEngineDefault()
                                    SolarSpecChipItem.NotNeeded -> onSelectNotNeeded()
                                    is SolarSpecChipItem.WorkingModel -> onSelectModel(item.model.id)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("feature_model_${feature.wire}_${item.key.replace('/', '_').replace('.', '_')}"),
                    ) {
                        if (item is SolarSpecChipItem.SelectedEngine) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = "Selected engine",
                                tint = SolarPalette.AmberBright,
                                modifier = Modifier.size(14.dp),
                            )
                        } else if (item is SolarSpecChipItem.WorkingModel) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Verified",
                                tint = SolarPalette.ReadyGreen,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) SolarPalette.TextWhite else SolarPalette.TextWarmMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        item.badge?.let { badgeText ->
                            Text(
                                text = badgeText,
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
            }
        }
    }
}

private fun solarFeatureIcon(feature: AssistantFeature): ImageVector = when (feature) {
    AssistantFeature.SUMMARIZE -> Icons.Rounded.Description
    AssistantFeature.ANALYZE -> Icons.Rounded.ImageSearch
    AssistantFeature.CODING -> Icons.Rounded.Code
    AssistantFeature.REASONING -> Icons.Rounded.Psychology
    AssistantFeature.LANGUAGE -> Icons.Rounded.Translate
    AssistantFeature.IMAGE -> Icons.Rounded.PhotoCamera
    AssistantFeature.RESEARCH -> Icons.Rounded.TravelExplore
}

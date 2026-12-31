package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.actionmodels.ActionChoice
import com.example.core.actionmodels.ActionPreset
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiModelCategory
import com.example.core.offline.OfflineModeStore
import com.example.core.offline.OfflineModelCatalog
import com.example.core.protocol.AssistantFeature
import com.example.data.ActionCatalog
import com.example.ui.EngineMode
import com.example.ui.SessionUiState
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.NeonSelectedCheckmark
import com.example.ui.components.modelSpecificationSection
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarGold
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

private data class EngineModelChipItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val selected: Boolean,
    val onSelect: () -> Unit,
)

@Composable
fun ModelSpecificationScreen(
    state: SessionUiState,
    catalog: ActionCatalog,
    onSelectGeminiModelCategory: (GeminiModelCategory) -> Unit = {},
    onSelectGeminiLiveModel: (String) -> Unit = {},
    onSelectGeminiStaticModel: (String) -> Unit = {},
    onSelectActionChoice: (ActionChoice) -> Unit = {},
    onOpenEngineSetup: (EngineMode) -> Unit = {},
    onSetSpecificationEnabled: (Boolean) -> Unit,
    onSetAssistantFeatureNotNeeded: (AssistantFeature, Boolean) -> Unit,
    onSetAssistantFeatureModelOverride: (AssistantFeature, String?) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    val offlineSettings by OfflineModeStore.state.collectAsState()
    val catalogModels by catalog.models.collectAsState()

    val (activeEngineName, activeEngineIsLive) = remember(
        state.engineMode,
        state.geminiModelCategory,
        state.geminiLiveModel,
        state.geminiStaticModel,
        state.actionChoice,
        state.customProviderConfig,
        offlineSettings,
    ) {
        when (state.engineMode) {
            EngineMode.GEMINI_LIVE -> {
                val isLive = state.geminiModelCategory == GeminiModelCategory.LIVE
                val raw = if (isLive) state.geminiLiveModel else state.geminiStaticModel
                GeminiModelCatalog.displayNameFor(raw, state.geminiModelCategory) to isLive
            }
            EngineMode.OPEN_ROUTER -> catalog.model(state.actionChoice.id).name to false
            EngineMode.CUSTOM_PROVIDER -> state.customProviderConfig.modelId.ifBlank { "Custom AI" } to false
            EngineMode.OFFLINE -> {
                val id = offlineSettings.selectedModelId
                    ?: OfflineModelCatalog.downloadedModelIds(context).firstOrNull()
                (OfflineModelCatalog.findSpec(id)?.shortName ?: "Offline Model") to false
            }
        }
    }

    val engineModelItems = remember(
        state.engineMode,
        state.geminiModelCategory,
        state.geminiLiveModel,
        state.geminiStaticModel,
        state.actionChoice,
        state.customProviderConfig,
        state.fetchedCapabilityModels,
        catalogModels,
        offlineSettings,
    ) {
        when (state.engineMode) {
            EngineMode.GEMINI_LIVE -> {
                val category = state.geminiModelCategory
                val activeBare = GeminiModelCatalog.bareId(
                    if (category == GeminiModelCategory.LIVE) state.geminiLiveModel else state.geminiStaticModel,
                )
                val providerFilter = if (category == GeminiModelCategory.LIVE) "Gemini Live" else "Gemini Static"
                val fetched = state.fetchedCapabilityModels
                    .filter { it.provider.equals(providerFilter, ignoreCase = true) }
                    .map { opt ->
                        val bare = GeminiModelCatalog.bareId(opt.id)
                        EngineModelChipItem(
                            id = bare,
                            title = opt.displayName,
                            subtitle = "${category.label} · Verified",
                            selected = bare == activeBare,
                            onSelect = {
                                if (category == GeminiModelCategory.LIVE) onSelectGeminiLiveModel(bare)
                                else onSelectGeminiStaticModel(bare)
                            },
                        )
                    }
                val defaults = GeminiModelCatalog.defaultsFor(category).map { opt ->
                    val bare = opt.bareId
                    EngineModelChipItem(
                        id = bare,
                        title = opt.displayName,
                        subtitle = opt.description,
                        selected = bare == activeBare,
                        onSelect = {
                            if (category == GeminiModelCategory.LIVE) onSelectGeminiLiveModel(bare)
                            else onSelectGeminiStaticModel(bare)
                        },
                    )
                }
                (fetched + defaults).distinctBy { it.id }
            }
            EngineMode.OPEN_ROUTER -> {
                val activeId = state.actionChoice.id
                val fetched = state.fetchedCapabilityModels
                    .filter { it.provider.equals("OpenRouter", ignoreCase = true) }
                    .map { opt ->
                        EngineModelChipItem(
                            id = opt.id,
                            title = opt.displayName,
                            subtitle = "OpenRouter · Verified",
                            selected = opt.id == activeId,
                            onSelect = { onSelectActionChoice(ActionChoice(opt.id)) },
                        )
                    }
                val fromCatalog = catalogModels.map { model ->
                    EngineModelChipItem(
                        id = model.id,
                        title = model.name,
                        subtitle = model.provider,
                        selected = model.id == activeId,
                        onSelect = { onSelectActionChoice(ActionChoice(model.id)) },
                    )
                }
                val fallback = if (fetched.isEmpty() && fromCatalog.isEmpty()) {
                    ActionPreset.entries.map { preset ->
                        EngineModelChipItem(
                            id = preset.id,
                            title = preset.title,
                            subtitle = "OpenRouter",
                            selected = preset.id == activeId,
                            onSelect = { onSelectActionChoice(ActionChoice(preset.id)) },
                        )
                    }
                } else emptyList()
                val merged = (fetched + fromCatalog + fallback).distinctBy { it.id }
                val activeItem = merged.firstOrNull { it.selected }
                if (activeItem != null) {
                    (listOf(activeItem) + merged.filterNot { it.id == activeItem.id }).take(40)
                } else {
                    merged.take(40)
                }
            }
            EngineMode.CUSTOM_PROVIDER -> {
                val modelId = state.customProviderConfig.modelId.trim()
                if (modelId.isNotBlank()) {
                    listOf(
                        EngineModelChipItem(
                            id = modelId,
                            title = modelId,
                            subtitle = state.customProviderConfig.providerName.ifBlank { "Custom AI Server" },
                            selected = true,
                            onSelect = {},
                        ),
                    )
                } else emptyList()
            }
            EngineMode.OFFLINE -> {
                val ids = OfflineModelCatalog.downloadedModelIds(context)
                val activeId = offlineSettings.selectedModelId?.takeIf { it in ids } ?: ids.firstOrNull()
                ids.mapNotNull { id ->
                    OfflineModelCatalog.findSpec(id, offlineSettings.hfMetadataOverrides)?.let { spec ->
                        EngineModelChipItem(
                            id = spec.id,
                            title = spec.shortName,
                            subtitle = "${spec.ramTierLabel} · Downloaded",
                            selected = spec.id == activeId,
                            onSelect = { OfflineModeStore.selectModel(context, spec.id) },
                        )
                    }
                }
            }
        }
    }

    val modelRowState = rememberLazyListState()
    val selectedModelIndex = engineModelItems.indexOfFirst { it.selected }
    LaunchedEffect(selectedModelIndex, state.engineMode, state.geminiModelCategory) {
        if (selectedModelIndex >= 0 && selectedModelIndex < engineModelItems.size) {
            modelRowState.animateScrollToItem(selectedModelIndex)
        }
    }

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = stringResource(R.string.model_spec_screen_title),
                subtitle = stringResource(R.string.model_spec_screen_subtitle),
                onBack = onBack,
                backTestTag = "model_spec_back_button",
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "engine_models_carousel", contentType = "engine_models_carousel") {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp),
                        ) {
                            NeonSectionHeader(
                                title = "MODELS · ${state.engineMode.title.uppercase()}",
                                accent = HorizonCyan,
                                modifier = Modifier.weight(1f),
                            )
                            if (state.engineMode == EngineMode.GEMINI_LIVE) {
                                GeminiModelCategory.entries.forEach { category ->
                                    val selectedCat = state.geminiModelCategory == category
                                    val catAccent = if (selectedCat) HorizonCyan else NeonBlue
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clickable { onSelectGeminiModelCategory(category) }
                                            .testTag("model_spec_gemini_cat_${category.wire}"),
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(catAccent.copy(alpha = if (selectedCat) 0.22f else 0.08f))
                                                .border(
                                                    width = 1.dp,
                                                    color = catAccent.copy(alpha = if (selectedCat) 0.8f else 0.3f),
                                                    shape = RoundedCornerShape(999.dp),
                                                )
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Text(
                                                text = category.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selectedCat) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selectedCat) StarlightWhite else StarlightMuted,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (engineModelItems.isEmpty()) {
                            NeonGlassCard(
                                cornerRadius = 18.dp,
                                accent = NeonBlue,
                                onClick = { onOpenEngineSetup(state.engineMode) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                                    .testTag("model_spec_empty_engine_card"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = when (state.engineMode) {
                                                EngineMode.OFFLINE -> "No offline models downloaded yet."
                                                EngineMode.CUSTOM_PROVIDER -> "No custom server model configured yet."
                                                else -> "No models available for this engine yet."
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = StarlightWhite,
                                        )
                                        Text(
                                            text = "Tap to open engine setup and configure models",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HorizonCyan,
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "Open engine setup",
                                        tint = HorizonCyan,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        } else {
                            LazyRow(
                                state = modelRowState,
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("model_spec_horizontal_models"),
                            ) {
                                items(engineModelItems, key = { it.id }) { item ->
                                    val cardAccent = if (item.selected) NeonBlue else HorizonCyan
                                    val iconAccent = if (item.selected) StarGold else HorizonCyan
                                    NeonGlassCard(
                                        cornerRadius = 18.dp,
                                        accent = cardAccent,
                                        secondaryAccent = if (item.selected) HorizonCyan else AuroraIndigo,
                                        highlighted = item.selected,
                                        onClick = item.onSelect,
                                        modifier = Modifier
                                            .width(228.dp)
                                            .heightIn(min = 72.dp)
                                            .testTag("model_spec_chip_${item.id}"),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 12.dp),
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(iconAccent.copy(alpha = 0.16f))
                                                    .border(
                                                        width = 1.dp,
                                                        color = iconAccent.copy(alpha = 0.45f),
                                                        shape = RoundedCornerShape(10.dp),
                                                    ),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Memory,
                                                    contentDescription = null,
                                                    tint = iconAccent,
                                                    modifier = Modifier.size(19.dp),
                                                )
                                            }
                                            Column(
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Text(
                                                    text = item.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = StarlightWhite,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = item.subtitle,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = StarlightMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (item.selected) {
                                                NeonSelectedCheckmark(
                                                    accent = SignalEmerald,
                                                    contentDescription = "Selected model",
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                item(key = "model_spec_horizontal_view_more") {
                                    val viewMoreAccent = HorizonCyan
                                    NeonGlassCard(
                                        cornerRadius = 18.dp,
                                        accent = viewMoreAccent,
                                        secondaryAccent = NeonBlue,
                                        highlighted = false,
                                        onClick = { onOpenEngineSetup(state.engineMode) },
                                        modifier = Modifier
                                            .width(200.dp)
                                            .heightIn(min = 72.dp)
                                            .testTag("model_spec_horizontal_view_more"),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 12.dp),
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(viewMoreAccent.copy(alpha = 0.16f))
                                                    .border(
                                                        width = 1.dp,
                                                        color = viewMoreAccent.copy(alpha = 0.45f),
                                                        shape = RoundedCornerShape(10.dp),
                                                    ),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                                    contentDescription = null,
                                                    tint = viewMoreAccent,
                                                    modifier = Modifier.size(19.dp),
                                                )
                                            }
                                            Column(
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Text(
                                                    text = "View more",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = StarlightWhite,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = when (state.engineMode) {
                                                        EngineMode.GEMINI_LIVE -> "Gemini API setup"
                                                        EngineMode.OPEN_ROUTER -> "OpenRouter setup"
                                                        EngineMode.CUSTOM_PROVIDER -> "Custom AI server"
                                                        EngineMode.OFFLINE -> "Offline models setup"
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = viewMoreAccent,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                contentDescription = "Open engine setup",
                                                tint = viewMoreAccent,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                modelSpecificationSection(
                    settings = state.externalAssistantSettings,
                    fetchedModels = state.fetchedCapabilityModels,
                    activeEngineName = activeEngineName,
                    activeEngineIsLive = activeEngineIsLive,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    onSetSpecificationEnabled = onSetSpecificationEnabled,
                    onSetFeatureNotNeeded = onSetAssistantFeatureNotNeeded,
                    onSetFeatureModelOverride = onSetAssistantFeatureModelOverride,
                )

                item(key = "model_spec_bottom_spacer") {
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

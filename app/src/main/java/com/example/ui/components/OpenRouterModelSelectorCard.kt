package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.actionmodels.ActionChoice
import com.example.core.actionmodels.ActionPreset
import com.example.core.actionmodels.OpenRouterRouting
import com.example.core.live.GeminiModelCheckResult
import com.example.data.ActionCatalog
import com.example.data.CatalogModel
import com.example.data.FetchedModelOption
import com.example.data.FetchedModelsStore
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarGold
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import com.example.ui.theme.SurfaceElevated
import kotlinx.coroutines.launch

private const val INITIAL_ALL_MODELS_LIMIT = 12

/**
 * Full OpenRouter Action Model configuration embedded inside OpenRouter API Key setup:
 * - Search across all vision models and providers
 * - Routing, Provider override, and Reasoning effort preferences
 * - Favorites, Recommended, and All Vision Models sections with pin/unpin stars
 * - Pricing/provider details and real per-model verification persisted to [FetchedModelsStore]
 */
@Composable
fun OpenRouterModelSelectorCard(
    catalog: ActionCatalog,
    currentChoice: ActionChoice,
    onSelectChoice: (ActionChoice) -> Unit,
    readActiveApiKey: () -> String?,
    onOpenProviderPicker: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val models by catalog.models.collectAsState()
    val favorites by catalog.favorites.collectAsState()
    val routing by catalog.routing.collectAsState()
    val loading by catalog.loading.collectAsState()
    val fetchedFromKey by catalog.fetchedFromKey.collectAsState()
    val providerOverrides by catalog.providerOverrides.collectAsState()
    val effortOverrides by catalog.effortOverrides.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var showRoutingMenu by remember { mutableStateOf(false) }
    var showEffortMenu by remember { mutableStateOf(false) }
    var expandedAllModels by remember { mutableStateOf(false) }
    var fetchingFromKey by remember { mutableStateOf(false) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var fetchNotice by remember { mutableStateOf<String?>(null) }

    var checkingModelId by remember { mutableStateOf<String?>(null) }
    val checkResults = remember {
        mutableStateMapOf<String, GeminiModelCheckResult>().apply {
            FetchedModelsStore.getWorkingIds(context, "OpenRouter").forEach { id ->
                put(id, GeminiModelCheckResult(ok = true, message = "Working"))
            }
        }
    }

    LaunchedEffect(Unit) {
        catalog.refresh(readActiveApiKey()?.trim()?.takeIf { it.isNotEmpty() })
    }

    val filtered = remember(models, searchQuery) {
        if (searchQuery.isBlank()) models else models.filter { it.matches(searchQuery) }
    }
    val recommendedIds = remember { ActionPreset.entries.map { it.id }.toSet() }
    val pinnedModels = remember(filtered, favorites) {
        filtered.filter { it.id in favorites }
    }
    val recommended = remember(models, recommendedIds, searchQuery) {
        recommendedIds.map { catalog.model(it) }.filter { it.matches(searchQuery) }
    }
    val visibleAllModels = remember(filtered, expandedAllModels, searchQuery) {
        if (expandedAllModels || searchQuery.isNotBlank()) filtered else filtered.take(INITIAL_ALL_MODELS_LIMIT)
    }

    val selectedModel = catalog.model(currentChoice.primaryId)
    val selectedProvider = providerOverrides[currentChoice.primaryId]
    val selectedEffort = effortOverrides[currentChoice.primaryId]

    fun selectAndVerify(model: CatalogModel) {
        onSelectChoice(ActionChoice(model.id))
        val key = readActiveApiKey()?.trim().orEmpty()
        if (key.isEmpty()) {
            fetchError = "Enter or save an OpenRouter API key to verify models."
            checkResults[model.id] = GeminiModelCheckResult(
                ok = false,
                message = "Enter or save an OpenRouter API key to check this model.",
            )
            return
        }
        fetchError = null
        checkingModelId = model.id
        checkResults.remove(model.id)
        scope.launch {
            val result = catalog.checkModel(key, model.id)
            if (checkingModelId == model.id) {
                checkingModelId = null
            }
            checkResults[model.id] = result
            if (result.ok) {
                FetchedModelsStore.recordWorkingModel(
                    context,
                    FetchedModelOption(
                        id = model.id,
                        displayName = model.name,
                        provider = "OpenRouter",
                    ),
                )
            } else {
                FetchedModelsStore.removeWorkingModel(context, "OpenRouter", model.id)
            }
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        // Section header with model count & refresh button
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                NeonSectionHeader(
                    title = "Action Model",
                    accent = HorizonCyan,
                )
                Text(
                    text = "${models.size} vision models available",
                    style = MaterialTheme.typography.bodySmall,
                    color = StarlightMuted,
                    modifier = Modifier.padding(start = 2.dp, top = 2.dp),
                )
            }
            NeonGlassIconButton(
                onClick = {
                    val key = readActiveApiKey()?.trim().orEmpty()
                    fetchError = null
                    fetchNotice = null
                    scope.launch {
                        val res = catalog.refresh(key.takeIf { it.isNotEmpty() })
                        res.onSuccess { count ->
                            if (key.isNotEmpty()) {
                                fetchNotice = "Loaded $count vision models from your OpenRouter API key"
                            }
                        }.onFailure { err ->
                            fetchError = err.localizedMessage ?: "Couldn’t fetch OpenRouter models."
                        }
                    }
                },
                enabled = !loading && !fetchingFromKey,
                accent = HorizonCyan,
                modifier = Modifier.testTag("refresh_catalog_button"),
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = HorizonCyan,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh catalog",
                        tint = StarlightWhite,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // Search input
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search models or providers") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            colors = neonTextFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("openrouter_model_search_input"),
        )

        // Routing / Provider / Reasoning preferences
        if (searchQuery.isBlank()) {
            NeonGlassCard(
                cornerRadius = 20.dp,
                accent = AuroraIndigo,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Box {
                        OpenRouterPreferenceRow(
                            label = "Routing",
                            value = routing.title,
                            onClick = { showRoutingMenu = true },
                            testTag = "openrouter_routing_row",
                        )
                        DropdownMenu(
                            expanded = showRoutingMenu,
                            onDismissRequest = { showRoutingMenu = false },
                            containerColor = SurfaceElevated,
                        ) {
                            OpenRouterRouting.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = option.title,
                                            color = if (option == routing) HorizonCyan else StarlightWhite,
                                        )
                                    },
                                    trailingIcon = if (option == routing) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = HorizonCyan,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    } else null,
                                    onClick = {
                                        catalog.setRouting(option)
                                        showRoutingMenu = false
                                    },
                                )
                            }
                        }
                    }
                    NeonGlassDivider()
                    OpenRouterPreferenceRow(
                        label = "Provider",
                        value = selectedProvider ?: "Use routing preference",
                        onClick = onOpenProviderPicker,
                        testTag = "openrouter_provider_row",
                    )
                    if (selectedModel.efforts.isNotEmpty()) {
                        NeonGlassDivider()
                        Box {
                            OpenRouterPreferenceRow(
                                label = "Reasoning",
                                value = selectedEffort?.replaceFirstChar { it.uppercase() } ?: "Model default",
                                onClick = { showEffortMenu = true },
                                testTag = "openrouter_reasoning_row",
                            )
                            DropdownMenu(
                                expanded = showEffortMenu,
                                onDismissRequest = { showEffortMenu = false },
                                containerColor = SurfaceElevated,
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Model default", color = StarlightWhite) },
                                    onClick = {
                                        catalog.setEffort(null, currentChoice)
                                        showEffortMenu = false
                                    },
                                )
                                selectedModel.efforts.forEach { effort ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (effort == "none") "Off" else effort.replaceFirstChar { it.uppercase() },
                                                color = if (effort == selectedEffort) HorizonCyan else StarlightWhite,
                                            )
                                        },
                                        onClick = {
                                            catalog.setEffort(effort, currentChoice)
                                            showEffortMenu = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = fetchError != null || fetchNotice != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                fetchError?.let { msg ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = SignalAmber,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalAmber,
                        )
                    }
                }
                fetchNotice?.let { msg ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = SignalEmerald,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalEmerald,
                        )
                    }
                }
            }
        }

        // Favorites
        if (pinnedModels.isNotEmpty()) {
            NeonSectionHeader(
                title = "Favorites",
                accent = StarGold,
                modifier = Modifier.padding(top = 4.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                pinnedModels.forEach { model ->
                    OpenRouterModelRowCard(
                        model = model,
                        selected = currentChoice.id == model.id,
                        pinned = true,
                        checking = checkingModelId == model.id,
                        checkResult = checkResults[model.id],
                        accent = StarGold,
                        onSelect = { selectAndVerify(model) },
                        onTogglePin = { catalog.toggleFavorite(model.id) },
                    )
                }
            }
        }

        // Recommended
        if (recommended.isNotEmpty()) {
            NeonSectionHeader(
                title = "Recommended",
                accent = HorizonCyan,
                modifier = Modifier.padding(top = 4.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                recommended.forEach { model ->
                    OpenRouterModelRowCard(
                        model = model,
                        selected = currentChoice.id == model.id,
                        pinned = model.id in favorites,
                        checking = checkingModelId == model.id,
                        checkResult = checkResults[model.id],
                        accent = HorizonCyan,
                        onSelect = { selectAndVerify(model) },
                        onTogglePin = { catalog.toggleFavorite(model.id) },
                    )
                }
            }
        }

        // All Vision Models
        NeonSectionHeader(
            title = "All Vision Models (${filtered.size})",
            accent = NeonBlue,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (filtered.isEmpty()) {
            NeonGlassCard(
                cornerRadius = 18.dp,
                accent = NeonBlue,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "No matching OpenRouter models.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StarlightMuted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                visibleAllModels.forEach { model ->
                    OpenRouterModelRowCard(
                        model = model,
                        selected = currentChoice.id == model.id,
                        pinned = model.id in favorites,
                        checking = checkingModelId == model.id,
                        checkResult = checkResults[model.id],
                        accent = NeonBlue,
                        onSelect = { selectAndVerify(model) },
                        onTogglePin = { catalog.toggleFavorite(model.id) },
                    )
                }
                if (searchQuery.isBlank() && (filtered.size > INITIAL_ALL_MODELS_LIMIT || !fetchedFromKey)) {
                    NeonGlassCard(
                        cornerRadius = 16.dp,
                        accent = HorizonCyan,
                        enabled = !fetchingFromKey,
                        onClick = {
                            if (expandedAllModels) {
                                expandedAllModels = false
                            } else {
                                val key = readActiveApiKey()?.trim().orEmpty()
                                if (key.isEmpty()) {
                                    fetchError = "Enter or save an OpenRouter API key first to fetch more models."
                                } else {
                                    fetchError = null
                                    fetchNotice = null
                                    fetchingFromKey = true
                                    scope.launch {
                                        val res = catalog.refresh(key)
                                        fetchingFromKey = false
                                        res.onSuccess { count ->
                                            expandedAllModels = true
                                            fetchNotice = "Loaded $count vision models for your API key"
                                        }.onFailure { err ->
                                            fetchError = err.localizedMessage ?: "Couldn’t fetch OpenRouter models."
                                        }
                                    }
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("openrouter_models_view_more_button"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 16.dp),
                        ) {
                            if (fetchingFromKey) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = HorizonCyan,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Fetching models from OpenRouter API key…",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = HorizonCyan,
                                )
                            } else {
                                Icon(
                                    imageVector = if (expandedAllModels) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = HorizonCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        expandedAllModels -> "Show fewer models"
                                        fetchedFromKey -> "View more (${filtered.size} models)"
                                        else -> "View more models (fetch with API key)"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = HorizonCyan,
                                )
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = "Tap any model to select it and verify it works with your OpenRouter API key. Verified models also appear in Model Specification.",
            style = MaterialTheme.typography.bodySmall,
            color = StarlightMuted,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun OpenRouterPreferenceRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(testTag),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = StarlightWhite,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = HorizonCyan,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = StarlightMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun OpenRouterModelRowCard(
    model: CatalogModel,
    selected: Boolean,
    pinned: Boolean,
    checking: Boolean,
    checkResult: GeminiModelCheckResult?,
    accent: Color,
    onSelect: () -> Unit,
    onTogglePin: () -> Unit,
) {
    val cardAccent by animateColorAsState(
        targetValue = if (selected) SignalEmerald else accent,
        animationSpec = tween(200),
        label = "openrouter_card_accent",
    )
    val rowBg by animateColorAsState(
        targetValue = if (selected) SignalEmerald.copy(alpha = 0.06f) else Color.Transparent,
        animationSpec = tween(180),
        label = "openrouter_row_bg",
    )

    NeonGlassCard(
        cornerRadius = 18.dp,
        accent = cardAccent,
        secondaryAccent = if (selected) HorizonCyan else AuroraIndigo,
        highlighted = selected,
        onClick = onSelect,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("openrouter_model_row_${model.id.replace('/', '_')}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(rowBg)
                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = model.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = StarlightWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${model.provider}  ·  ${model.inputPrice} in / ${model.outputPrice} out",
                        style = MaterialTheme.typography.labelSmall,
                        color = StarlightMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = model.id,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = StarlightMuted.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(6.dp))
                when {
                    checking -> {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(18.dp),
                            strokeWidth = 2.dp,
                            color = HorizonCyan,
                        )
                    }
                    selected && checkResult?.ok == true -> {
                        NeonSelectedCheckmark(
                            contentDescription = "Working",
                            modifier = Modifier.padding(end = 2.dp),
                        )
                    }
                    checkResult?.ok == false -> {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = "Not working",
                            tint = SignalCrimson,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .size(20.dp),
                        )
                    }
                    selected -> {
                        NeonSelectedCheckmark(
                            contentDescription = "Selected",
                            modifier = Modifier.padding(end = 2.dp),
                        )
                    }
                }
                IconButton(onClick = onTogglePin) {
                    Icon(
                        imageVector = if (pinned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = if (pinned) "Unpin ${model.name}" else "Pin ${model.name}",
                        tint = if (pinned) StarGold else StarlightMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            AnimatedVisibility(
                visible = checking || checkResult != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 6.dp, end = 12.dp),
                ) {
                    when {
                        checking -> {
                            Text(
                                text = "Testing model response…",
                                style = MaterialTheme.typography.labelSmall,
                                color = HorizonCyan,
                            )
                        }
                        checkResult?.ok == true -> {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = SignalEmerald,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = checkResult.message,
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalEmerald,
                            )
                        }
                        checkResult != null -> {
                            Text(
                                text = checkResult.message,
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalCrimson,
                            )
                        }
                    }
                }
            }
        }
    }
}

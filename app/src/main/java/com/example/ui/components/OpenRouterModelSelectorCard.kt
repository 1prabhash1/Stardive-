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
import androidx.compose.ui.draw.clip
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

private const val INITIAL_OPENROUTER_LIMIT = 6

/**
 * OpenRouter Action Model configuration styled to match GeminiModelSelectorCard:
 * - Preferences card for Routing, Provider override, and Reasoning effort.
 * - Single unified NeonGlassCard containing search bar (when expanded/searching), curated top/favorite models in front, and "View more" to fetch/expand all vision models.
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

    val displayedModels = remember(models, favorites, expandedAllModels, searchQuery, currentChoice.primaryId) {
        val q = searchQuery.trim().lowercase()
        if (q.isNotBlank()) {
            filtered
        } else if (expandedAllModels) {
            val map = LinkedHashMap<String, CatalogModel>()
            favorites.forEach { favId -> map[favId] = catalog.model(favId) }
            models.forEach { map[it.id] = it }
            map.values.toList()
        } else {
            val map = LinkedHashMap<String, CatalogModel>()
            // Ensure selected model is included in front if set
            val selected = catalog.model(currentChoice.primaryId)
            map[selected.id] = selected
            // Add favorites
            favorites.forEach { favId -> map[favId] = catalog.model(favId) }
            // Add recommended defaults
            ActionPreset.entries.forEach { preset ->
                val m = catalog.model(preset.id)
                map[m.id] = m
            }
            // Fill up to INITIAL_OPENROUTER_LIMIT
            for (m in models) {
                if (map.size >= INITIAL_OPENROUTER_LIMIT) break
                map[m.id] = m
            }
            map.values.toList()
        }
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

    val accent = HorizonCyan

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        NeonSectionHeader(
            title = "Action Model (${models.size} vision models)",
            accent = accent,
        )

        // Routing / Provider / Reasoning preferences card
        if (searchQuery.isBlank()) {
            NeonGlassCard(
                cornerRadius = 18.dp,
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

        // Unified Models Container Card (matches GeminiModelSelectorCard theme)
        NeonGlassCard(
            cornerRadius = 18.dp,
            accent = accent,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                AnimatedVisibility(
                    visible = expandedAllModels || searchQuery.isNotBlank() || models.size > INITIAL_OPENROUTER_LIMIT,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search models or providers…") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = neonTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                .testTag("openrouter_model_search_input"),
                        )
                        NeonGlassDivider()
                    }
                }

                displayedModels.forEachIndexed { index, model ->
                    if (index > 0) {
                        NeonGlassDivider(modifier = Modifier.padding(start = 56.dp))
                    }
                    val selected = currentChoice.id == model.id
                    val pinned = model.id in favorites
                    val isChecking = checkingModelId == model.id
                    val result = checkResults[model.id]
                    OpenRouterModelRow(
                        model = model,
                        selected = selected,
                        pinned = pinned,
                        checking = isChecking,
                        checkResult = result,
                        accent = accent,
                        onSelect = { selectAndVerify(model) },
                        onTogglePin = { catalog.toggleFavorite(model.id) },
                    )
                }

                if (displayedModels.isEmpty()) {
                    Text(
                        text = "No matching OpenRouter models.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    )
                }

                NeonGlassDivider()

                // View more / Show less + fetch from API key button
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = ScrollableRectMinHeight)
                        .clickable(enabled = !loading && !fetchingFromKey) {
                            if (!expandedAllModels) {
                                val key = readActiveApiKey()?.trim().orEmpty()
                                if (key.isEmpty() && !fetchedFromKey) {
                                    fetchError = "Enter or save an OpenRouter API key first to fetch all models."
                                    expandedAllModels = true
                                } else {
                                    fetchError = null
                                    fetchNotice = null
                                    fetchingFromKey = true
                                    scope.launch {
                                        val res = catalog.refresh(key.takeIf { it.isNotEmpty() })
                                        fetchingFromKey = false
                                        res.onSuccess { count ->
                                            expandedAllModels = true
                                            if (key.isNotEmpty()) {
                                                fetchNotice = "Loaded $count vision models from API key"
                                            }
                                        }.onFailure { err ->
                                            expandedAllModels = true
                                            fetchError = err.localizedMessage ?: "Couldn’t fetch OpenRouter models."
                                        }
                                    }
                                }
                            } else {
                                expandedAllModels = false
                            }
                        }
                        .padding(horizontal = 16.dp)
                        .testTag("openrouter_models_view_more_button"),
                ) {
                    if (fetchingFromKey || loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = accent,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Fetching models from OpenRouter…",
                            style = MaterialTheme.typography.labelLarge,
                            color = accent,
                        )
                    } else {
                        Icon(
                            imageVector = if (expandedAllModels) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when {
                                expandedAllModels -> "Show fewer models"
                                fetchedFromKey -> "View more (${models.size} models)"
                                else -> "View more (fetch from API key)"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                        )
                        if (expandedAllModels) {
                            Spacer(Modifier.width(4.dp))
                            IconButton(
                                onClick = {
                                    val key = readActiveApiKey()?.trim().orEmpty()
                                    scope.launch { catalog.refresh(key.takeIf { it.isNotEmpty() }) }
                                },
                                modifier = Modifier.testTag("openrouter_models_refresh_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Refresh models",
                                    tint = StarlightMuted,
                                    modifier = Modifier.size(18.dp),
                                )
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

        Text(
            text = "Tap any model to select it and verify it works with your OpenRouter API key. Star models to keep them pinned at the top.",
            style = MaterialTheme.typography.bodySmall,
            color = StarlightMuted,
            modifier = Modifier.padding(horizontal = 6.dp),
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
            .heightIn(min = ScrollableRectMinHeight)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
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
private fun OpenRouterModelRow(
    model: CatalogModel,
    selected: Boolean,
    pinned: Boolean,
    checking: Boolean,
    checkResult: GeminiModelCheckResult?,
    accent: Color,
    onSelect: () -> Unit,
    onTogglePin: () -> Unit,
) {
    val rowBg by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.11f) else Color.Transparent,
        animationSpec = tween(180),
        label = "openrouter_row_bg",
    )
    val iconTint = when {
        checkResult?.ok == true -> SignalEmerald
        checkResult?.ok == false -> SignalCrimson
        selected -> accent
        else -> StarlightMuted
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ScrollableRectMinHeight)
            .background(rowBg)
            .clickable(onClick = onSelect)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("openrouter_model_row_${model.id.replace('/', '_')}"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(iconTint.copy(alpha = 0.16f)),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(17.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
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
                    fontSize = 11.sp,
                    color = StarlightMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            when {
                checking -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = accent,
                    )
                }
                selected && checkResult?.ok == true -> {
                    NeonSelectedCheckmark(contentDescription = "Working")
                }
                checkResult?.ok == false -> {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = "Not working",
                        tint = SignalCrimson,
                        modifier = Modifier.size(20.dp),
                    )
                }
                selected -> {
                    NeonGlowBadge(text = "Selected", accent = accent)
                }
            }
            IconButton(
                onClick = onTogglePin,
                modifier = Modifier.testTag("pin_toggle_${model.id.replace('/', '_')}"),
            ) {
                Icon(
                    imageVector = if (pinned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = if (pinned) "Unpin" else "Pin",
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
                modifier = Modifier.padding(start = 42.dp, top = 6.dp),
            ) {
                when {
                    checking -> {
                        Text(
                            text = "Testing model response…",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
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

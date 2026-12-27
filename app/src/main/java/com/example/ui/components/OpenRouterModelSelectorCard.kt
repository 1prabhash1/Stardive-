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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.example.core.live.GeminiModelCheckResult
import com.example.data.ActionCatalog
import com.example.data.CatalogModel
import com.example.data.FetchedModelOption
import com.example.data.FetchedModelsStore
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarGold
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import kotlinx.coroutines.launch

/**
 * OpenRouter model / Action Model picker inside OpenRouter API Key setup:
 * - Mirrors GeminiModelSelectorCard layout and real per-model verification.
 * - Persists verified working models in [FetchedModelsStore] so they appear in Model Specification.
 */
@Composable
fun OpenRouterModelSelectorCard(
    catalog: ActionCatalog,
    currentChoice: ActionChoice,
    onSelectChoice: (ActionChoice) -> Unit,
    readActiveApiKey: () -> String?,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val models by catalog.models.collectAsState()
    val favorites by catalog.favorites.collectAsState()
    val loading by catalog.loading.collectAsState()

    var expanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var fetchError by remember { mutableStateOf<String?>(null) }

    var checkingModelId by remember { mutableStateOf<String?>(null) }
    val checkResults = remember {
        mutableStateMapOf<String, GeminiModelCheckResult>().apply {
            FetchedModelsStore.getWorkingIds(context, "OpenRouter").forEach { id ->
                put(id, GeminiModelCheckResult(ok = true, message = "Working"))
            }
        }
    }

    val recommendedIds = remember { ActionPreset.entries.map { it.id }.toSet() }
    val filteredModels = remember(models, searchQuery) {
        if (searchQuery.isBlank()) models else models.filter { it.matches(searchQuery) }
    }
    val recommendedList = remember(filteredModels, recommendedIds) {
        recommendedIds.map { id -> catalog.model(id) }.filter { it.matches(searchQuery) }
    }
    val pinnedList = remember(filteredModels, favorites) {
        filteredModels.filter { it.id in favorites }
    }

    val displayedModels = remember(expanded, filteredModels, recommendedList, pinnedList, currentChoice) {
        if (expanded) {
            val map = LinkedHashMap<String, CatalogModel>()
            pinnedList.forEach { map[it.id] = it }
            recommendedList.forEach { map[it.id] = it }
            filteredModels.forEach { map[it.id] = it }
            map.values.toList()
        } else {
            val map = LinkedHashMap<String, CatalogModel>()
            recommendedList.take(3).forEach { map[it.id] = it }
            pinnedList.take(3).forEach { map[it.id] = it }
            val currentId = currentChoice.primaryId
            if (currentId.isNotEmpty() && !map.containsKey(currentId)) {
                map[currentId] = catalog.model(currentId)
            }
            map.values.toList()
        }
    }

    fun selectAndVerify(model: CatalogModel) {
        onSelectChoice(ActionChoice.Model(model.id))
        val key = readActiveApiKey()?.trim().orEmpty()
        if (key.isEmpty()) {
            checkResults[model.id] = GeminiModelCheckResult(
                ok = false,
                message = "Enter or save an OpenRouter API key to check this model.",
            )
            return
        }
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
            title = "Action Model (OpenRouter)",
            accent = accent,
        )

        // Automatic Option Card
        val autoSelected = currentChoice == ActionChoice.Automatic
        NeonGlassCard(
            cornerRadius = 18.dp,
            accent = if (autoSelected) SignalEmerald else accent,
            highlighted = autoSelected,
            onClick = { onSelectChoice(ActionChoice.Automatic) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("openrouter_automatic_option"),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = if (autoSelected) SignalEmerald else accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Automatic Routing",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (autoSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = StarlightWhite,
                    )
                    Text(
                        text = "DeepSeek V4.1 Flash, then GPT-6.1 Terra fallback",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (autoSelected) {
                    NeonSelectedCheckmark(contentDescription = "Selected")
                }
            }
        }

        // Model Picker Card
        NeonGlassCard(
            cornerRadius = 20.dp,
            accent = accent,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search OpenRouter vision models") },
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
                        NeonGlassDivider(modifier = Modifier.padding(start = 52.dp))
                    }
                    val selected = currentChoice == ActionChoice.Model(model.id)
                    val pinned = model.id in favorites
                    OpenRouterModelRow(
                        model = model,
                        selected = selected,
                        pinned = pinned,
                        checking = checkingModelId == model.id,
                        checkResult = checkResults[model.id],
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

                // View more / fetch from API key
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable(enabled = !loading) {
                            if (!expanded) {
                                val key = readActiveApiKey()?.trim().orEmpty()
                                if (key.isEmpty()) {
                                    fetchError = "Enter or save an OpenRouter API key first to fetch models."
                                } else {
                                    fetchError = null
                                    scope.launch { catalog.refresh() }
                                }
                                expanded = true
                            } else {
                                expanded = false
                            }
                        }
                        .padding(horizontal = 16.dp)
                        .testTag("openrouter_models_view_more_button"),
                ) {
                    if (loading) {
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
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (expanded) "Show less" else "View more (${models.size} available models)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                        )
                        if (expanded) {
                            Spacer(Modifier.width(4.dp))
                            IconButton(
                                onClick = { scope.launch { catalog.refresh() } },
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
            visible = fetchError != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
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
        }

        Text(
            text = "Tap any model to select it and verify it works with your OpenRouter API key.",
            style = MaterialTheme.typography.bodySmall,
            color = StarlightMuted,
            modifier = Modifier.padding(horizontal = 6.dp),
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
        label = "openrouter_model_row_bg",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable(onClick = onSelect)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("openrouter_model_row_${model.id.replace('/', '_')}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = StarlightWhite,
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
                    NeonSelectedCheckmark(contentDescription = "Selected")
                }
            }
            IconButton(onClick = onTogglePin) {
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
                modifier = Modifier.padding(top = 6.dp),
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

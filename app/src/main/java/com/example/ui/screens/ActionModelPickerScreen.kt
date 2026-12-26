package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.actionmodels.ActionChoice
import com.example.core.actionmodels.ActionPreset
import com.example.core.actionmodels.OpenRouterRouting
import com.example.data.ActionCatalog
import com.example.data.CatalogModel
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassIconButton
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.NeonSelectedCheckmark
import com.example.ui.components.neonTextFieldColors
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarGold
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import com.example.ui.theme.SurfaceElevated
import kotlinx.coroutines.launch

@Composable
fun ActionModelPickerScreen(
    catalog: ActionCatalog,
    currentChoice: ActionChoice,
    onSelectChoice: (ActionChoice) -> Unit,
    onOpenProviderPicker: () -> Unit,
    onBack: () -> Unit,
) {
    val models by catalog.models.collectAsState()
    val favorites by catalog.favorites.collectAsState()
    val routing by catalog.routing.collectAsState()
    val loading by catalog.loading.collectAsState()
    val providerOverrides by catalog.providerOverrides.collectAsState()
    val effortOverrides by catalog.effortOverrides.collectAsState()

    var query by remember { mutableStateOf("") }
    var showRoutingMenu by remember { mutableStateOf(false) }
    var showEffortMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        catalog.refresh()
    }

    val filtered = remember(models, query) {
        if (query.isBlank()) models else models.filter { it.matches(query) }
    }
    val recommendedIds = remember { ActionPreset.entries.map { it.id }.toSet() }
    val pinnedModels = filtered.filter { it.id in favorites }
    val recommended = recommendedIds.map { catalog.model(it) }.filter { it.matches(query) }
    val selectedModel = catalog.model(currentChoice.primaryId)
    val selectedProvider = providerOverrides[currentChoice.primaryId]
    val selectedEffort = effortOverrides[currentChoice.primaryId]

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = "Action model",
                subtitle = "${models.size} vision models available",
                onBack = onBack,
                actions = {
                    NeonGlassIconButton(
                        onClick = { scope.launch { catalog.refresh() } },
                        enabled = !loading,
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
                                Icons.Rounded.Refresh,
                                contentDescription = "Refresh catalog",
                                tint = StarlightWhite,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                },
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search models or providers") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = neonTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("model_search_input"),
                    )
                }

                if (query.isBlank()) {
                    item {
                        val autoSelected = currentChoice == ActionChoice.Automatic
                        NeonGlassCard(
                            cornerRadius = 22.dp,
                            accent = if (autoSelected) SignalEmerald else NeonBlue,
                            secondaryAccent = HorizonCyan,
                            highlighted = autoSelected,
                            onClick = {
                                onSelectChoice(ActionChoice.Automatic)
                                onBack()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("model_automatic_row"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 66.dp)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = if (autoSelected) SignalEmerald else HorizonCyan,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Automatic",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = if (autoSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = StarlightWhite,
                                    )
                                    Text(
                                        "DeepSeek V4.1 Flash, then GPT-6.1 Terra fallback",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                }
                                if (autoSelected) {
                                    NeonSelectedCheckmark(contentDescription = "Selected")
                                }
                            }
                        }
                    }

                    // Routing / Provider / Reasoning preferences
                    item {
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = AuroraIndigo,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Box {
                                    PickerRow(
                                        label = "Routing",
                                        value = routing.title,
                                        onClick = { showRoutingMenu = true },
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
                                                        option.title,
                                                        color = if (option == routing) HorizonCyan else StarlightWhite,
                                                    )
                                                },
                                                trailingIcon = if (option == routing) {
                                                    {
                                                        Icon(
                                                            Icons.Rounded.Check,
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
                                PickerRow(
                                    label = "Provider",
                                    value = selectedProvider ?: "Use routing preference",
                                    onClick = onOpenProviderPicker,
                                )
                                if (selectedModel.efforts.isNotEmpty()) {
                                    NeonGlassDivider()
                                    Box {
                                        PickerRow(
                                            label = "Reasoning",
                                            value = selectedEffort?.replaceFirstChar { it.uppercase() } ?: "Model default",
                                            onClick = { showEffortMenu = true },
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
                                                            if (effort == "none") "Off" else effort.replaceFirstChar { it.uppercase() },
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
                }

                if (pinnedModels.isNotEmpty()) {
                    item {
                        NeonSectionHeader(
                            title = "Favorites",
                            accent = StarGold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    items(pinnedModels, key = { "fav_${it.id}" }) { model ->
                        ModelRow(
                            model = model,
                            selected = currentChoice == ActionChoice.Model(model.id),
                            pinned = true,
                            onSelect = {
                                onSelectChoice(ActionChoice.Model(model.id))
                                onBack()
                            },
                            onTogglePin = { catalog.toggleFavorite(model.id) },
                        )
                    }
                }

                if (recommended.isNotEmpty()) {
                    item {
                        NeonSectionHeader(
                            title = "Recommended",
                            accent = HorizonCyan,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    items(recommended, key = { "rec_${it.id}" }) { model ->
                        ModelRow(
                            model = model,
                            selected = currentChoice == ActionChoice.Model(model.id),
                            pinned = model.id in favorites,
                            onSelect = {
                                onSelectChoice(ActionChoice.Model(model.id))
                                onBack()
                            },
                            onTogglePin = { catalog.toggleFavorite(model.id) },
                        )
                    }
                }

                item {
                    NeonSectionHeader(
                        title = "All Vision Models (${filtered.size})",
                        accent = NeonBlue,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(filtered, key = { "all_${it.id}" }) { model ->
                    ModelRow(
                        model = model,
                        selected = currentChoice == ActionChoice.Model(model.id),
                        pinned = model.id in favorites,
                        onSelect = {
                            onSelectChoice(ActionChoice.Model(model.id))
                            onBack()
                        },
                        onTogglePin = { catalog.toggleFavorite(model.id) },
                    )
                }
                item { Spacer(Modifier.height(10.dp)) }
            }
        }
    }
}

@Composable
private fun PickerRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = StarlightWhite, modifier = Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.labelLarge,
            color = HorizonCyan,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = StarlightMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ModelRow(
    model: CatalogModel,
    selected: Boolean,
    pinned: Boolean,
    onSelect: () -> Unit,
    onTogglePin: () -> Unit,
) {
    val accent by animateColorAsState(
        targetValue = if (selected) SignalEmerald else NeonBlue,
        animationSpec = tween(200),
        label = "model_row_accent",
    )
    NeonGlassCard(
        cornerRadius = 18.dp,
        accent = accent,
        secondaryAccent = if (selected) HorizonCyan else AuroraIndigo,
        highlighted = selected,
        onClick = onSelect,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 66.dp)
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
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
            }
            if (selected) {
                NeonSelectedCheckmark(
                    contentDescription = "Selected",
                    modifier = Modifier.padding(end = 2.dp),
                )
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
    }
}

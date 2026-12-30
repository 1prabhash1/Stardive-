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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiModelCategory
import com.example.core.live.GeminiModelCheckResult
import com.example.core.live.GeminiModelOption
import com.example.data.FetchedModelsStore
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import kotlinx.coroutines.launch

/**
 * Gemini model picker inside Gemini API Key setup:
 * - Tap-only segmented toggle between **Live** and **Static**.
 * - Curated example models plus **View more** to fetch all matching models from the entered/saved API key.
 * - Real per-model verification whenever a model is selected.
 */
@Composable
fun GeminiModelSelectorCard(
    selectedCategory: GeminiModelCategory,
    selectedLiveModelId: String,
    selectedStaticModelId: String,
    readActiveApiKey: () -> String?,
    onSelectCategory: (GeminiModelCategory) -> Unit,
    onSelectModel: (GeminiModelOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var expandedLive by remember { mutableStateOf(false) }
    var expandedStatic by remember { mutableStateOf(false) }
    var fetchedLive by remember { mutableStateOf(FetchedModelsStore.getGeminiModels(context, GeminiModelCategory.LIVE)) }
    var fetchedStatic by remember { mutableStateOf(FetchedModelsStore.getGeminiModels(context, GeminiModelCategory.STATIC)) }
    var fetchingCategory by remember { mutableStateOf<GeminiModelCategory?>(null) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    var checkingModelId by remember { mutableStateOf<String?>(null) }
    val checkResults = remember {
        mutableStateMapOf<String, GeminiModelCheckResult>().apply {
            FetchedModelsStore.getWorkingIds(context, "Gemini").forEach { id ->
                put(id, GeminiModelCheckResult(ok = true, message = "Working"))
            }
        }
    }

    // Clear search when switching between Live and Static tabs.
    LaunchedEffect(selectedCategory) {
        searchQuery = ""
        fetchError = null
    }

    val isExpanded = if (selectedCategory == GeminiModelCategory.LIVE) expandedLive else expandedStatic
    val selectedBareId = GeminiModelCatalog.bareId(
        if (selectedCategory == GeminiModelCategory.LIVE) selectedLiveModelId else selectedStaticModelId,
    )
    val fetchedList = if (selectedCategory == GeminiModelCategory.LIVE) fetchedLive else fetchedStatic
    val defaultsList = GeminiModelCatalog.defaultsFor(selectedCategory)

    val displayedModels = remember(selectedCategory, isExpanded, fetchedList, searchQuery, selectedBareId) {
        val base = if (isExpanded && fetchedList.isNotEmpty()) {
            // Keep selected & curated defaults at top followed by all fetched models (deduplicated).
            val map = LinkedHashMap<String, GeminiModelOption>()
            defaultsList.forEach { map[it.bareId] = it }
            fetchedList.forEach { fetched ->
                map[fetched.bareId] = fetched
            }
            map.values.toList()
        } else {
            val map = LinkedHashMap<String, GeminiModelOption>()
            defaultsList.forEach { map[it.bareId] = it }
            if (selectedBareId.isNotEmpty() && !map.containsKey(selectedBareId)) {
                val matched = fetchedList.firstOrNull { it.bareId == selectedBareId }
                if (matched != null) map[matched.bareId] = matched
            }
            map.values.toList()
        }
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) base else base.filter {
            it.displayName.lowercase().contains(q) || it.bareId.lowercase().contains(q)
        }
    }

    fun triggerFetch(category: GeminiModelCategory) {
        val key = readActiveApiKey()?.trim().orEmpty()
        if (key.isEmpty()) {
            fetchError = "Enter or save a Gemini API key first to fetch models."
            return
        }
        fetchError = null
        fetchingCategory = category
        scope.launch {
            val res = GeminiModelCatalog.fetchModels(key, category)
            fetchingCategory = null
            res.onSuccess { list ->
                if (list.isNotEmpty()) {
                    FetchedModelsStore.saveGeminiModels(context, category, list)
                }
                if (category == GeminiModelCategory.LIVE) {
                    fetchedLive = list
                    expandedLive = true
                } else {
                    fetchedStatic = list
                    expandedStatic = true
                }
                if (list.isEmpty()) {
                    fetchError = "No ${category.label.lowercase()} models returned for this API key."
                }
            }.onFailure { err ->
                fetchError = err.message ?: "Couldn’t fetch models from this API key."
            }
        }
    }

    fun selectAndVerify(option: GeminiModelOption) {
        onSelectModel(option)
        val key = readActiveApiKey()?.trim().orEmpty()
        if (key.isEmpty()) {
            checkResults[option.bareId] = GeminiModelCheckResult(
                ok = false,
                message = "Enter or save a Gemini API key to check this model.",
            )
            return
        }
        checkingModelId = option.bareId
        checkResults.remove(option.bareId)
        scope.launch {
            val result = GeminiModelCatalog.checkModel(key, option)
            if (checkingModelId == option.bareId) {
                checkingModelId = null
            }
            checkResults[option.bareId] = result
            val providerLabel = if (option.category == GeminiModelCategory.LIVE) "Gemini Live" else "Gemini"
            if (result.ok) {
                FetchedModelsStore.recordWorkingModel(
                    context,
                    com.example.data.FetchedModelOption(
                        id = option.bareId,
                        displayName = option.displayName,
                        provider = providerLabel,
                    ),
                )
            } else {
                FetchedModelsStore.removeWorkingModel(context, providerLabel, option.bareId)
            }
        }
    }

    val accent = if (selectedCategory == GeminiModelCategory.LIVE) HorizonCyan else AuroraIndigo

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        NeonSectionHeader(
            title = "Gemini Models",
            accent = accent,
        )

        NeonSegmentedToggle(
            selectedIndex = if (selectedCategory == GeminiModelCategory.LIVE) 0 else 1,
            firstLabel = "Live",
            secondLabel = "Static",
            firstAccent = HorizonCyan,
            secondAccent = AuroraIndigo,
            swipeEnabled = false,
            onSelect = { idx ->
                onSelectCategory(if (idx == 0) GeminiModelCategory.LIVE else GeminiModelCategory.STATIC)
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("gemini_model_mode_toggle"),
        )

        NeonGlassCard(
            cornerRadius = 18.dp,
            accent = accent,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                AnimatedVisibility(
                    visible = isExpanded && fetchedList.size > 6,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search ${selectedCategory.label.lowercase()} models") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = neonTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                .testTag("gemini_model_search_input"),
                        )
                        NeonGlassDivider()
                    }
                }

                displayedModels.forEachIndexed { index, option ->
                    if (index > 0) {
                        NeonGlassDivider(modifier = Modifier.padding(start = 56.dp))
                    }
                    val selected = option.bareId == selectedBareId
                    val isChecking = checkingModelId == option.bareId
                    val result = checkResults[option.bareId]
                    GeminiModelRow(
                        option = option,
                        selected = selected,
                        checking = isChecking,
                        checkResult = result,
                        accent = accent,
                        onClick = { selectAndVerify(option) },
                    )
                }

                if (displayedModels.isEmpty()) {
                    Text(
                        text = "No matching ${selectedCategory.label.lowercase()} models.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    )
                }

                NeonGlassDivider()

                // View more / Show less + live fetch from API key
                val isFetching = fetchingCategory == selectedCategory
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = ScrollableRectMinHeight)
                        .clickable(enabled = !isFetching) {
                            if (!isExpanded) {
                                triggerFetch(selectedCategory)
                            } else {
                                if (selectedCategory == GeminiModelCategory.LIVE) {
                                    expandedLive = false
                                } else {
                                    expandedStatic = false
                                }
                            }
                        }
                        .padding(horizontal = 16.dp)
                        .testTag("gemini_models_view_more_button"),
                ) {
                    if (isFetching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = accent,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Fetching ${selectedCategory.label.lowercase()} models from API key…",
                            style = MaterialTheme.typography.labelLarge,
                            color = accent,
                        )
                    } else {
                        Icon(
                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isExpanded) {
                                "Show less"
                            } else if (fetchedList.isNotEmpty()) {
                                "View more (${fetchedList.size} from key)"
                            } else {
                                "View more (fetch from API key)"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                        )
                        if (isExpanded) {
                            Spacer(Modifier.width(4.dp))
                            IconButton(
                                onClick = { triggerFetch(selectedCategory) },
                                modifier = Modifier.testTag("gemini_models_refresh_button"),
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
            text = if (selectedCategory == GeminiModelCategory.LIVE) {
                "Tap any Live model to select it and test if it connects with your Gemini API key."
            } else {
                "Tap any Static model to select it and send a quick test request with your Gemini API key."
            },
            style = MaterialTheme.typography.bodySmall,
            color = StarlightMuted,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

@Composable
private fun GeminiModelRow(
    option: GeminiModelOption,
    selected: Boolean,
    checking: Boolean,
    checkResult: GeminiModelCheckResult?,
    accent: Color,
    onClick: () -> Unit,
) {
    val rowBg by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.11f) else Color.Transparent,
        animationSpec = tween(180),
        label = "gemini_model_row_bg",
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
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("gemini_model_row_${option.bareId}"),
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
                    imageVector = if (option.category == GeminiModelCategory.LIVE) {
                        Icons.Rounded.Bolt
                    } else {
                        Icons.Rounded.AutoAwesome
                    },
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(17.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = option.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = StarlightWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = option.bareId,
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
                            text = if (option.category == GeminiModelCategory.LIVE) {
                                "Checking Live connection…"
                            } else {
                                "Testing model response…"
                            },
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

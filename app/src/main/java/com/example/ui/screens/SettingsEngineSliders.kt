package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.actionmodels.ActionChoice
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiModelCategory
import com.example.core.live.GeminiModelOption
import com.example.core.offline.OfflineModelSpec
import com.example.data.CatalogModel
import com.example.data.CustomProviderConfig
import com.example.data.FetchedModelsStore
import com.example.ui.EngineMode
import kotlinx.coroutines.launch

/**
 * Interactive sliding pill track supporting both tap and horizontal swipe/drag.
 */
@Composable
internal fun SolarSlidingSegmentTrack(
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelectKey: (String) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = SolarPalette.SolarOrange,
    trackHeight: Dp = 44.dp,
    testTagPrefix: String = "solar_slider",
) {
    if (options.isEmpty()) return
    val selectedIndex = options.indexOfFirst { it.first == selectedKey }.coerceAtLeast(0)
    val trackShape = RoundedCornerShape(13.dp)
    val thumbShape = RoundedCornerShape(10.dp)
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(trackShape)
            .background(SolarPalette.VoidBlack.copy(alpha = 0.72f))
            .border(1.dp, SolarPalette.CardBorder, trackShape)
            .padding(3.dp)
            .testTag("${testTagPrefix}_track"),
    ) {
        val segmentWidth = maxWidth / options.size
        val segmentWidthPx = with(density) { segmentWidth.toPx() }.coerceAtLeast(1f)
        var dragX by remember(options.size) { mutableFloatStateOf(0f) }

        val thumbOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = spring(
                dampingRatio = 0.74f,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "${testTagPrefix}_thumb_offset",
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(options) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset -> dragX = offset.x },
                        onHorizontalDrag = { _, dragAmount ->
                            dragX += dragAmount
                            val targetIdx = (dragX / segmentWidthPx)
                                .toInt()
                                .coerceIn(0, options.lastIndex)
                            val targetKey = options[targetIdx].first
                            if (targetKey != selectedKey) {
                                onSelectKey(targetKey)
                            }
                        },
                    )
                },
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .width(segmentWidth)
                    .height(trackHeight)
                    .clip(thumbShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                accent.copy(alpha = 0.28f),
                                SolarPalette.AmberGlow.copy(alpha = 0.16f),
                            ),
                        ),
                    )
                    .border(1.dp, accent.copy(alpha = 0.85f), thumbShape),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                options.forEach { (key, label) ->
                    val isSelected = key == selectedKey
                    val labelColor by animateColorAsState(
                        targetValue = if (isSelected) SolarPalette.TextWhite else SolarPalette.TextWarmMuted,
                        animationSpec = tween(durationMillis = 180),
                        label = "${testTagPrefix}_label_$key",
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .heightIn(min = trackHeight)
                            .clip(thumbShape)
                            .clickable { onSelectKey(key) }
                            .testTag("${testTagPrefix}_option_$key"),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = labelColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full-width horizontal sliding carousel for the 3 online active engines:
 *   - Gemini 4 Live
 *   - OpenRouter + STT
 *   - Custom AI Provider
 *
 * Each card fits the full available rectangle width, provides a clear `Select >`
 * button (or `Selected` badge when active), supports horizontal swiping, and
 * displays `<` / `>` navigation underneath.
 */
@Composable
internal fun ActiveEngineCarousel(
    activeEngineMode: EngineMode,
    geminiCategory: GeminiModelCategory,
    geminiModelName: String,
    openRouterModelName: String,
    customProviderConfig: CustomProviderConfig,
    onSelectEngineMode: (EngineMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val onlineModes = remember {
        listOf(
            EngineMode.GEMINI_LIVE,
            EngineMode.OPEN_ROUTER,
            EngineMode.CUSTOM_PROVIDER,
        )
    }
    val activeIndex = onlineModes.indexOf(activeEngineMode).coerceAtLeast(0)
    val pagerState = rememberPagerState(
        initialPage = activeIndex,
        pageCount = { onlineModes.size },
    )
    val scope = rememberCoroutineScope()

    LaunchedEffect(activeEngineMode) {
        val target = onlineModes.indexOf(activeEngineMode)
        if (target >= 0 && pagerState.currentPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("active_engine_carousel_pager"),
        ) { page ->
            val mode = onlineModes[page]
            val isActive = mode == activeEngineMode

            val (icon, title, subtitle) = when (mode) {
                EngineMode.GEMINI_LIVE -> Triple(
                    Icons.Rounded.Bolt,
                    EngineMode.GEMINI_LIVE.title,
                    "${geminiCategory.label} · $geminiModelName",
                )
                EngineMode.OPEN_ROUTER -> Triple(
                    Icons.AutoMirrored.Rounded.AltRoute,
                    EngineMode.OPEN_ROUTER.title,
                    "Works with OpenRouter · $openRouterModelName",
                )
                EngineMode.CUSTOM_PROVIDER -> Triple(
                    Icons.Rounded.Public,
                    customProviderConfig.providerName.ifBlank { EngineMode.CUSTOM_PROVIDER.title },
                    if (customProviderConfig.isConfigured) {
                        customProviderConfig.modelId
                    } else {
                        "Configure endpoint in API Setup & Keys"
                    },
                )
                EngineMode.OFFLINE -> Triple(Icons.Rounded.Memory, "Offline", "")
            }

            EngineCarouselCard(
                icon = icon,
                title = title,
                subtitle = subtitle,
                isActive = isActive,
                actionLabel = "Select",
                onActionClick = { onSelectEngineMode(mode) },
                cardTestTag = "active_engine_carousel_card_${mode.wire}",
                checkmarkTestTag = "active_engine_checkmark_${mode.wire}",
                selectedBadgeTestTag = "active_engine_selected_badge_${mode.wire}",
                actionButtonTestTag = "active_engine_select_button_${mode.wire}",
            )
        }

        CarouselArrowBar(
            canGoPrev = pagerState.currentPage > 0,
            canGoNext = pagerState.currentPage < onlineModes.lastIndex,
            onPrev = {
                scope.launch {
                    pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                }
            },
            onNext = {
                scope.launch {
                    pagerState.animateScrollToPage(
                        (pagerState.currentPage + 1).coerceAtMost(onlineModes.lastIndex),
                    )
                }
            },
            prevTestTag = "active_engine_carousel_prev",
            nextTestTag = "active_engine_carousel_next",
        )
    }
}

private sealed interface OfflineCarouselEntry {
    val key: String
    data class DownloadedOrAvailable(
        val spec: OfflineModelSpec,
        val isDownloaded: Boolean,
    ) : OfflineCarouselEntry {
        override val key: String get() = spec.id
    }
    data object FixedRules : OfflineCarouselEntry {
        override val key: String get() = "fixed_rules"
    }
}

/**
 * Full-width horizontal sliding carousel for Offline active engine selection
 * (matching the Online ActiveEngineCarousel geometry, Solar styling, and `<` `>` arrow navigation).
 */
@Composable
internal fun OfflineEngineCarousel(
    availableModels: List<OfflineModelSpec>,
    downloadedModelIds: Set<String>,
    activeModelId: String?,
    onSelectOfflineModel: (String?) -> Unit,
    onOpenModels: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = remember(availableModels, downloadedModelIds) {
        val sorted = availableModels.sortedWith(
            compareByDescending<OfflineModelSpec> { it.id in downloadedModelIds }
                .thenBy { it.minRamGb },
        )
        val downloaded = sorted
            .filter { it.id in downloadedModelIds }
            .map { OfflineCarouselEntry.DownloadedOrAvailable(it, isDownloaded = true) }
        val downloadable = sorted
            .filterNot { it.id in downloadedModelIds }
            .map { OfflineCarouselEntry.DownloadedOrAvailable(it, isDownloaded = false) }
        downloaded + OfflineCarouselEntry.FixedRules + downloadable
    }

    val activeKey = if (activeModelId != null && activeModelId in downloadedModelIds) {
        activeModelId
    } else {
        OfflineCarouselEntry.FixedRules.key
    }
    val activeIndex = entries.indexOfFirst { it.key == activeKey }.coerceAtLeast(0)
    val pagerState = rememberPagerState(
        initialPage = activeIndex,
        pageCount = { entries.size.coerceAtLeast(1) },
    )
    val scope = rememberCoroutineScope()

    LaunchedEffect(activeKey, entries.size) {
        val target = entries.indexOfFirst { it.key == activeKey }
        if (target >= 0 && pagerState.currentPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("offline_engine_carousel_pager"),
        ) { page ->
            when (val entry = entries[page]) {
                is OfflineCarouselEntry.DownloadedOrAvailable -> {
                    val spec = entry.spec
                    val isActive = entry.isDownloaded && spec.id == activeModelId
                    val subtitle = if (entry.isDownloaded) {
                        "Downloaded · ${spec.approxSizeLabel} · On-device"
                    } else {
                        "${spec.approxSizeLabel} · Requires ${spec.minRamGb}GB RAM · Download"
                    }
                    EngineCarouselCard(
                        icon = if (entry.isDownloaded) Icons.Rounded.Memory else Icons.Rounded.Download,
                        title = spec.shortName,
                        subtitle = subtitle,
                        isActive = isActive,
                        actionLabel = if (entry.isDownloaded) "Select" else "Get",
                        onActionClick = {
                            if (entry.isDownloaded) {
                                onSelectOfflineModel(spec.id)
                            } else {
                                onOpenModels()
                            }
                        },
                        cardTestTag = "offline_engine_carousel_card_${spec.id}",
                        checkmarkTestTag = "offline_engine_checkmark_${spec.id}",
                        selectedBadgeTestTag = "offline_engine_selected_badge_${spec.id}",
                        actionButtonTestTag = "offline_engine_select_button_${spec.id}",
                    )
                }

                OfflineCarouselEntry.FixedRules -> {
                    val isActive = activeModelId == null || activeModelId !in downloadedModelIds
                    EngineCarouselCard(
                        icon = Icons.Rounded.Rule,
                        title = "Fixed Rules",
                        subtitle = "Stage 1 · Built-in deterministic actions",
                        isActive = isActive,
                        actionLabel = "Select",
                        onActionClick = { onSelectOfflineModel(null) },
                        cardTestTag = "offline_engine_carousel_card_fixed_rules",
                        checkmarkTestTag = "offline_engine_checkmark_fixed_rules",
                        selectedBadgeTestTag = "offline_engine_selected_badge_fixed_rules",
                        actionButtonTestTag = "offline_engine_select_button_fixed_rules",
                    )
                }
            }
        }

        if (entries.size > 1) {
            CarouselArrowBar(
                canGoPrev = pagerState.currentPage > 0,
                canGoNext = pagerState.currentPage < entries.lastIndex,
                onPrev = {
                    scope.launch {
                        pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                    }
                },
                onNext = {
                    scope.launch {
                        pagerState.animateScrollToPage(
                            (pagerState.currentPage + 1).coerceAtMost(entries.lastIndex),
                        )
                    }
                },
                prevTestTag = "offline_engine_carousel_prev",
                nextTestTag = "offline_engine_carousel_next",
            )
        }
    }
}

@Composable
private fun EngineCarouselCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isActive: Boolean,
    actionLabel: String,
    onActionClick: () -> Unit,
    cardTestTag: String,
    checkmarkTestTag: String,
    selectedBadgeTestTag: String,
    actionButtonTestTag: String,
) {
    SolarGlassCard(
        cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
        accent = if (isActive) SolarPalette.SolarOrange else SolarPalette.AmberGlow,
        highlighted = isActive,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(cardTestTag),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 84.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Box(modifier = Modifier.size(46.dp)) {
                Box(modifier = Modifier.align(Alignment.Center)) {
                    SolarIconBadge(
                        icon = icon,
                        accent = if (isActive) SolarPalette.SolarOrange else SolarPalette.AmberGlow,
                        size = 42.dp,
                        iconSize = 22.dp,
                    )
                }
                if (isActive) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(SolarPalette.ReadyGreen)
                            .border(1.5.dp, SolarPalette.VoidBlack, CircleShape)
                            .testTag(checkmarkTestTag),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "$title selected",
                            tint = SolarPalette.VoidBlack,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = SolarPalette.TextWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = SolarPalette.TextWarmMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isActive) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(SolarPalette.ReadyGreen.copy(alpha = 0.16f))
                        .border(
                            width = 1.2.dp,
                            color = SolarPalette.ReadyGreen.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                        .testTag(selectedBadgeTestTag),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = SolarPalette.ReadyGreen,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Selected",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = SolarPalette.ReadyGreen,
                        maxLines = 1,
                    )
                }
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onActionClick)
                        .testTag(actionButtonTestTag),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        SolarPalette.SolarOrange.copy(alpha = 0.28f),
                                        SolarPalette.AmberGlow.copy(alpha = 0.16f),
                                    ),
                                ),
                            )
                            .border(
                                width = 1.2.dp,
                                color = SolarPalette.SolarOrange.copy(alpha = 0.9f),
                                shape = RoundedCornerShape(999.dp),
                            )
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = SolarPalette.TextWhite,
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "$actionLabel $title",
                            tint = SolarPalette.AmberGlow,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CarouselArrowBar(
    canGoPrev: Boolean,
    canGoNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    prevTestTag: String,
    nextTestTag: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth(),
    ) {
        IconButton(
            onClick = onPrev,
            enabled = canGoPrev,
            modifier = Modifier.testTag(prevTestTag),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SolarPalette.CardSurfaceElevated.copy(alpha = if (canGoPrev) 1f else 0.45f))
                    .border(
                        width = 1.dp,
                        color = if (canGoPrev) SolarPalette.CardBorder else SolarPalette.CardBorder.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(10.dp),
                    ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = "Previous engine",
                    tint = if (canGoPrev) SolarPalette.AmberGlow else SolarPalette.TextDim.copy(alpha = 0.4f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        IconButton(
            onClick = onNext,
            enabled = canGoNext,
            modifier = Modifier.testTag(nextTestTag),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SolarPalette.CardSurfaceElevated.copy(alpha = if (canGoNext) 1f else 0.45f))
                    .border(
                        width = 1.dp,
                        color = if (canGoNext) SolarPalette.CardBorder else SolarPalette.CardBorder.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(10.dp),
                    ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = "Next engine",
                    tint = if (canGoNext) SolarPalette.AmberGlow else SolarPalette.TextDim.copy(alpha = 0.4f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * Interactive selection-only options slider inside Settings -> Active Engine (Online mode).
 * Selects active category/models for the selected online engine; API key configuration
 * lives centrally inside EngineSetupScreen ("API Setup & Keys").
 */
@Composable
internal fun OnlineEngineOptionsSlider(
    engineMode: EngineMode,
    geminiCategory: GeminiModelCategory,
    selectedGeminiLiveModel: String,
    selectedGeminiStaticModel: String,
    selectedActionChoice: ActionChoice,
    openRouterModels: List<CatalogModel>,
    openRouterFavorites: Set<String>,
    customProviderConfig: CustomProviderConfig,
    onSelectGeminiCategory: (GeminiModelCategory) -> Unit,
    onSelectGeminiLiveModel: (String) -> Unit,
    onSelectGeminiStaticModel: (String) -> Unit,
    onSelectActionChoice: (ActionChoice) -> Unit,
    onOpenEngineSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
    ) {
        when (engineMode) {
            EngineMode.GEMINI_LIVE -> {
                Text(
                    text = "GEMINI MODE & MODEL OPTIONS",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp,
                    color = SolarPalette.TextDim,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )

                SolarSlidingSegmentTrack(
                    options = listOf(
                        GeminiModelCategory.LIVE.wire to "Live Audio",
                        GeminiModelCategory.STATIC.wire to "Static Vision",
                    ),
                    selectedKey = geminiCategory.wire,
                    onSelectKey = { wire ->
                        onSelectGeminiCategory(GeminiModelCategory.fromWire(wire))
                    },
                    accent = SolarPalette.SolarOrange,
                    trackHeight = 42.dp,
                    testTagPrefix = "online_gemini_category_slider",
                    modifier = Modifier.padding(horizontal = 12.dp),
                )

                val selectedRaw = if (geminiCategory == GeminiModelCategory.LIVE) {
                    selectedGeminiLiveModel
                } else {
                    selectedGeminiStaticModel
                }
                val selectedBare = GeminiModelCatalog.bareId(selectedRaw)
                val geminiOptions: List<GeminiModelOption> = remember(context, geminiCategory, selectedBare) {
                    val defaults = GeminiModelCatalog.defaultsFor(geminiCategory)
                    val fetched = FetchedModelsStore.getGeminiModels(context, geminiCategory)
                    val merged = LinkedHashMap<String, GeminiModelOption>()
                    defaults.forEach { merged[it.bareId] = it }
                    fetched.forEach { opt -> merged.putIfAbsent(opt.bareId, opt) }
                    if (selectedBare.isNotBlank() && !merged.containsKey(selectedBare)) {
                        merged[selectedBare] = GeminiModelOption(
                            id = selectedRaw,
                            displayName = GeminiModelCatalog.displayNameFor(selectedRaw, geminiCategory),
                            description = "Selected model",
                            category = geminiCategory,
                        )
                    }
                    val all = merged.values.toList()
                    val active = all.firstOrNull { it.bareId == selectedBare }
                    if (active != null) listOf(active) + all.filterNot { it.bareId == selectedBare } else all
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("online_gemini_options_slider"),
                ) {
                    items(geminiOptions, key = { it.bareId }) { option ->
                        val selected = option.bareId == selectedBare
                        EngineSliderOptionPill(
                            icon = if (geminiCategory == GeminiModelCategory.LIVE) Icons.Rounded.Bolt else Icons.Rounded.AutoAwesome,
                            title = option.displayName,
                            status = if (selected) "Selected" else geminiCategory.label,
                            selected = selected,
                            accent = if (selected) SolarPalette.SolarOrange else SolarPalette.AmberGlow,
                            onClick = {
                                if (geminiCategory == GeminiModelCategory.LIVE) {
                                    onSelectGeminiLiveModel(option.id)
                                } else {
                                    onSelectGeminiStaticModel(option.id)
                                }
                            },
                            testTag = "online_engine_option_gemini_${option.bareId}",
                        )
                    }
                }
            }

            EngineMode.OPEN_ROUTER -> {
                Text(
                    text = "OPENROUTER MODEL OPTIONS",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp,
                    color = SolarPalette.TextDim,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )

                val orderedModels = remember(openRouterModels, openRouterFavorites, selectedActionChoice.id) {
                    val active = openRouterModels.firstOrNull { it.id == selectedActionChoice.id }
                    val pinned = openRouterModels.filter { it.id in openRouterFavorites && it.id != selectedActionChoice.id }
                    val rest = openRouterModels.filterNot { it.id == selectedActionChoice.id || it.id in openRouterFavorites }
                    listOfNotNull(active) + pinned + rest
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("online_openrouter_options_slider"),
                ) {
                    items(orderedModels, key = { it.id }) { model ->
                        val selected = model.id == selectedActionChoice.id
                        EngineSliderOptionPill(
                            icon = Icons.Rounded.AutoAwesome,
                            title = model.name,
                            status = if (selected) "Selected" else model.provider,
                            selected = selected,
                            accent = if (selected) SolarPalette.SolarOrange else SolarPalette.AmberGlow,
                            onClick = { onSelectActionChoice(ActionChoice(id = model.id)) },
                            testTag = "online_engine_option_or_${model.id.replace('/', '_')}",
                        )
                    }
                }
            }

            EngineMode.CUSTOM_PROVIDER -> {
                Text(
                    text = "CUSTOM SERVER OPTIONS",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp,
                    color = SolarPalette.TextDim,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("online_custom_options_slider"),
                ) {
                    if (customProviderConfig.isConfigured && customProviderConfig.modelId.isNotBlank()) {
                        item(key = "custom_active_model") {
                            EngineSliderOptionPill(
                                icon = Icons.Rounded.Bolt,
                                title = customProviderConfig.modelId,
                                status = customProviderConfig.providerName.ifBlank { "Selected" },
                                selected = true,
                                accent = SolarPalette.SolarOrange,
                                onClick = {},
                                testTag = "online_engine_option_custom_active",
                            )
                        }
                    } else {
                        item(key = "custom_open_api_setup") {
                            EngineSliderOptionPill(
                                icon = Icons.Rounded.Key,
                                title = "Not Configured",
                                status = "Open API Setup",
                                selected = false,
                                accent = SolarPalette.AmberGlow,
                                onClick = onOpenEngineSetup,
                                testTag = "online_engine_option_custom_setup",
                            )
                        }
                    }
                }
            }

            EngineMode.OFFLINE -> Unit
        }
    }
}

/**
 * Interactive options slider inside Settings -> Active Engine (Offline mode).
 * Mirrors OnlineEngineOptionsSlider's Solar styling so Online and Offline look identical.
 */
@Composable
internal fun OfflineEngineOptionsSlider(
    availableModels: List<OfflineModelSpec>,
    downloadedModelIds: Set<String>,
    activeModelId: String?,
    onSelectOfflineModel: (String?) -> Unit,
    onOpenModels: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val orderedModels = remember(availableModels, downloadedModelIds, activeModelId) {
        availableModels.sortedWith(
            compareByDescending<OfflineModelSpec> { it.id == activeModelId && it.id in downloadedModelIds }
                .thenByDescending { it.id in downloadedModelIds }
                .thenBy { it.minRamGb },
        )
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
    ) {
        Text(
            text = "OFFLINE ENGINE OPTIONS",
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.1.sp,
            color = SolarPalette.TextDim,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("offline_active_engine_options_slider"),
        ) {
            items(orderedModels, key = { it.id }) { spec ->
                val isDownloaded = spec.id in downloadedModelIds
                val isSelected = isDownloaded && spec.id == activeModelId
                EngineSliderOptionPill(
                    icon = if (isDownloaded) Icons.Rounded.Memory else Icons.Rounded.Download,
                    title = spec.shortName,
                    status = when {
                        isSelected -> "Selected"
                        isDownloaded -> "Ready"
                        else -> "${spec.approxSizeLabel} · Get"
                    },
                    selected = isSelected,
                    accent = if (isSelected) SolarPalette.SolarOrange else SolarPalette.AmberGlow,
                    onClick = {
                        if (isDownloaded) {
                            onSelectOfflineModel(spec.id)
                        } else {
                            onOpenModels()
                        }
                    },
                    testTag = "offline_engine_option_${spec.id}",
                )
            }

            item(key = "offline_fixed_rules") {
                val rulesOnlyActive = downloadedModelIds.isEmpty() || activeModelId == null || activeModelId !in downloadedModelIds
                EngineSliderOptionPill(
                    icon = Icons.Rounded.Rule,
                    title = "Fixed Rules",
                    status = if (rulesOnlyActive) "Selected" else "Stage 1 · Built-in",
                    selected = rulesOnlyActive,
                    accent = if (rulesOnlyActive) SolarPalette.SolarOrange else SolarPalette.AmberGlow,
                    onClick = { onSelectOfflineModel(null) },
                    testTag = "offline_engine_option_fixed_rules",
                )
            }
        }
    }
}

@Composable
private fun EngineSliderOptionPill(
    icon: ImageVector,
    title: String,
    status: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
) {
    val bgBrush = Brush.horizontalGradient(
        if (selected) {
            listOf(
                accent.copy(alpha = 0.24f),
                SolarPalette.CardSurfaceElevated,
            )
        } else {
            listOf(
                SolarPalette.VoidBlack.copy(alpha = 0.72f),
                SolarPalette.VoidBlack.copy(alpha = 0.56f),
            )
        },
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.9f) else SolarPalette.CardBorder,
        animationSpec = tween(durationMillis = 180),
        label = "slider_pill_border_$testTag",
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(bgBrush)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(testTag),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) accent else SolarPalette.TextWarmMuted,
            modifier = Modifier.size(17.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) SolarPalette.TextWhite else SolarPalette.TextWarmMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = status,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) accent else SolarPalette.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(accent),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "$title active",
                    tint = SolarPalette.VoidBlack,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

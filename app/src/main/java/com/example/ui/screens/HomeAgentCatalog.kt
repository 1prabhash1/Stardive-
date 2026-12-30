package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.protocol.AgentPhase
import com.example.data.GitHubAgentRepository
import com.example.data.SavedRemoteAgent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal enum class HomeAgentColor(
    val id: String,
    val label: String,
    val swatchColor: Color,
    val highlightColor: Color,
    val spriteColorKey: String,
) {
    AUTO(
        id = "auto",
        label = "Multicolour",
        swatchColor = Color(0xFF66E0FF),
        highlightColor = Color(0xFFE1CEFF),
        spriteColorKey = "cyan",
    ),
    AMBER(
        id = "amber",
        label = "Amber",
        swatchColor = Color(0xFFFF8800),
        highlightColor = Color(0xFFFFD070),
        spriteColorKey = "amber",
    ),
    CYAN(
        id = "cyan",
        label = "Cyan",
        swatchColor = Color(0xFF66E0FF),
        highlightColor = Color(0xFFC2F3FF),
        spriteColorKey = "cyan",
    ),
    EMERALD(
        id = "emerald",
        label = "Emerald",
        swatchColor = Color(0xFF4FF0B5),
        highlightColor = Color(0xFFC4FFE9),
        spriteColorKey = "emerald",
    ),
    VIOLET(
        id = "violet",
        label = "Violet",
        swatchColor = Color(0xFFA970FF),
        highlightColor = Color(0xFFE1CEFF),
        spriteColorKey = "violet",
    ),
    CORAL(
        id = "coral",
        label = "Coral",
        swatchColor = Color(0xFFFF5E6C),
        highlightColor = Color(0xFFFFC5CA),
        spriteColorKey = "coral",
    );

    companion object {
        fun byId(id: String?): HomeAgentColor =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

internal enum class HomeAgentMood(val suffix: String, val label: String) {
    IDLE("idle", "Idle"),
    LISTENING("listening", "Listening"),
    THINKING("thinking", "Thinking"),
    COMPUTER_TASKS("working_tasks", "Working Tasks"),
    SPEAKING("speaking", "Speaking"),
    SUCCESS("success", "Success"),
    ALERT_RETRY("trying", "Trying"),
}

private val MULTICOLOUR_IDLE_KEYS = listOf("cyan", "violet", "emerald", "amber")
private val MULTICOLOUR_IDLE_COLORS = listOf(
    Color(0xFF66E0FF), // Cosmic Cyan
    Color(0xFFA970FF), // Aurora Violet
    Color(0xFF4FF0B5), // Emerald Plasma
    Color(0xFFFFCA58), // Warm Solar Amber
)

internal fun autoSpriteColorKeyFor(
    mood: HomeAgentMood,
    selectedColor: HomeAgentColor,
    idleCycleStep: Int = 0,
    nativeIdleOffset: Int = 0,
): String {
    if (selectedColor != HomeAgentColor.AUTO) return selectedColor.spriteColorKey
    return when (mood) {
        HomeAgentMood.IDLE -> {
            val idx = (idleCycleStep + nativeIdleOffset).mod(MULTICOLOUR_IDLE_KEYS.size)
            MULTICOLOUR_IDLE_KEYS[idx]
        }
        HomeAgentMood.LISTENING -> "amber"
        HomeAgentMood.THINKING -> "violet"
        HomeAgentMood.COMPUTER_TASKS -> "cyan"
        HomeAgentMood.SPEAKING -> "cyan"
        HomeAgentMood.SUCCESS -> "emerald"
        HomeAgentMood.ALERT_RETRY -> "coral"
    }
}

internal fun workEmissiveColor(
    agentId: String,
    mood: HomeAgentMood,
    selectedColor: HomeAgentColor,
    idleCycleStep: Int = 0,
): Color {
    if (selectedColor != HomeAgentColor.AUTO) return selectedColor.swatchColor
    val nativeOffset = when (agentId) {
        HomeAgentCatalog.AGENT_KAIRO -> 3 // starts Amber, then cycles Cyan -> Violet -> Emerald
        HomeAgentCatalog.AGENT_MODEL_C -> 1 // starts Violet, then cycles Emerald -> Amber -> Cyan
        else -> 0 // Nova / Astra start Cyan, then cycle Violet -> Emerald -> Amber
    }
    return when (mood) {
        HomeAgentMood.IDLE -> MULTICOLOUR_IDLE_COLORS[(idleCycleStep + nativeOffset).mod(MULTICOLOUR_IDLE_COLORS.size)]
        HomeAgentMood.LISTENING -> Color(0xFFFFCA58)
        HomeAgentMood.THINKING -> Color(0xFFA970FF)
        HomeAgentMood.COMPUTER_TASKS -> Color(0xFF00E5FF)
        HomeAgentMood.SPEAKING -> Color(0xFF66E0FF)
        HomeAgentMood.SUCCESS -> Color(0xFF4FF0B5)
        HomeAgentMood.ALERT_RETRY -> Color(0xFFFF5E6C)
    }
}

internal data class HomeAgentSpec(
    val id: String,
    val displayName: String,
    val remoteAgent: SavedRemoteAgent? = null,
)

internal object HomeAgentCatalog {
    const val AGENT_KAIRO = "kairo"
    const val AGENT_MODEL_C = "model_c"
    const val AGENT_NOVA = "nova"
    const val AGENT_COMPANION = "droid"

    val agents: List<HomeAgentSpec> = listOf(
        HomeAgentSpec(
            id = AGENT_KAIRO,
            displayName = "Kairo 3D",
        ),
        HomeAgentSpec(
            id = AGENT_MODEL_C,
            displayName = "Model C 3D",
        ),
        HomeAgentSpec(
            id = AGENT_NOVA,
            displayName = "Nova 3D",
        ),
        HomeAgentSpec(
            id = AGENT_COMPANION,
            displayName = "Astra 3D",
        ),
    )

    fun allAgents(remoteAgents: List<SavedRemoteAgent>): List<HomeAgentSpec> =
        agents + remoteAgents.map { remote ->
            HomeAgentSpec(
                id = remote.id,
                displayName = remote.name,
                remoteAgent = remote,
            )
        }

    fun byId(id: String?, remoteAgents: List<SavedRemoteAgent> = emptyList()): HomeAgentSpec =
        allAgents(remoteAgents).firstOrNull { it.id == id } ?: agents.first()

    fun indexOf(id: String?, remoteAgents: List<SavedRemoteAgent> = emptyList()): Int =
        allAgents(remoteAgents).indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: 0
}

internal object HomeAgentStore {
    private const val PREFS_NAME = "stardive_home_agent"
    private const val KEY_SELECTED_ID = "selected_agent_id"
    private const val KEY_SELECTED_COLOR = "selected_agent_color"
    private const val DEFAULT_ID = HomeAgentCatalog.AGENT_KAIRO
    private const val DEFAULT_COLOR = "auto"

    fun loadSelectedId(context: Context): String {
        GitHubAgentRepository.ensureLoaded(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_SELECTED_ID, DEFAULT_ID)
        return HomeAgentCatalog.byId(saved, GitHubAgentRepository.state.value.remoteAgents).id
    }

    fun saveSelectedId(context: Context, agentId: String) {
        GitHubAgentRepository.ensureLoaded(context)
        val valid = HomeAgentCatalog.byId(agentId, GitHubAgentRepository.state.value.remoteAgents).id
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_ID, valid)
            .apply()
    }

    fun loadSelectedColor(context: Context): HomeAgentColor {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_SELECTED_COLOR, DEFAULT_COLOR)
        return HomeAgentColor.byId(saved)
    }

    fun saveSelectedColor(context: Context, color: HomeAgentColor) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_COLOR, color.id)
            .apply()
    }
}

private val COMPUTER_TASK_LABEL_HINTS = listOf(
    "tapping", "typing", "opening", "scrolling", "swiping", "taking action",
    "running", "executing", "loading website", "continuing", "performing", "clicking",
)

internal fun resolveAgentMood(
    activeSession: Boolean,
    isRunning: Boolean,
    phase: AgentPhase,
    statusLabel: String,
    assistantCaption: String,
    audioLevel: Float,
    postOutcomeMood: HomeAgentMood? = null,
): HomeAgentMood {
    if (!activeSession && !isRunning) {
        return postOutcomeMood ?: HomeAgentMood.IDLE
    }
    if (phase == AgentPhase.DONE) return HomeAgentMood.SUCCESS
    if (phase == AgentPhase.ERROR || phase == AgentPhase.CONFIRMING) return HomeAgentMood.ALERT_RETRY
    if (phase == AgentPhase.ACTING) return HomeAgentMood.COMPUTER_TASKS

    val lowerLabel = statusLabel.lowercase()
    if (COMPUTER_TASK_LABEL_HINTS.any { lowerLabel.contains(it) }) {
        return HomeAgentMood.COMPUTER_TASKS
    }
    if (isRunning && (assistantCaption.isNotBlank() || (phase != AgentPhase.LISTENING && audioLevel > 0.25f))) {
        return HomeAgentMood.SPEAKING
    }
    if (phase == AgentPhase.THINKING) return HomeAgentMood.THINKING
    return HomeAgentMood.LISTENING
}

/**
 * Bounded LRU cache for 7-pose sprite sheets:
 * - Built-in assets under assets/agents/<agentFolder>/<color>/<mood>.png
 * - Fetched GitHub agents cached under filesDir/github_agents/<id>/<color_or_default>/<mood>.png
 */
internal object HomeAgentSpriteCache {
    private const val MAX_ENTRIES = 64
    private val cache = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    private fun spriteKey(
        agentId: String,
        agentFolder: String,
        colorKey: String,
        mood: HomeAgentMood,
        isRemote: Boolean,
    ): String = if (isRemote) {
        "gh:$agentId:$colorKey:${mood.suffix}"
    } else {
        "agents/$agentFolder/$colorKey/${mood.suffix}.png"
    }

    fun getCached(
        agentFolder: String,
        colorKey: String,
        mood: HomeAgentMood,
        remoteAgentId: String? = null,
    ): ImageBitmap? = synchronized(cache) {
        cache[spriteKey(remoteAgentId ?: agentFolder, agentFolder, colorKey, mood, remoteAgentId != null)]
    }

    suspend fun load(
        context: Context,
        agentFolder: String,
        colorKey: String,
        mood: HomeAgentMood,
        remoteAgentId: String? = null,
    ): ImageBitmap? {
        val key = spriteKey(remoteAgentId ?: agentFolder, agentFolder, colorKey, mood, remoteAgentId != null)
        synchronized(cache) { cache[key] }?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inScaled = false
                }
                val decoded = if (remoteAgentId != null) {
                    val file = GitHubAgentRepository.spriteFile(
                        context = context,
                        agentId = remoteAgentId.removePrefix("gh_"),
                        colorKey = colorKey,
                        moodSuffix = mood.suffix,
                    ) ?: return@withContext null
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                } else {
                    context.assets.open(key).use { stream ->
                        BitmapFactory.decodeStream(stream, null, opts)
                    }
                } ?: return@withContext null
                val img = decoded.asImageBitmap()
                synchronized(cache) { cache[key] = img }
                img
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/**
 * Unified 3D agent renderer:
 * - "kairo": Ringless burnished-copper & molten-amber Kairo orb bot (7 states, no orbital ring)
 * - "model_c": Translucent quantum-visor companion with circuit lines, chest core & hover ring (7 states)
 * - "droid": Procedural articulated 3D Companion Robot
 * - "gh_*": User-fetched GitHub companion character sprites with full 3D hover, blinks & glow
 */
@Composable
internal fun LiveAgentSprite(
    agentId: String,
    color: HomeAgentColor,
    mood: HomeAgentMood,
    isActive: Boolean,
    audioLevel: Float = 0f,
    idleCycleStep: Int = 0,
    remoteAgent: SavedRemoteAgent? = null,
    modifier: Modifier = Modifier,
) {
    val emissiveColor = workEmissiveColor(agentId, mood, color, idleCycleStep)

    when {
        remoteAgent != null -> {
            val resolvedColor = autoSpriteColorKeyFor(
                mood = mood,
                selectedColor = color,
                idleCycleStep = idleCycleStep,
                nativeIdleOffset = 0,
            )
            SpriteBacked3DCharacter(
                agentFolder = remoteAgent.id,
                colorKey = resolvedColor,
                color = color,
                mood = mood,
                emissiveTargetColor = emissiveColor,
                isActive = isActive,
                audioLevel = audioLevel,
                contentLabel = remoteAgent.name,
                remoteAgent = remoteAgent,
                modifier = modifier,
            )
        }
        agentId == HomeAgentCatalog.AGENT_COMPANION -> {
            CompanionBot3DCanvas(
                mood = mood,
                emissiveTargetColor = emissiveColor,
                isActive = isActive,
                audioLevel = audioLevel,
                modifier = modifier,
            )
        }
        agentId == HomeAgentCatalog.AGENT_NOVA -> {
            SpriteBacked3DCharacter(
                agentFolder = "nova",
                colorKey = autoSpriteColorKeyFor(mood, color, idleCycleStep, nativeIdleOffset = 0),
                color = color,
                mood = mood,
                emissiveTargetColor = emissiveColor,
                isActive = isActive,
                audioLevel = audioLevel,
                contentLabel = "Nova",
                modifier = modifier,
            )
        }
        agentId == HomeAgentCatalog.AGENT_MODEL_C -> {
            SpriteBacked3DCharacter(
                agentFolder = "model_c",
                colorKey = autoSpriteColorKeyFor(mood, color, idleCycleStep, nativeIdleOffset = 1),
                color = color,
                mood = mood,
                emissiveTargetColor = emissiveColor,
                isActive = isActive,
                audioLevel = audioLevel,
                contentLabel = "Model C",
                modifier = modifier,
            )
        }
        else -> {
            SpriteBacked3DCharacter(
                agentFolder = "kairo",
                colorKey = autoSpriteColorKeyFor(mood, color, idleCycleStep, nativeIdleOffset = 3),
                color = color,
                mood = mood,
                emissiveTargetColor = emissiveColor,
                isActive = isActive,
                audioLevel = audioLevel,
                contentLabel = "Kairo",
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun SpriteBacked3DCharacter(
    agentFolder: String,
    colorKey: String,
    color: HomeAgentColor,
    mood: HomeAgentMood,
    emissiveTargetColor: Color,
    isActive: Boolean,
    audioLevel: Float,
    contentLabel: String,
    remoteAgent: SavedRemoteAgent? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val remoteId = remoteAgent?.id

    val idleFallback by produceState<ImageBitmap?>(
        initialValue = HomeAgentSpriteCache.getCached(agentFolder, colorKey, HomeAgentMood.IDLE, remoteId),
        key1 = agentFolder,
        key2 = colorKey,
        key3 = remoteId,
    ) {
        value = HomeAgentSpriteCache.load(context, agentFolder, colorKey, HomeAgentMood.IDLE, remoteId)
    }

    val emissive by animateColorAsState(
        targetValue = emissiveTargetColor,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "${agentFolder}_emissive_color",
    )

    val colorSpin = remember(agentFolder) { Animatable(0f) }
    var firstRender by remember(agentFolder) { mutableStateOf(true) }
    LaunchedEffect(color) {
        if (firstRender) {
            firstRender = false
        } else {
            colorSpin.snapTo(0f)
            colorSpin.animateTo(360f, spring(dampingRatio = 0.72f, stiffness = 280f))
            colorSpin.snapTo(0f)
        }
    }

    val infinite = rememberInfiniteTransition(label = "${agentFolder}_3d_loop")
    val phaseRad by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(3000, easing = LinearEasing), RepeatMode.Restart),
        label = "${agentFolder}_3d_phase",
    )
    val breath by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1450, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "${agentFolder}_3d_breath",
    )

    val smoothedAudio by animateFloatAsState(
        targetValue = if (isActive) audioLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(90),
        label = "${agentFolder}_audio_smooth",
    )
    val moodScale by animateFloatAsState(
        targetValue = when (mood) {
            HomeAgentMood.IDLE -> 1.0f
            HomeAgentMood.LISTENING -> 1.03f + smoothedAudio * 0.04f
            HomeAgentMood.THINKING -> 1.01f
            HomeAgentMood.COMPUTER_TASKS -> 1.04f
            HomeAgentMood.SPEAKING -> 1.02f + smoothedAudio * 0.07f
            HomeAgentMood.SUCCESS -> 1.07f
            HomeAgentMood.ALERT_RETRY -> 1.03f
        },
        animationSpec = tween(340, easing = FastOutSlowInEasing),
        label = "${agentFolder}_mood_scale",
    )

    val blinkProgress = rememberNaturalBlinkProgress(enabled = isActive)
    val happyCycle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "${agentFolder}_happy_cycle",
    )
    val slightHappyWeight by animateFloatAsState(
        targetValue = if (mood == HomeAgentMood.IDLE && isActive) {
            ((happyCycle - 0.35f) / 0.65f).coerceIn(0f, 1f)
        } else {
            0f
        },
        animationSpec = tween(550, easing = FastOutSlowInEasing),
        label = "${agentFolder}_slight_happy_weight",
    )

    val rotY = if (!isActive) 0f else when (mood) {
        HomeAgentMood.IDLE -> sin(phaseRad) * 6f
        HomeAgentMood.LISTENING -> -8f + sin(phaseRad) * 5f
        HomeAgentMood.THINKING -> 8f + sin(phaseRad) * 7f
        HomeAgentMood.COMPUTER_TASKS -> -6f + sin(phaseRad * 1.5f) * 4f
        HomeAgentMood.SPEAKING -> sin(phaseRad * 2f) * 7f
        HomeAgentMood.SUCCESS -> sin(phaseRad * 2f) * 9f
        HomeAgentMood.ALERT_RETRY -> sin(phaseRad * 2.2f) * 7f
    }
    val rotX = if (!isActive) 0f else when (mood) {
        HomeAgentMood.IDLE -> cos(phaseRad) * 4f - slightHappyWeight * 2.2f
        HomeAgentMood.LISTENING -> 6f + cos(phaseRad) * 3f
        HomeAgentMood.THINKING -> -5f + cos(phaseRad) * 4f
        HomeAgentMood.COMPUTER_TASKS -> 7f + cos(phaseRad * 2f) * 3f
        HomeAgentMood.SPEAKING -> (breath - 0.5f) * 8f
        HomeAgentMood.SUCCESS -> -6f + breath * 5f
        HomeAgentMood.ALERT_RETRY -> 9f + breath * 4f
    }
    val rotZ = if (!isActive) 0f else when (mood) {
        HomeAgentMood.LISTENING -> -4f + sin(phaseRad) * 2f
        HomeAgentMood.THINKING -> 3f + cos(phaseRad) * 2f
        else -> sin(phaseRad) * 1.8f + slightHappyWeight * 1.5f
    }
    val bobYDp = if (!isActive) 0f else when (mood) {
        HomeAgentMood.SUCCESS -> -4f - breath * 4f
        HomeAgentMood.SPEAKING -> -breath * 4f
        else -> sin(phaseRad) * 3.5f - slightHappyWeight * 1.5f
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier,
    ) {
        if (isActive) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val minSide = size.minDimension
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            emissive.copy(alpha = 0.16f + 0.06f * breath),
                            Color.Transparent,
                        ),
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = minSide * 0.46f,
                    ),
                    radius = minSide * 0.46f,
                    center = Offset(size.width / 2f, size.height / 2f),
                )
            }
        }

        AnimatedContent(
            targetState = Pair(colorKey, mood),
            transitionSpec = {
                (fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                    scaleIn(
                        initialScale = 0.90f,
                        animationSpec = spring(dampingRatio = 0.74f, stiffness = 360f),
                    )) togetherWith
                    (fadeOut(tween(180)) + scaleOut(targetScale = 0.92f))
            },
            label = "${agentFolder}_pose_transition",
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    cameraDistance = 14f * density
                    rotationY = rotY + colorSpin.value
                    rotationX = rotX
                    rotationZ = rotZ
                    translationY = bobYDp * density
                    scaleX = moodScale
                    scaleY = moodScale
                },
        ) { (targetKey, targetMood) ->
            val bitmap by produceState<ImageBitmap?>(
                initialValue = HomeAgentSpriteCache.getCached(agentFolder, targetKey, targetMood, remoteId) ?: idleFallback,
                key1 = agentFolder,
                key2 = targetKey,
                key3 = targetMood,
            ) {
                value = HomeAgentSpriteCache.load(context, agentFolder, targetKey, targetMood, remoteId) ?: idleFallback
            }
            Box(modifier = Modifier.fillMaxSize()) {
                val img = bitmap ?: idleFallback
                if (img != null) {
                    Image(
                        bitmap = img,
                        contentDescription = "$contentLabel ${targetMood.label}",
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (isActive) {
                    SpriteFacialExpressionOverlay(
                        agentFolder = agentFolder,
                        mood = targetMood,
                        emissive = emissive,
                        blinkProgress = blinkProgress,
                        slightHappyWeight = if (targetMood == HomeAgentMood.IDLE) slightHappyWeight else 0f,
                        remoteAgent = remoteAgent,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

private data class VisorEyeAnchors(
    val leftEyeX: Float,
    val leftEyeY: Float,
    val rightEyeX: Float,
    val rightEyeY: Float,
    val eyeW: Float,
    val eyeH: Float,
    val mouthX: Float? = null,
    val mouthY: Float? = null,
    val allowBlink: Boolean = true,
)

private fun anchorsForSprite(
    agentFolder: String,
    mood: HomeAgentMood,
    remoteAgent: SavedRemoteAgent? = null,
): VisorEyeAnchors {
    if (remoteAgent != null) {
        val e = remoteAgent.eyes
        return VisorEyeAnchors(
            leftEyeX = e.leftX,
            leftEyeY = e.leftY,
            rightEyeX = e.rightX,
            rightEyeY = e.rightY,
            eyeW = e.eyeW,
            eyeH = e.eyeH,
            mouthX = e.mouthX,
            mouthY = e.mouthY,
            allowBlink = e.allowBlink && mood != HomeAgentMood.SPEAKING,
        )
    }
    return when (agentFolder) {
        "nova" -> when (mood) {
            HomeAgentMood.IDLE -> VisorEyeAnchors(0.484f, 0.266f, 0.646f, 0.269f, 0.076f, 0.088f, 0.569f, 0.340f)
            HomeAgentMood.LISTENING -> VisorEyeAnchors(0.508f, 0.260f, 0.678f, 0.291f, 0.088f, 0.088f)
            HomeAgentMood.THINKING -> VisorEyeAnchors(0.432f, 0.262f, 0.569f, 0.242f, 0.078f, 0.088f)
            HomeAgentMood.COMPUTER_TASKS -> VisorEyeAnchors(0.422f, 0.299f, 0.552f, 0.301f, 0.074f, 0.088f)
            HomeAgentMood.SPEAKING -> VisorEyeAnchors(0.415f, 0.262f, 0.591f, 0.260f, 0.076f, 0.088f)
            HomeAgentMood.SUCCESS -> VisorEyeAnchors(0.439f, 0.251f, 0.589f, 0.249f, 0.072f, 0.052f)
            HomeAgentMood.ALERT_RETRY -> VisorEyeAnchors(0.511f, 0.300f, 0.614f, 0.316f, 0.076f, 0.068f, allowBlink = false)
        }
        "model_c" -> when (mood) {
            HomeAgentMood.IDLE -> VisorEyeAnchors(0.542f, 0.312f, 0.648f, 0.312f, 0.068f, 0.056f, 0.595f, 0.366f)
            HomeAgentMood.LISTENING -> VisorEyeAnchors(0.518f, 0.306f, 0.632f, 0.320f, 0.072f, 0.054f)
            HomeAgentMood.THINKING -> VisorEyeAnchors(0.495f, 0.310f, 0.605f, 0.296f, 0.066f, 0.052f)
            HomeAgentMood.COMPUTER_TASKS -> VisorEyeAnchors(0.420f, 0.320f, 0.525f, 0.320f, 0.068f, 0.054f)
            HomeAgentMood.SUCCESS -> VisorEyeAnchors(0.466f, 0.354f, 0.580f, 0.354f, 0.074f, 0.048f)
            HomeAgentMood.SPEAKING -> VisorEyeAnchors(0.50f, 0.31f, 0.60f, 0.31f, 0.06f, 0.05f, allowBlink = false)
            HomeAgentMood.ALERT_RETRY -> VisorEyeAnchors(0.450f, 0.362f, 0.545f, 0.334f, 0.068f, 0.052f)
        }
        else -> when (mood) {
            HomeAgentMood.IDLE -> VisorEyeAnchors(0.439f, 0.432f, 0.598f, 0.430f, 0.088f, 0.062f, 0.520f, 0.488f)
            HomeAgentMood.LISTENING -> VisorEyeAnchors(0.425f, 0.412f, 0.565f, 0.405f, 0.076f, 0.064f)
            HomeAgentMood.THINKING -> VisorEyeAnchors(0.394f, 0.410f, 0.536f, 0.425f, 0.074f, 0.068f)
            HomeAgentMood.COMPUTER_TASKS -> VisorEyeAnchors(0.445f, 0.452f, 0.566f, 0.456f, 0.072f, 0.068f)
            HomeAgentMood.SPEAKING -> VisorEyeAnchors(0.440f, 0.420f, 0.595f, 0.430f, 0.074f, 0.060f)
            HomeAgentMood.SUCCESS -> VisorEyeAnchors(0.430f, 0.415f, 0.585f, 0.415f, 0.082f, 0.062f)
            HomeAgentMood.ALERT_RETRY -> VisorEyeAnchors(0.460f, 0.470f, 0.590f, 0.470f, 0.076f, 0.060f)
        }
    }
}

/**
 * Shared irregular biological eyelid-blink rhythm (0f open -> 1f closed, occasional double-blink).
 */
@Composable
internal fun rememberNaturalBlinkProgress(enabled: Boolean): Float {
    val blink = remember { Animatable(0f) }
    LaunchedEffect(enabled) {
        if (!enabled) {
            blink.snapTo(0f)
            return@LaunchedEffect
        }
        val intervals = longArrayOf(3100L, 2500L, 3800L, 1900L, 3400L)
        var step = 0
        while (isActive) {
            delay(intervals[step % intervals.size])
            blink.animateTo(1f, animationSpec = tween(durationMillis = 85, easing = FastOutSlowInEasing))
            delay(32L)
            blink.animateTo(0f, animationSpec = tween(durationMillis = 125, easing = FastOutSlowInEasing))
            if (step % 3 == 2) {
                delay(120L)
                blink.animateTo(1f, animationSpec = tween(durationMillis = 80, easing = FastOutSlowInEasing))
                delay(26L)
                blink.animateTo(0f, animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing))
            }
            step++
        }
    }
    return blink.value
}

@Composable
private fun SpriteFacialExpressionOverlay(
    agentFolder: String,
    mood: HomeAgentMood,
    emissive: Color,
    blinkProgress: Float,
    slightHappyWeight: Float,
    remoteAgent: SavedRemoteAgent? = null,
    modifier: Modifier = Modifier,
) {
    val anchors = remember(agentFolder, mood, remoteAgent) {
        anchorsForSprite(agentFolder, mood, remoteAgent)
    }
    val visorBgColor = if (agentFolder == "model_c") Color(0xFF0E0B1E) else Color(0xFF090604)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val ew = w * anchors.eyeW
        val eh = h * anchors.eyeH
        val eyeCenters = listOf(
            Offset(w * anchors.leftEyeX, h * anchors.leftEyeY),
            Offset(w * anchors.rightEyeX, h * anchors.rightEyeY),
        )

        // 1. Subtle slight-happy expression warming over time during IDLE
        if (slightHappyWeight > 0.04f) {
            eyeCenters.forEach { c ->
                // Soft smiling cheek-lift lid at lower rim of eyes
                drawArc(
                    color = visorBgColor.copy(alpha = 0.78f * slightHappyWeight),
                    startAngle = 15f,
                    sweepAngle = 150f,
                    useCenter = true,
                    topLeft = Offset(c.x - ew * 0.56f, c.y + eh * 0.06f),
                    size = Size(ew * 1.12f, eh * 0.70f),
                )
                // Bright happy curved eye shimmer
                drawArc(
                    color = emissive.copy(alpha = 0.62f * slightHappyWeight),
                    startAngle = 200f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(c.x - ew * 0.44f, c.y - eh * 0.28f),
                    size = Size(ew * 0.88f, eh * 0.52f),
                    style = Stroke(width = w * 0.008f, cap = StrokeCap.Round),
                )
            }

            // Gentle glowing smile boost & subtle warm cheek blush
            val mx = anchors.mouthX
            val my = anchors.mouthY
            if (mx != null && my != null) {
                val mouthCenter = Offset(w * mx, h * my)
                val smW = w * 0.072f
                val smH = h * 0.030f
                drawArc(
                    color = emissive.copy(alpha = 0.82f * slightHappyWeight),
                    startAngle = 18f,
                    sweepAngle = 144f,
                    useCenter = false,
                    topLeft = Offset(mouthCenter.x - smW / 2f, mouthCenter.y - smH * 0.45f),
                    size = Size(smW, smH),
                    style = Stroke(width = w * 0.009f, cap = StrokeCap.Round),
                )
                // Soft cheek warm glow beside mouth
                listOf(-1f, 1f).forEach { side ->
                    val cheekPos = Offset(mouthCenter.x + side * w * 0.095f, mouthCenter.y - h * 0.015f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(emissive.copy(alpha = 0.24f * slightHappyWeight), Color.Transparent),
                            center = cheekPos,
                            radius = w * 0.038f,
                        ),
                        radius = w * 0.038f,
                        center = cheekPos,
                    )
                }
            }
        }

        // 2. Smooth obsidian eyelid blink shutting across both eyes
        if (anchors.allowBlink && blinkProgress > 0.02f) {
            eyeCenters.forEach { c ->
                val lidH = eh * 1.18f * blinkProgress
                // Soft feathered visor eyelid shutter lowering from upper lid + rising slightly from lower lid
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            visorBgColor.copy(alpha = 0.96f),
                            visorBgColor.copy(alpha = 0.98f),
                            visorBgColor.copy(alpha = 0.82f),
                        ),
                    ),
                    topLeft = Offset(c.x - ew * 0.62f, c.y - eh * 0.58f),
                    size = Size(ew * 1.24f, lidH),
                    cornerRadius = CornerRadius(ew * 0.4f, ew * 0.4f),
                )
                // Subtle glowing closed-eyelash crease when blink is near full close
                if (blinkProgress > 0.55f) {
                    val lineAlpha = ((blinkProgress - 0.55f) / 0.45f).coerceIn(0f, 1f) * 0.78f
                    val creaseY = c.y + eh * 0.08f
                    drawArc(
                        color = emissive.copy(alpha = lineAlpha),
                        startAngle = 15f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(c.x - ew * 0.44f, creaseY - eh * 0.16f),
                        size = Size(ew * 0.88f, eh * 0.34f),
                        style = Stroke(width = w * 0.008f, cap = StrokeCap.Round),
                    )
                }
            }
        }
    }
}

/**
 * Solar Cosmos hero stage featuring:
 * - Warm cosmic nebula, twinkling stars & glowing curved planetary horizon
 * - A 3D shaded ringed planet orbiting smoothly around the character (passing behind & in front)
 * - 3 swipeable live characters (Kairo 3D, Model C 3D, Astra 3D) driven purely by work state
 * - Top-right corner color switcher
 */
@Composable
internal fun SolarAgentCarouselHero(
    selectedAgentId: String,
    onSelectAgent: (String) -> Unit,
    selectedColor: HomeAgentColor,
    onSelectColor: (HomeAgentColor) -> Unit,
    agentPhase: AgentPhase,
    statusLabel: String,
    activeSession: Boolean,
    isRunning: Boolean,
    assistantCaption: String,
    audioLevel: Float,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repoState by GitHubAgentRepository.state.collectAsState()
    LaunchedEffect(Unit) { GitHubAgentRepository.ensureLoaded(context) }

    val agents = remember(repoState.remoteAgents) {
        HomeAgentCatalog.allAgents(repoState.remoteAgents)
    }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val initialIndex = remember { HomeAgentCatalog.indexOf(selectedAgentId, repoState.remoteAgents) }
    val pagerState = rememberPagerState(initialPage = initialIndex, pageCount = { agents.size })

    var colorPaletteExpanded by remember { mutableStateOf(false) }
    var showGitHubDialog by remember { mutableStateOf(false) }
    var postOutcomeMood by remember { mutableStateOf<HomeAgentMood?>(null) }
    var idleCycleStep by remember { mutableStateOf(0) }

    val currentSpec = agents.getOrElse(pagerState.currentPage) { agents.first() }
    val liveMood = resolveAgentMood(
        activeSession = activeSession,
        isRunning = isRunning,
        phase = agentPhase,
        statusLabel = statusLabel,
        assistantCaption = assistantCaption,
        audioLevel = audioLevel,
        postOutcomeMood = postOutcomeMood,
    )

    // In Multicolour (AUTO) mode, smoothly cycle app-compatible accent colors during IDLE
    LaunchedEffect(selectedColor, liveMood) {
        if (selectedColor == HomeAgentColor.AUTO && liveMood == HomeAgentMood.IDLE) {
            while (isActive) {
                delay(3400L)
                idleCycleStep = (idleCycleStep + 1) % MULTICOLOUR_IDLE_KEYS.size
            }
        } else {
            idleCycleStep = 0
        }
    }

    LaunchedEffect(activeSession, isRunning, agentPhase) {
        if (!activeSession && !isRunning) {
            when (agentPhase) {
                AgentPhase.DONE -> {
                    postOutcomeMood = HomeAgentMood.SUCCESS
                    delay(1850L)
                    postOutcomeMood = null
                }
                AgentPhase.ERROR -> {
                    postOutcomeMood = HomeAgentMood.ALERT_RETRY
                    delay(1600L)
                    postOutcomeMood = null
                }
                else -> postOutcomeMood = null
            }
        } else {
            postOutcomeMood = null
        }
    }

    // Preload Kairo + Model C + Nova + Remote sprites so Multicolour and fixed-color swaps have zero hitch
    LaunchedEffect(selectedColor, repoState.remoteAgents) {
        val keysToPreload = if (selectedColor == HomeAgentColor.AUTO) {
            listOf("amber", "cyan", "violet", "emerald", "coral")
        } else {
            listOf(selectedColor.spriteColorKey)
        }
        keysToPreload.forEach { key ->
            HomeAgentMood.entries.forEach { m ->
                HomeAgentSpriteCache.load(context, "kairo", key, m)
                HomeAgentSpriteCache.load(context, "model_c", key, m)
                HomeAgentSpriteCache.load(context, "nova", key, m)
                repoState.remoteAgents.forEach { remote ->
                    HomeAgentSpriteCache.load(context, remote.id, key, m, remote.id)
                }
            }
        }
    }

    LaunchedEffect(pagerState, agents) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val spec = agents.getOrNull(page) ?: return@collect
                if (spec.id != selectedAgentId) {
                    onSelectAgent(spec.id)
                }
            }
    }

    val infinite = rememberInfiniteTransition(label = "cosmos_orbit_loop")
    val twinkle by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "cosmos_twinkle",
    )
    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(9500, easing = LinearEasing), RepeatMode.Restart),
        label = "moving_planet_orbit",
    )
    val smoothedLevel by animateFloatAsState(
        targetValue = if (isRunning) audioLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(100),
        label = "hero_audio_smooth",
    )

    val emissiveColor by animateColorAsState(
        targetValue = workEmissiveColor(currentSpec.id, liveMood, selectedColor, idleCycleStep),
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "hero_stage_emissive",
    )

    val isPlanetBehindAgent = sin(orbitAngle) < 0f

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(266.dp),
        ) {
            // 1. Background Cosmos: Nebula + Stars + Back Orbital Sweep + Planetary Horizon tuned to active color
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cx = w / 2f
                val cy = h * 0.43f
                val rx = w * 0.43f
                val ry = h * 0.25f

                val glowScale = 1f + smoothedLevel * 0.25f + (if (isRunning) 0.1f else 0f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            emissiveColor.copy(alpha = if (isRunning) 0.34f else 0.24f),
                            SolarPalette.SolarOrange.copy(alpha = if (isRunning) 0.16f else 0.10f),
                            Color.Transparent,
                        ),
                        center = Offset(cx, cy),
                        radius = w * 0.46f * glowScale,
                    ),
                    radius = w * 0.46f * glowScale,
                    center = Offset(cx, cy),
                )

                rotate(degrees = -16f, pivot = Offset(cx, cy)) {
                    drawArc(
                        color = emissiveColor.copy(alpha = 0.28f),
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(cx - rx, cy - ry),
                        size = Size(rx * 2f, ry * 2f),
                        style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round),
                    )
                    if (isPlanetBehindAgent) {
                        drawMovingOrbitPlanet(
                            cx = cx,
                            cy = cy,
                            rx = rx,
                            ry = ry,
                            orbitAngle = orbitAngle,
                            accent = emissiveColor,
                        )
                    }
                }

                // Sky 4-point diamond sparkles & star specks adapting dynamically to emissiveColor
                drawCosmosSparkle(Offset(w * 0.20f, h * 0.18f), 8.5.dp.toPx(), emissiveColor.copy(alpha = 0.85f * twinkle))
                drawCosmosSparkle(Offset(w * 0.10f, h * 0.33f), 4.2.dp.toPx(), SolarPalette.AmberGlow.copy(alpha = 0.62f))
                drawCosmosSparkle(Offset(w * 0.83f, h * 0.56f), 7.dp.toPx(), emissiveColor.copy(alpha = 0.78f * twinkle))
                listOf(
                    Offset(w * 0.30f, h * 0.08f),
                    Offset(w * 0.63f, h * 0.07f),
                    Offset(w * 0.87f, h * 0.24f),
                    Offset(w * 0.13f, h * 0.54f),
                    Offset(w * 0.74f, h * 0.14f),
                ).forEachIndexed { idx, pt ->
                    drawCircle(
                        color = (if (idx % 2 == 0) emissiveColor else SolarPalette.AmberGlow).copy(
                            alpha = if (idx % 2 == 0) 0.52f * twinkle else 0.36f,
                        ),
                        radius = 1.3.dp.toPx(),
                        center = pt,
                    )
                }

                // Glowing planetary horizon blending Solar ground with active character/Multicolour accent
                val planetRadius = w * 0.94f
                val horizonY = h * 0.77f
                val planetCenter = Offset(cx, horizonY + planetRadius)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            emissiveColor.copy(alpha = 0.44f),
                            SolarPalette.SolarOrange.copy(alpha = 0.42f),
                            Color(0xFF4A1E08).copy(alpha = 0.22f),
                            Color.Transparent,
                        ),
                        center = Offset(cx, horizonY),
                        radius = w * 0.56f,
                    ),
                    radius = w * 0.56f,
                    center = Offset(cx, horizonY),
                )
                drawCircle(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF2B1206), Color(0xFF100602), SolarPalette.VoidBlack),
                        startY = horizonY - 4f,
                        endY = h,
                    ),
                    radius = planetRadius,
                    center = planetCenter,
                )
                drawCircle(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            SolarPalette.SolarOrange.copy(alpha = 0.72f),
                            emissiveColor,
                            SolarPalette.SolarOrange.copy(alpha = 0.72f),
                            Color.Transparent,
                        ),
                    ),
                    radius = planetRadius,
                    center = planetCenter,
                    style = Stroke(width = 3.2.dp.toPx()),
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, SolarPalette.VoidBlack.copy(alpha = 0.88f), SolarPalette.VoidBlack),
                        startY = h * 0.85f,
                        endY = h,
                    ),
                    topLeft = Offset(0f, h * 0.85f),
                    size = Size(w, h * 0.15f),
                )
            }

            // 2. Swipeable HorizontalPager of live 3D characters (Kairo 3D, Model C 3D, Nova 3D, Astra 3D + GitHub agents)
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(horizontal = 42.dp),
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("agent_pager"),
            ) { page ->
                val spec = agents[page]
                val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                val dist = abs(pageOffset).coerceIn(0f, 1f)
                val isCentered = page == pagerState.currentPage
                val scale = 1f - dist * 0.28f
                val alpha = 1f - dist * 0.65f
                val moodForPage = if (isCentered) liveMood else HomeAgentMood.IDLE

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 14.dp)
                        .graphicsLayer {
                            cameraDistance = 14f * density
                            scaleX = scale
                            scaleY = scale
                            this.alpha = alpha
                            rotationY = -pageOffset * 28f
                        }
                        .testTag("agent_stage_${spec.id}"),
                ) {
                    LiveAgentSprite(
                        agentId = spec.id,
                        color = selectedColor,
                        mood = moodForPage,
                        isActive = isCentered || dist < 0.45f,
                        audioLevel = if (isCentered) audioLevel else 0f,
                        idleCycleStep = if (isCentered) idleCycleStep else 0,
                        remoteAgent = spec.remoteAgent,
                        modifier = Modifier.size(234.dp),
                    )
                }
            }

            // 3. Foreground glowing Saturn orbital sweep & moving planet passing IN FRONT of the character
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cx = w / 2f
                val cy = h * 0.43f
                val rx = w * 0.43f
                val ry = h * 0.25f

                rotate(degrees = -16f, pivot = Offset(cx, cy)) {
                    val arcBrush = if (selectedColor == HomeAgentColor.AUTO) {
                        Brush.horizontalGradient(
                            colors = listOf(
                                SolarPalette.AmberGlow.copy(alpha = 0.22f),
                                emissiveColor.copy(alpha = 0.85f),
                                Color(0xFF66E0FF).copy(alpha = 0.65f),
                                Color(0xFFA970FF).copy(alpha = 0.42f),
                            ),
                        )
                    } else {
                        Brush.horizontalGradient(
                            colors = listOf(
                                emissiveColor.copy(alpha = 0.16f),
                                emissiveColor.copy(alpha = 0.82f),
                                SolarPalette.AmberBright.copy(alpha = 0.55f),
                                emissiveColor.copy(alpha = 0.24f),
                            ),
                        )
                    }
                    drawArc(
                        brush = arcBrush,
                        startAngle = 8f,
                        sweepAngle = 164f,
                        useCenter = false,
                        topLeft = Offset(cx - rx, cy - ry),
                        size = Size(rx * 2f, ry * 2f),
                        style = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round),
                    )
                    if (!isPlanetBehindAgent) {
                        drawMovingOrbitPlanet(
                            cx = cx,
                            cy = cy,
                            rx = rx,
                            ry = ry,
                            orbitAngle = orbitAngle,
                            accent = emissiveColor,
                        )
                    }
                }
            }

            // 4. Corner color change control pinned cleanly at Top-End of the character stage
            AgentCornerColorPicker(
                selectedColor = selectedAgentColorOrDefault(selectedColor),
                activeWorkColor = emissiveColor,
                expanded = colorPaletteExpanded,
                onToggleExpanded = { colorPaletteExpanded = !colorPaletteExpanded },
                onSelectColor = { chosen ->
                    onSelectColor(chosen)
                    colorPaletteExpanded = false
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 6.dp),
            )
        }

        // Minimal dot indicator bar below character + clean 1-tap GitHub Character Sync (+) button
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            scope.launch {
                                val next = (pagerState.currentPage + 1) % agents.size
                                pagerState.animateScrollToPage(next)
                            }
                        },
                    )
                    .padding(vertical = 8.dp, horizontal = 10.dp)
                    .testTag("agent_dots_bar"),
            ) {
                agents.forEachIndexed { index, spec ->
                    val selected = index == pagerState.currentPage
                    val dotWidth by animateDpAsState(
                        targetValue = if (selected) 20.dp else 6.dp,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
                        label = "agent_dot_width_$index",
                    )
                    Box(
                        modifier = Modifier
                            .size(width = dotWidth, height = 6.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) emissiveColor else SolarPalette.TextDim.copy(alpha = 0.45f),
                            )
                            .testTag("agent_dot_${spec.id}"),
                    )
                }
            }

            // Discreet 48dp touch-target GitHub character fetch trigger
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(SolarPalette.CardSurfaceElevated.copy(alpha = 0.85f))
                    .border(
                        width = 1.dp,
                        color = if (repoState.remoteAgents.isNotEmpty()) SolarPalette.SolarOrange.copy(alpha = 0.7f)
                        else SolarPalette.CardBorder,
                        shape = CircleShape,
                    )
                    .clickable { showGitHubDialog = true }
                    .testTag("github_character_fetch_button"),
            ) {
                Icon(
                    imageVector = if (repoState.remoteAgents.isNotEmpty()) Icons.Rounded.CloudDownload else Icons.Rounded.Add,
                    contentDescription = "Fetch character from GitHub repo",
                    tint = SolarPalette.AmberGlow,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }

    if (showGitHubDialog) {
        GitHubCharacterSyncDialog(
            repoState = repoState,
            onDismiss = { showGitHubDialog = false },
            onCharacterSynced = { syncedId ->
                onSelectAgent(syncedId)
                scope.launch {
                    val refreshed = HomeAgentCatalog.allAgents(GitHubAgentRepository.state.value.remoteAgents)
                    val targetIdx = refreshed.indexOfFirst { it.id == syncedId }
                    if (targetIdx >= 0 && targetIdx < refreshed.size) {
                        pagerState.animateScrollToPage(targetIdx)
                    }
                }
            },
        )
    }
}

private fun selectedAgentColorOrDefault(c: HomeAgentColor): HomeAgentColor = c

/**
 * Renders a 3D shaded ringed mini-planet moving smoothly along the orbital ellipse around the agent,
 * scaling with perspective depth (`sin(orbitAngle)` front/back) and leaving a soft fading comet trail.
 */
private fun DrawScope.drawMovingOrbitPlanet(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    orbitAngle: Float,
    accent: Color,
) {
    val px = cx + rx * cos(orbitAngle)
    val py = cy + ry * sin(orbitAngle)
    val depth = (sin(orbitAngle) + 1f) / 2f // 0 = far back, 1 = close front
    val planetR = (5.8f + depth * 3.8f).dp.toPx()
    val trailAlpha = 0.16f + depth * 0.28f

    val highlightTint = lerp(accent, Color.White, 0.56f)
    val deepTint = lerp(accent, Color.Black, 0.68f)
    val voidTint = lerp(accent, Color.Black, 0.88f)

    // Fading curved trail dots behind the orbiting planet
    for (step in 1..6) {
        val backAngle = orbitAngle - step * 0.085f
        val tx = cx + rx * cos(backAngle)
        val ty = cy + ry * sin(backAngle)
        val frac = 1f - step / 7f
        drawCircle(
            color = highlightTint.copy(alpha = trailAlpha * frac * 0.72f),
            radius = (planetR * 0.24f * frac).coerceAtLeast(1f),
            center = Offset(tx, ty),
        )
    }

    // Soft atmospheric planet halo
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                accent.copy(alpha = 0.42f * (0.6f + 0.4f * depth)),
                accent.copy(alpha = 0.16f),
                Color.Transparent,
            ),
            center = Offset(px, py),
            radius = planetR * 2.2f,
        ),
        radius = planetR * 2.2f,
        center = Offset(px, py),
    )

    // 3D sphere shading facing inward toward center light
    val toCenter = Offset(cx - px, cy - py)
    val len = kotlin.math.hypot(toCenter.x.toDouble(), toCenter.y.toDouble()).toFloat().coerceAtLeast(1f)
    val lightHighlight = Offset(
        px + (toCenter.x / len) * planetR * 0.42f,
        py + (toCenter.y / len) * planetR * 0.42f,
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                highlightTint,
                accent,
                deepTint,
                voidTint,
            ),
            center = lightHighlight,
            radius = planetR * 1.35f,
        ),
        radius = planetR,
        center = Offset(px, py),
    )

    // Subtle miniature tilted Saturn-like ring around the moving planet
    rotate(degrees = 22f, pivot = Offset(px, py)) {
        drawOval(
            color = highlightTint.copy(alpha = 0.58f + 0.25f * depth),
            topLeft = Offset(px - planetR * 1.65f, py - planetR * 0.36f),
            size = Size(planetR * 3.30f, planetR * 0.72f),
            style = Stroke(width = (1.0f + depth * 0.4f).dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawCosmosSparkle(
    center: Offset,
    radius: Float,
    color: Color,
) {
    val inner = radius * 0.24f
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        quadraticTo(center.x + inner * 0.5f, center.y - inner * 0.5f, center.x + radius, center.y)
        quadraticTo(center.x + inner * 0.5f, center.y + inner * 0.5f, center.x, center.y + radius)
        quadraticTo(center.x - inner * 0.5f, center.y + inner * 0.5f, center.x - radius, center.y)
        quadraticTo(center.x - inner * 0.5f, center.y - inner * 0.5f, center.x, center.y - radius)
        close()
    }
    drawPath(path = path, color = color)
}

@Composable
private fun AgentCornerColorPicker(
    selectedColor: HomeAgentColor,
    activeWorkColor: Color,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectColor: (HomeAgentColor) -> Unit,
    modifier: Modifier = Modifier,
) {
    val multicolourBrush = remember {
        Brush.sweepGradient(
            listOf(
                Color(0xFFFF8800),
                Color(0xFF66E0FF),
                Color(0xFFA970FF),
                Color(0xFF4FF0B5),
                Color(0xFFFF5E6C),
                Color(0xFFFF8800),
            ),
        )
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(SolarPalette.CardSurfaceElevated.copy(alpha = 0.90f))
            .border(1.dp, activeWorkColor.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
            .padding(horizontal = 2.dp),
    ) {
        AnimatedVisibility(
            visible = expanded,
            enter = expandHorizontally(expandFrom = Alignment.End) + fadeIn(tween(180)),
            exit = shrinkHorizontally(shrinkTowards = Alignment.End) + fadeOut(tween(150)),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 2.dp),
            ) {
                HomeAgentColor.entries.forEach { option ->
                    val isSelected = option == selectedColor
                    val orbBrush = if (option == HomeAgentColor.AUTO) {
                        multicolourBrush
                    } else {
                        Brush.radialGradient(
                            colors = listOf(option.highlightColor, option.swatchColor),
                            center = Offset(7f, 7f),
                            radius = 28f,
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable { onSelectColor(option) }
                            .testTag("agent_color_option_${option.id}"),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(orbBrush)
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape,
                                ),
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "${option.label} selected",
                                    tint = Color(0xFF04070B),
                                    modifier = Modifier.size(13.dp),
                                )
                            } else if (option == HomeAgentColor.AUTO) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "Auto work-state colors",
                                    tint = Color(0xFF04070B),
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        val toggleOrbBrush = if (selectedColor == HomeAgentColor.AUTO) {
            multicolourBrush
        } else {
            Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.85f), activeWorkColor),
                center = Offset(8f, 8f),
                radius = 30f,
            )
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onToggleExpanded)
                .testTag("agent_color_picker_toggle"),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(toggleOrbBrush)
                    .border(
                        width = 1.4.dp,
                        color = if (selectedColor == HomeAgentColor.AUTO) activeWorkColor else Color.White.copy(alpha = 0.65f),
                        shape = CircleShape,
                    ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Palette,
                    contentDescription = "Change character color (${selectedColor.label})",
                    tint = Color(0xFF04070B),
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}


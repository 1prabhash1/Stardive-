package com.example.core.protocol

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ApiAssistantOption(
    val wire: String,
    val label: String,
    val shortLabel: String,
    val description: String,
) {
    AUTO("auto", "Auto Best API", "Auto API", "Tries Custom API, Gemini Key, OpenRouter, or Cloud Gemini"),
    CUSTOM_PROVIDER("custom_provider", "Custom API Server", "Custom API", "Uses your configured OpenAI-compatible server"),
    GEMINI_KEY("gemini_key", "My Gemini Key", "Gemini Key", "Uses your saved Gemini API key"),
    OPEN_ROUTER("open_router", "OpenRouter API", "OpenRouter", "Uses your saved OpenRouter API key"),
    FIREBASE_GEMINI("firebase_gemini", "Gemini Cloud API", "Cloud Gemini", "Built-in Firebase Gemini (no API key required)"),
    NONE("none", "Disabled (Use App AI)", "No API", "Skip API calls and ask the selected App AI directly");

    companion object {
        fun fromWire(value: String?): ApiAssistantOption =
            entries.firstOrNull { it.wire == value } ?: AUTO
    }
}

enum class AssistantFeature(
    val wire: String,
    val label: String,
    val description: String,
) {
    SUMMARIZE("summarize", "Summarize", "YouTube videos, articles & long text"),
    ANALYZE("analyze", "Analyze", "Screenshots, logs, errors & page inspection"),
    CODING("coding", "Coding", "Code generation, debugging, SQL & scripts"),
    REASONING("reasoning", "Reasoning", "Math, logic, step-by-step plans & comparisons"),
    LANGUAGE("language", "Language", "Translation, grammar, rewriting & tone"),
    IMAGE("image", "Image & Vision", "Photos, charts, diagrams, OCR & visual prompts"),
    RESEARCH("research", "Research & Web", "Deep lookups, docs, specs & explanations");

    companion object {
        fun fromWire(value: String?): AssistantFeature? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return when (normalized) {
                "", "general", "other", "engine" -> null
                "vision", "photo", "picture" -> IMAGE
                "translate", "translation", "writing" -> LANGUAGE
                "code", "dev", "programming" -> CODING
                "logic", "math", "thinking" -> REASONING
                else -> entries.firstOrNull { it.wire == normalized }
            }
        }
    }
}

enum class FeatureRouteMode(
    val wire: String,
    val label: String,
) {
    API_FIRST("api_first", "API → App Fallback"),
    APP_ONLY("app_only", "App AI Only"),
    ASK_CHOICE("ask_choice", "Ask Me");

    companion object {
        fun fromWire(value: String?): FeatureRouteMode =
            entries.firstOrNull { it.wire == value } ?: API_FIRST
    }
}

data class FeatureRoutingConfig(
    val enabled: Boolean = true,
    val routeMode: FeatureRouteMode = FeatureRouteMode.API_FIRST,
    val apiOverride: ApiAssistantOption? = null,
    val appOverride: String? = null,
    val modelOverride: String? = null,
)

data class ExternalAssistantSettings(
    val preferredApiAssistant: ApiAssistantOption = ApiAssistantOption.AUTO,
    val preferredAppAssistant: String = "auto",
    val askApiFirst: Boolean = true,
    val specificationEnabled: Boolean = true,
    val featureConfigs: Map<AssistantFeature, FeatureRoutingConfig> = defaultFeatureConfigs(),
) {
    fun configFor(feature: AssistantFeature): FeatureRoutingConfig =
        featureConfigs[feature] ?: FeatureRoutingConfig()

    fun isFeatureEnabled(feature: AssistantFeature?): Boolean =
        feature == null || configFor(feature).enabled

    fun routeFor(feature: AssistantFeature?): FeatureRouteMode =
        feature?.let { configFor(it).routeMode } ?: FeatureRouteMode.API_FIRST

    fun apiOverrideFor(feature: AssistantFeature?): ApiAssistantOption? =
        feature?.let { configFor(it).apiOverride }

    fun appOverrideFor(feature: AssistantFeature?): String? =
        feature?.let { configFor(it).appOverride?.trim()?.takeIf { v -> v.isNotEmpty() } }

    fun modelOverrideFor(feature: AssistantFeature?): String? {
        if (!specificationEnabled || feature == null) return null
        return configFor(feature).modelOverride?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun rawModelOverrideFor(feature: AssistantFeature): String? =
        configFor(feature).modelOverride?.trim()?.takeIf { it.isNotEmpty() }

    fun effectiveApiFor(feature: AssistantFeature?): ApiAssistantOption =
        apiOverrideFor(feature) ?: preferredApiAssistant

    fun shouldTryApiFirst(
        feature: AssistantFeature?,
        userNamedSpecificAgent: Boolean,
    ): Boolean {
        if (userNamedSpecificAgent) return false
        if (!askApiFirst) return false
        if (effectiveApiFor(feature) == ApiAssistantOption.NONE) return false
        if (!isFeatureEnabled(feature)) return false
        return routeFor(feature) == FeatureRouteMode.API_FIRST
    }

    fun effectivePreferredApp(
        requestedPreferred: String,
        feature: AssistantFeature? = null,
    ): String {
        val clean = requestedPreferred.trim()
        if (clean.isNotEmpty() && !clean.equals("auto", ignoreCase = true)) {
            return clean
        }
        appOverrideFor(feature)?.let { return it }
        return preferredAppAssistant.trim().ifBlank { "auto" }
    }

    fun withFeatureConfig(
        feature: AssistantFeature,
        transform: (FeatureRoutingConfig) -> FeatureRoutingConfig,
    ): ExternalAssistantSettings {
        val nextMap = defaultFeatureConfigs().toMutableMap().apply {
            putAll(featureConfigs)
            val current = get(feature) ?: FeatureRoutingConfig()
            put(feature, transform(current))
        }
        return copy(featureConfigs = nextMap)
    }

    fun withFeatureEnabled(feature: AssistantFeature, enabled: Boolean): ExternalAssistantSettings =
        withFeatureConfig(feature) { it.copy(enabled = enabled) }

    fun withFeatureRoute(feature: AssistantFeature, routeMode: FeatureRouteMode): ExternalAssistantSettings =
        withFeatureConfig(feature) { it.copy(routeMode = routeMode) }

    fun withFeatureApiOverride(feature: AssistantFeature, apiOverride: ApiAssistantOption?): ExternalAssistantSettings =
        withFeatureConfig(feature) { it.copy(apiOverride = apiOverride) }

    fun withFeatureAppOverride(feature: AssistantFeature, appOverride: String?): ExternalAssistantSettings =
        withFeatureConfig(feature) {
            it.copy(appOverride = appOverride?.trim()?.takeIf { v -> v.isNotEmpty() })
        }

    fun withFeatureModelOverride(feature: AssistantFeature, modelOverride: String?): ExternalAssistantSettings =
        withFeatureConfig(feature) {
            it.copy(modelOverride = modelOverride?.trim()?.takeIf { v -> v.isNotEmpty() })
        }

    companion object {
        fun defaultFeatureConfigs(): Map<AssistantFeature, FeatureRoutingConfig> =
            AssistantFeature.entries.associateWith { FeatureRoutingConfig() }

        val availableModelChoices: List<Pair<String, String>> = listOf(
            "Auto Model" to "auto",
            "Gemini 3.5 Flash Lite" to "gemini-3.5-flash-lite",
            "Gemini 4 Hydrogen" to "gemini-4-hydrogen",
            "Gemini 2.5 Flash" to "gemini-2.5-flash",
            "Claude 3.5 Sonnet" to "claude-3-5-sonnet",
            "GPT-4o mini" to "gpt-4o-mini",
            "DeepSeek V3" to "deepseek-chat",
        )
    }
}

object ExternalAssistantPrefs {

    private const val PREFS_NAME = "stardive_assistant_prefs"
    private const val KEY_PREFERRED_API = "preferred_api_assistant"
    private const val KEY_PREFERRED_APP = "preferred_app_assistant"
    private const val KEY_ASK_API_FIRST = "ask_api_first"
    private const val KEY_SPECIFICATION_ENABLED = "specification_enabled"

    private fun enabledKey(feature: AssistantFeature) = "feature_${feature.wire}_enabled"
    private fun routeKey(feature: AssistantFeature) = "feature_${feature.wire}_route"
    private fun apiOverrideKey(feature: AssistantFeature) = "feature_${feature.wire}_api_override"
    private fun appOverrideKey(feature: AssistantFeature) = "feature_${feature.wire}_app_override"
    private fun modelOverrideKey(feature: AssistantFeature) = "feature_${feature.wire}_model_override"

    val appAssistantChoices: List<String> = listOf(
        "auto",
        "Gemini",
        "Perplexity",
        "Claude",
        "ChatGPT",
        "Copilot",
        "Grok",
    )

    private val _state = MutableStateFlow(ExternalAssistantSettings())
    val state: StateFlow<ExternalAssistantSettings> = _state.asStateFlow()

    @Volatile
    private var loadedFromDisk = false

    fun load(context: Context): ExternalAssistantSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val featureMap = AssistantFeature.entries.associateWith { feature ->
            val rawApiOverride = prefs.getString(apiOverrideKey(feature), null)?.trim().orEmpty()
            val apiOverride = if (rawApiOverride.isNotEmpty()) {
                ApiAssistantOption.entries.firstOrNull { it.wire == rawApiOverride }
            } else {
                null
            }
            val appOverride = prefs.getString(appOverrideKey(feature), null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val modelOverride = prefs.getString(modelOverrideKey(feature), null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            FeatureRoutingConfig(
                enabled = prefs.getBoolean(enabledKey(feature), true),
                routeMode = FeatureRouteMode.fromWire(prefs.getString(routeKey(feature), null)),
                apiOverride = apiOverride,
                appOverride = appOverride,
                modelOverride = modelOverride,
            )
        }
        val settings = ExternalAssistantSettings(
            preferredApiAssistant = ApiAssistantOption.fromWire(prefs.getString(KEY_PREFERRED_API, null)),
            preferredAppAssistant = prefs.getString(KEY_PREFERRED_APP, "auto")?.trim()?.ifBlank { "auto" } ?: "auto",
            askApiFirst = prefs.getBoolean(KEY_ASK_API_FIRST, true),
            specificationEnabled = prefs.getBoolean(KEY_SPECIFICATION_ENABLED, true),
            featureConfigs = featureMap,
        )
        loadedFromDisk = true
        _state.value = settings
        return settings
    }

    fun current(context: Context): ExternalAssistantSettings {
        return if (loadedFromDisk) _state.value else load(context)
    }

    fun update(
        context: Context,
        transform: (ExternalAssistantSettings) -> ExternalAssistantSettings,
    ): ExternalAssistantSettings {
        val base = load(context)
        val next = transform(base)
        save(context, next)
        return next
    }

    fun save(context: Context, settings: ExternalAssistantSettings) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
            .putString(KEY_PREFERRED_API, settings.preferredApiAssistant.wire)
            .putString(KEY_PREFERRED_APP, settings.preferredAppAssistant.trim().ifBlank { "auto" })
            .putBoolean(KEY_ASK_API_FIRST, settings.askApiFirst)
            .putBoolean(KEY_SPECIFICATION_ENABLED, settings.specificationEnabled)

        AssistantFeature.entries.forEach { feature ->
            val cfg = settings.configFor(feature)
            editor.putBoolean(enabledKey(feature), cfg.enabled)
            editor.putString(routeKey(feature), cfg.routeMode.wire)
            if (cfg.apiOverride != null) {
                editor.putString(apiOverrideKey(feature), cfg.apiOverride.wire)
            } else {
                editor.remove(apiOverrideKey(feature))
            }
            if (!cfg.appOverride.isNullOrBlank()) {
                editor.putString(appOverrideKey(feature), cfg.appOverride.trim())
            } else {
                editor.remove(appOverrideKey(feature))
            }
            if (!cfg.modelOverride.isNullOrBlank()) {
                editor.putString(modelOverrideKey(feature), cfg.modelOverride.trim())
            } else {
                editor.remove(modelOverrideKey(feature))
            }
        }

        editor.apply()
        loadedFromDisk = true
        _state.value = settings
    }

    fun classifyFeature(
        question: String,
        isScreenshot: Boolean,
        isYouTube: Boolean,
        explicitCategory: String? = null,
    ): AssistantFeature? {
        val explicit = explicitCategory?.trim()?.takeIf { it.isNotEmpty() }
        if (explicit != null) {
            return AssistantFeature.fromWire(explicit)
        }

        val lower = question.lowercase()

        if (isYouTube ||
            "summariz" in lower ||
            "summaris" in lower ||
            "summary" in lower ||
            "tldr" in lower ||
            "tl;dr" in lower ||
            "recap" in lower ||
            "transcript" in lower ||
            "key points" in lower
        ) {
            return AssistantFeature.SUMMARIZE
        }

        if (containsAny(
                lower,
                "coding", "write code", "fix this code", "debug", "stack trace", "exception",
                "kotlin", "python", "javascript", "typescript", "java ", "c++", "rust",
                "sql", "regex", "json", "compile", "syntax error", "algorithm", "function ",
                "refactor", "unit test", "gradle", "git ", "docker", "shell script", "bash",
            )
        ) {
            return AssistantFeature.CODING
        }

        if (containsAny(
                lower,
                "translat", "grammar", "proofread", "rephrase", "rewrite in", "correct my english",
                "in spanish", "in french", "in hindi", "in german", "in japanese", "in chinese",
                "in korean", "in arabic", "in tamil", "in telugu", "pronounc", "synonym",
                "vocabulary", "translate this", "what language",
            )
        ) {
            return AssistantFeature.LANGUAGE
        }

        if (containsAny(
                lower,
                "generate an image", "create an image", "make an image", "draw ", "photo",
                "picture", "diagram", "chart", "graph", "ocr", "text from image",
                "describe this image", "what is in this image", "visual prompt", "image prompt",
                "logo", "poster",
            )
        ) {
            return AssistantFeature.IMAGE
        }

        if (containsAny(
                lower,
                "step by step", "step-by-step", "logic puzzle", "solve ", "prove ",
                "reasoning", "deduce", "pros and cons", "tradeoff", "compare ",
                "which is better", "calculate ", "equation", "derive ", "think through",
            )
        ) {
            return AssistantFeature.REASONING
        }

        if (isScreenshot ||
            containsAny(
                lower,
                "analy", "inspect", "diagnos", "audit", "screenshot",
                "what is on", "read this page", "read screen", "website", "page",
            )
        ) {
            return AssistantFeature.ANALYZE
        }

        if (containsAny(
                lower,
                "research", "documentation", "latest ", "specs ", "specification",
                "cite ", "sources", "deep dive", "overview of", "history of",
            )
        ) {
            return AssistantFeature.RESEARCH
        }

        return null
    }

    private fun containsAny(text: String, vararg needles: String): Boolean =
        needles.any { it in text }
}

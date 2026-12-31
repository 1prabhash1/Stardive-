package com.example.core.neural

import android.content.Context
import com.example.core.protocol.ExternalAiBridge
import com.example.core.protocol.InputTargetResolver
import com.example.core.protocol.Observation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

data class LearnedStepEvent(
    val id: String,
    val timestampMs: Long,
    val packageName: String,
    val actionCategory: String,
    val targetLabel: String,
    val predictedSuccess: Float,
    val actualSucceeded: Boolean,
    val screenChanged: Boolean,
    val errorDetected: Boolean,
    val loss: Float,
    val recommendedAlternative: String? = null,
    val predictedErrorRisk: Float = 0f,
    val predictedRetryWorthIt: Float = 0.5f,
)

data class ActionMastery(
    val actionCategory: String,
    val attempts: Int,
    val successes: Int,
    val predictedRate: Float,
    val empiricalRate: Float,
)

data class NeuralLearningSnapshot(
    val stepsTrained: Int = 0,
    val accuracy: Float = 0.5f,
    val avgLoss: Float = 0f,
    val avgConfidence: Float = 0f,
    val calibrationError: Float = 0f,
    val errorRate: Float = 0f,
    val replayCount: Int = 0,
    val consolidationRounds: Int = 0,
    val knownFailingTargets: Int = 0,
    val actionMasteries: List<ActionMastery> = emptyList(),
    val recentEvents: List<LearnedStepEvent> = emptyList(),
    val topInsights: List<String> = emptyList(),
)

/**
 * Orchestrates on-device step-by-step neural learning v2 across all Stardive execution engines.
 * Tracks per-app action reliability and known-failing UI targets, predicts risk before actions,
 * trains immediately with error-weighted BCE + prioritized replay, persists weights atomically
 * to [storageFile], and emits concise advisories so automation avoids repeating errors.
 */
class StepLearningEngine(
    private val storageFile: File? = null,
) {
    private data class ActionCounter(
        var attempts: Int = 0,
        var successes: Int = 0,
        var predictedSum: Float = 0f,
    )

    private val lock = Any()
    private var network = StepNeuralNetwork()
    private val actionStats = LinkedHashMap<String, ActionCounter>()
    private val appActionStats = LinkedHashMap<String, ActionCounter>()
    private val targetFailures = LinkedHashMap<String, Int>()
    private val recentEvents = mutableListOf<LearnedStepEvent>()
    private var confidenceSum: Float = 0f

    private val _snapshot = MutableStateFlow(NeuralLearningSnapshot())
    val snapshot: StateFlow<NeuralLearningSnapshot> = _snapshot.asStateFlow()

    init {
        loadFromDisk()
        publishSnapshotLocked()
    }

    fun predictStep(
        toolName: String,
        targetKey: String,
        obs: Observation?,
        command: String = "",
        repeatedFailures: Int = 0,
    ): StepNeuralNetwork.Prediction = synchronized(lock) {
        val pkg = obs?.appPackage.orEmpty().trim().lowercase()
        val cat = StepFeatureExtractor.normalizeActionCategory(toolName)
        val priorFails = if (pkg.isNotEmpty()) {
            targetFailures[targetKeyOf(pkg, cat, targetKey)] ?: 0
        } else 0
        val effectiveFails = maxOf(repeatedFailures, priorFails)
        val features = StepFeatureExtractor.extractFeatures(
            toolName = toolName,
            targetKey = targetKey,
            observation = obs,
            userCommand = command,
            repeatedFailures = effectiveFails,
        )
        network.predict(features)
    }

    /**
     * Checks neural predictions + per-app/per-target failure history and returns a proactive
     * read-only advisory warning when error risk is elevated or a target previously failed.
     */
    fun preActionAdvisory(
        toolName: String,
        targetKey: String,
        obs: Observation?,
        command: String = "",
        repeatedFailures: Int = 0,
    ): String? = synchronized(lock) {
        if (network.stepsTrained < 1 && repeatedFailures <= 0) return null
        val pkg = obs?.appPackage.orEmpty().trim().lowercase()
        val cat = StepFeatureExtractor.normalizeActionCategory(toolName)
        val normTarget = targetKey.trim().lowercase().take(32)
        val tKey = targetKeyOf(pkg, cat, normTarget)
        val targetFails = targetFailures[tKey] ?: 0
        val effectiveFails = maxOf(repeatedFailures, targetFails)
        val appStat = if (pkg.isNotEmpty()) appActionStats["$pkg|$cat"] else null
        val appRate = if (appStat != null && appStat.attempts >= 2) {
            appStat.successes.toFloat() / appStat.attempts
        } else null

        val features = StepFeatureExtractor.extractFeatures(
            toolName = toolName,
            targetKey = targetKey,
            observation = obs,
            userCommand = command,
            repeatedFailures = effectiveFails,
        )
        val pred = network.predict(features)

        val alt = suggestAlternativeLocked(obs, command, toolName)
        val altClause = if (alt != null) " Prefer '$alt' instead." else ""

        return when {
            targetFails >= 2 -> {
                "Avoid repeating $cat on '${normTarget.ifBlank { "this target" }}' — failed $targetFails times in ${pkg.ifBlank { "this app" }}.$altClause"
            }
            repeatedFailures >= 1 -> {
                "Repeated failure detected for $cat; retrying may loop (retry score ${(pred.pRetryWorthIt * 100).toInt()}%).$altClause"
            }
            pred.pErrorRisk >= 0.58f -> {
                "High error risk (${(pred.pErrorRisk * 100).toInt()}%) predicted for $cat on ${pkg.ifBlank { "this screen" }}.$altClause"
            }
            pred.pSuccess <= 0.38f && network.stepsTrained >= 4 -> {
                "Low predicted success (${(pred.pSuccess * 100).toInt()}%) for $cat on ${pkg.ifBlank { "this screen" }}.$altClause"
            }
            pred.pRetryWorthIt <= 0.35f && appRate != null && appRate < 0.5f -> {
                "$cat has only ${(appRate * 100).toInt()}% reliability in ${pkg.ifBlank { "this app" }} (${appStat?.successes}/${appStat?.attempts}).$altClause"
            }
            else -> null
        }
    }

    fun learnFromStep(
        toolName: String,
        targetKey: String,
        beforeObs: Observation?,
        afterObs: Observation?,
        command: String = "",
        succeeded: Boolean,
        screenChanged: Boolean,
        errorDetected: Boolean,
        repeatedFailures: Int = 0,
    ): LearnedStepEvent = synchronized(lock) {
        val category = StepFeatureExtractor.normalizeActionCategory(toolName)
        val pkg = (beforeObs?.appPackage ?: afterObs?.appPackage).orEmpty().trim().lowercase()
        val normTarget = targetKey.trim().lowercase().take(32)
        val tKey = targetKeyOf(pkg, category, normTarget)
        val priorTargetFails = targetFailures[tKey] ?: 0
        val effectiveFails = maxOf(repeatedFailures, priorTargetFails)

        val features = StepFeatureExtractor.extractFeatures(
            toolName = toolName,
            targetKey = targetKey,
            observation = beforeObs ?: afterObs,
            userCommand = command,
            repeatedFailures = effectiveFails,
        )
        val prediction = network.predict(features)
        val metrics = network.trainStep(
            features = features,
            succeeded = succeeded,
            screenChanged = screenChanged,
            errorDetected = errorDetected,
        )

        confidenceSum += prediction.confidence

        val counter = actionStats.getOrPut(category) { ActionCounter() }
        counter.attempts++
        if (succeeded) counter.successes++
        counter.predictedSum += prediction.pSuccess

        if (pkg.isNotEmpty()) {
            val appKey = "$pkg|$category"
            val appCounter = appActionStats.getOrPut(appKey) { ActionCounter() }
            appCounter.attempts++
            if (succeeded) appCounter.successes++
            appCounter.predictedSum += prediction.pSuccess
            trimOldestEntries(appActionStats, MAX_APP_ACTION_ENTRIES)
        }

        if (!succeeded || errorDetected) {
            targetFailures[tKey] = (priorTargetFails + 1).coerceAtMost(20)
            trimOldestEntries(targetFailures, MAX_TARGET_FAILURE_ENTRIES)
        } else if (priorTargetFails > 0) {
            val decayed = priorTargetFails - 1
            if (decayed <= 0) targetFailures.remove(tKey) else targetFailures[tKey] = decayed
        }

        val alternative = if (!succeeded || errorDetected) {
            suggestAlternativeLocked(
                obs = afterObs ?: beforeObs,
                command = command,
                failedTool = toolName,
            )
        } else {
            null
        }

        val event = LearnedStepEvent(
            id = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            packageName = pkg.ifBlank { "system" },
            actionCategory = category,
            targetLabel = targetKey.trim().ifBlank { category }.take(48),
            predictedSuccess = prediction.pSuccess,
            actualSucceeded = succeeded,
            screenChanged = screenChanged,
            errorDetected = errorDetected,
            loss = metrics.loss,
            recommendedAlternative = alternative,
            predictedErrorRisk = prediction.pErrorRisk,
            predictedRetryWorthIt = prediction.pRetryWorthIt,
        )

        recentEvents.add(0, event)
        while (recentEvents.size > MAX_RECENT_EVENTS) {
            recentEvents.removeAt(recentEvents.lastIndex)
        }

        // Auto-consolidate prioritized error replay every 12 steps (more training = less error)
        if (network.stepsTrained > 0 && network.stepsTrained % AUTO_CONSOLIDATE_INTERVAL == 0) {
            network.consolidateEpoch(maxSamples = 28)
        }

        publishSnapshotLocked()
        saveToDiskLocked()
        event
    }

    /** Runs an extra prioritized replay epoch over hard/error memories to sharpen accuracy. */
    fun consolidateTraining(maxSamples: Int = 40): NeuralLearningSnapshot = synchronized(lock) {
        if (network.replaySize > 0) {
            network.consolidateEpoch(maxSamples = maxSamples)
            publishSnapshotLocked()
            saveToDiskLocked()
        }
        _snapshot.value
    }

    fun suggestAlternative(
        obs: Observation?,
        command: String = "",
        failedTool: String,
    ): String? = synchronized(lock) {
        suggestAlternativeLocked(obs, command, failedTool)
    }

    private fun suggestAlternativeLocked(
        obs: Observation?,
        command: String,
        failedTool: String,
    ): String? {
        val failedCat = StepFeatureExtractor.normalizeActionCategory(failedTool)
        val pkg = obs?.appPackage.orEmpty().trim().lowercase()
        val isYtOrSummary = ExternalAiBridge.isYouTubeContext(obs, userUtterance = command)
        val isBrowser = obs != null && InputTargetResolver.isBrowserPackage(obs.appPackage)
        val isSettings = pkg.contains("settings")
        val hasScrollable = obs?.elements?.any { it.isScrollable } == true

        val candidates = buildList {
            if (hasScrollable && failedCat == "tap") add("scroll")
            if (isBrowser) add("open_url")
            if (isSettings) add("toggle_system_setting")
            if (isYtOrSummary) add("choose_other_ai")
            add("read_screen")
            add("scroll")
            add("open_app")
            add("open_url")
            add("tap")
            add("type_text")
        }.distinct().filter { it != failedCat }

        var bestTool: String? = null
        var bestScore = 0.25f
        for (candidate in candidates) {
            val cat = StepFeatureExtractor.normalizeActionCategory(candidate)
            val appStat = if (pkg.isNotEmpty()) appActionStats["$pkg|$cat"] else null
            val empBonus = if (appStat != null && appStat.attempts >= 2) {
                (appStat.successes.toFloat() / appStat.attempts - 0.5f) * 0.25f
            } else 0f
            val ctxBonus = when {
                candidate == "scroll" && hasScrollable && failedCat == "tap" -> 0.14f
                candidate == "open_url" && isBrowser -> 0.12f
                candidate == "read_screen" && failedCat == "tap" -> 0.10f
                candidate == "toggle_system_setting" && isSettings -> 0.18f
                else -> 0f
            }

            val features = StepFeatureExtractor.extractFeatures(
                toolName = candidate,
                targetKey = command.take(32),
                observation = obs,
                userCommand = command,
                repeatedFailures = 0,
            )
            val pred = network.predict(features)
            val score = (pred.confidence + empBonus + ctxBonus - pred.pErrorRisk * 0.2f).coerceIn(0f, 1.2f)
            if (score > bestScore) {
                bestScore = score
                bestTool = candidate
            }
        }
        return bestTool
    }

    fun buildPromptGuidance(
        obs: Observation? = null,
        command: String = "",
    ): String = synchronized(lock) {
        if (network.stepsTrained < 1) return ""
        val snap = _snapshot.value
        val lines = mutableListOf<String>()
        lines += "NEURAL STEP ADVISORIES v2 (more training = less error; 28→32→16→4 MLP, ${snap.stepsTrained} steps, ${snap.consolidationRounds} replay rounds, ${(snap.accuracy * 100).toInt()}% acc, ${(snap.errorRate * 100).toInt()}% err, Brier ${String.format(Locale.US, "%.2f", snap.calibrationError)}; read-only, NEVER override safety guards):"
        if (snap.actionMasteries.isNotEmpty()) {
            val summary = snap.actionMasteries.take(5).joinToString("; ") { m ->
                "${m.actionCategory}: ${(m.empiricalRate * 100).toInt()}% ok (${m.successes}/${m.attempts})"
            }
            lines += "- Action reliability: $summary"
        }
        if (obs != null) {
            val pkg = obs.appPackage.trim().lowercase()
            if (pkg.isNotEmpty()) {
                val weakAppActions = appActionStats.entries
                    .filter { it.key.startsWith("$pkg|") && it.value.attempts >= 2 }
                    .mapNotNull { (k, c) ->
                        val rate = c.successes.toFloat() / c.attempts
                        if (rate < 0.6f) {
                            "${k.substringAfter('|')}: ${(rate * 100).toInt()}% (${c.successes}/${c.attempts})"
                        } else null
                    }
                    .take(3)
                if (weakAppActions.isNotEmpty()) {
                    lines += "- Caution in $pkg: ${weakAppActions.joinToString(", ")} — prefer alternatives or re-read screen first."
                }

                val badTargets = targetFailures.entries
                    .filter { it.key.startsWith("$pkg|") && it.value >= 2 }
                    .sortedByDescending { it.value }
                    .take(3)
                    .map { (k, fails) ->
                        val parts = k.split('|', limit = 3)
                        val act = parts.getOrNull(1).orEmpty()
                        val tgt = parts.getOrNull(2).orEmpty().ifBlank { "target" }
                        "$act('$tgt') failed ${fails}x"
                    }
                if (badTargets.isNotEmpty()) {
                    lines += "- Known failing targets in $pkg (avoid repeating): ${badTargets.joinToString("; ")}"
                }
            }

            val tapPred = network.predict(
                StepFeatureExtractor.extractFeatures("tap", "", obs, command),
            )
            if (tapPred.pErrorRisk >= 0.58f) {
                val alt = suggestAlternativeLocked(obs, command, "tap") ?: "read_screen"
                lines += "- Risk alert: tapping on ${obs.appPackage.ifBlank { "this screen" }} has ${(tapPred.pErrorRisk * 100).toInt()}% error risk; consider '$alt'."
            }
        }
        lines.joinToString("\n")
    }

    fun reset() = synchronized(lock) {
        network = StepNeuralNetwork()
        actionStats.clear()
        appActionStats.clear()
        targetFailures.clear()
        recentEvents.clear()
        confidenceSum = 0f
        publishSnapshotLocked()
        saveToDiskLocked()
    }

    private fun targetKeyOf(pkg: String, cat: String, target: String): String {
        val cleanPkg = pkg.trim().lowercase().ifBlank { "system" }
        val cleanTarget = target.trim().lowercase().take(32).ifBlank { cat }
        return "$cleanPkg|$cat|$cleanTarget"
    }

    private fun <V> trimOldestEntries(map: LinkedHashMap<String, V>, maxEntries: Int) {
        val iterator = map.entries.iterator()
        while (map.size > maxEntries && iterator.hasNext()) {
            iterator.next()
            iterator.remove()
        }
    }

    private fun publishSnapshotLocked() {
        val masteries = actionStats.entries.map { (category, c) ->
            val emp = if (c.attempts > 0) c.successes.toFloat() / c.attempts else 0f
            val pred = if (c.attempts > 0) c.predictedSum / c.attempts else 0.5f
            ActionMastery(
                actionCategory = category,
                attempts = c.attempts,
                successes = c.successes,
                predictedRate = pred.coerceIn(0f, 1f),
                empiricalRate = emp.coerceIn(0f, 1f),
            )
        }.sortedByDescending { it.attempts }

        val failingTargetCount = targetFailures.values.count { it >= 2 }

        val insights = buildList {
            if (network.stepsTrained > 0) {
                val best = masteries.filter { it.attempts >= 1 }.maxByOrNull { it.empiricalRate }
                val weakest = masteries.filter { it.attempts >= 1 && it.empiricalRate < 0.7f }.minByOrNull { it.empiricalRate }
                if (best != null) {
                    add("Strongest action: ${best.actionCategory} (${(best.empiricalRate * 100).toInt()}% success across ${best.attempts} steps)")
                }
                if (weakest != null && weakest.actionCategory != best?.actionCategory) {
                    add("Needs caution: ${weakest.actionCategory} (${(weakest.empiricalRate * 100).toInt()}% success — auto-suggesting fallbacks)")
                }
                if (failingTargetCount > 0) {
                    add("Guarding against $failingTargetCount known-failing UI target(s) to prevent repeat errors")
                }
                add(
                    "More training = less error: 28→32→16→4 MLP v2 trained ${network.stepsTrained} steps + " +
                        "${network.consolidationRounds} replay rounds (${network.replaySize} memories · ${(network.errorRateEma * 100).toInt()}% err)",
                )
            }
        }

        val avgConf = if (network.stepsTrained > 0) {
            (confidenceSum / network.stepsTrained).coerceIn(0f, 1f)
        } else {
            0f
        }

        _snapshot.value = NeuralLearningSnapshot(
            stepsTrained = network.stepsTrained,
            accuracy = if (network.stepsTrained > 0) network.accuracyEma else 0.5f,
            avgLoss = if (network.stepsTrained > 0) network.avgLossEma else 0f,
            avgConfidence = avgConf,
            calibrationError = if (network.stepsTrained > 0) network.brierEma else 0f,
            errorRate = if (network.stepsTrained > 0) network.errorRateEma else 0f,
            replayCount = network.replaySize,
            consolidationRounds = network.consolidationRounds,
            knownFailingTargets = failingTargetCount,
            actionMasteries = masteries,
            recentEvents = recentEvents.toList(),
            topInsights = insights,
        )
    }

    private fun saveToDiskLocked() {
        val target = storageFile ?: return
        runCatching {
            target.parentFile?.mkdirs()
            val statsArr = JSONArray().apply {
                for ((cat, c) in actionStats) {
                    put(
                        JSONObject()
                            .put("cat", cat)
                            .put("att", c.attempts)
                            .put("suc", c.successes)
                            .put("psum", c.predictedSum.toDouble()),
                    )
                }
            }
            val appStatsArr = JSONArray().apply {
                for ((key, c) in appActionStats) {
                    put(
                        JSONObject()
                            .put("k", key)
                            .put("att", c.attempts)
                            .put("suc", c.successes)
                            .put("psum", c.predictedSum.toDouble()),
                    )
                }
            }
            val targetFailsArr = JSONArray().apply {
                for ((key, count) in targetFailures) {
                    put(
                        JSONObject()
                            .put("k", key)
                            .put("c", count),
                    )
                }
            }
            val eventsArr = JSONArray().apply {
                for (e in recentEvents) {
                    put(
                        JSONObject()
                            .put("id", e.id)
                            .put("ts", e.timestampMs)
                            .put("pkg", e.packageName)
                            .put("cat", e.actionCategory)
                            .put("lbl", e.targetLabel)
                            .put("ps", e.predictedSuccess.toDouble())
                            .put("perr", e.predictedErrorRisk.toDouble())
                            .put("pret", e.predictedRetryWorthIt.toDouble())
                            .put("ok", e.actualSucceeded)
                            .put("chg", e.screenChanged)
                            .put("err", e.errorDetected)
                            .put("loss", e.loss.toDouble())
                            .apply { e.recommendedAlternative?.let { put("alt", it) } },
                    )
                }
            }
            val root = JSONObject()
                .put("network", network.toJson())
                .put("confidenceSum", confidenceSum.toDouble())
                .put("stats", statsArr)
                .put("appStats", appStatsArr)
                .put("targetFails", targetFailsArr)
                .put("events", eventsArr)

            val tempFile = File(target.parentFile, "${target.name}.tmp")
            tempFile.writeText(root.toString())
            if (!tempFile.renameTo(target)) {
                target.writeText(root.toString())
                tempFile.delete()
            }
        }
    }

    private fun loadFromDisk() {
        val source = storageFile ?: return
        if (!source.exists()) return
        runCatching {
            val root = JSONObject(source.readText())
            root.optJSONObject("network")?.let { netObj ->
                network = StepNeuralNetwork.fromJson(netObj)
            }
            confidenceSum = root.optDouble("confidenceSum", 0.0).toFloat().coerceAtLeast(0f)
            actionStats.clear()
            val statsArr = root.optJSONArray("stats")
            if (statsArr != null) {
                for (i in 0 until statsArr.length()) {
                    val item = statsArr.optJSONObject(i) ?: continue
                    val cat = item.optString("cat").trim()
                    if (cat.isEmpty()) continue
                    actionStats[cat] = ActionCounter(
                        attempts = item.optInt("att", 0).coerceAtLeast(0),
                        successes = item.optInt("suc", 0).coerceAtLeast(0),
                        predictedSum = item.optDouble("psum", 0.0).toFloat().coerceAtLeast(0f),
                    )
                }
            }
            appActionStats.clear()
            val appStatsArr = root.optJSONArray("appStats")
            if (appStatsArr != null) {
                for (i in 0 until appStatsArr.length()) {
                    val item = appStatsArr.optJSONObject(i) ?: continue
                    val key = item.optString("k").trim()
                    if (key.isEmpty()) continue
                    appActionStats[key] = ActionCounter(
                        attempts = item.optInt("att", 0).coerceAtLeast(0),
                        successes = item.optInt("suc", 0).coerceAtLeast(0),
                        predictedSum = item.optDouble("psum", 0.0).toFloat().coerceAtLeast(0f),
                    )
                }
            }
            targetFailures.clear()
            val failsArr = root.optJSONArray("targetFails")
            if (failsArr != null) {
                for (i in 0 until failsArr.length()) {
                    val item = failsArr.optJSONObject(i) ?: continue
                    val key = item.optString("k").trim()
                    val count = item.optInt("c", 0).coerceIn(0, 20)
                    if (key.isNotEmpty() && count > 0) {
                        targetFailures[key] = count
                    }
                }
            }
            recentEvents.clear()
            val eventsArr = root.optJSONArray("events")
            if (eventsArr != null) {
                for (i in 0 until minOf(eventsArr.length(), MAX_RECENT_EVENTS)) {
                    val item = eventsArr.optJSONObject(i) ?: continue
                    recentEvents += LearnedStepEvent(
                        id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                        timestampMs = item.optLong("ts", 0L),
                        packageName = item.optString("pkg", "system"),
                        actionCategory = item.optString("cat", "other"),
                        targetLabel = item.optString("lbl", ""),
                        predictedSuccess = item.optDouble("ps", 0.5).toFloat(),
                        actualSucceeded = item.optBoolean("ok", false),
                        screenChanged = item.optBoolean("chg", false),
                        errorDetected = item.optBoolean("err", false),
                        loss = item.optDouble("loss", 0.0).toFloat(),
                        recommendedAlternative = item.optString("alt").takeIf { it.isNotBlank() },
                        predictedErrorRisk = item.optDouble("perr", 0.0).toFloat(),
                        predictedRetryWorthIt = item.optDouble("pret", 0.5).toFloat(),
                    )
                }
            }
        }
    }

    companion object {
        private const val MAX_RECENT_EVENTS = 30
        private const val MAX_APP_ACTION_ENTRIES = 160
        private const val MAX_TARGET_FAILURE_ENTRIES = 160
        private const val AUTO_CONSOLIDATE_INTERVAL = 12
        private const val MODEL_FILE_NAME = "stardive_neural_model.json"

        @Volatile
        private var instance: StepLearningEngine? = null

        fun forContext(context: Context): StepLearningEngine {
            return instance ?: synchronized(this) {
                instance ?: StepLearningEngine(
                    storageFile = File(context.applicationContext.filesDir, MODEL_FILE_NAME),
                ).also { instance = it }
            }
        }
    }
}

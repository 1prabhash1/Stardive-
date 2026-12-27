package com.example.core.neural

import android.content.Context
import com.example.core.protocol.ExternalAiBridge
import com.example.core.protocol.Observation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
    val actionMasteries: List<ActionMastery> = emptyList(),
    val recentEvents: List<LearnedStepEvent> = emptyList(),
    val topInsights: List<String> = emptyList(),
)

/**
 * Orchestrates on-device step-by-step neural learning across all Stardive execution engines.
 * Predicts outcomes before or during step execution, trains via backpropagation + replay
 * immediately after each step outcome, persists weights atomically to [storageFile], and
 * surfaces read-only advisory insights and alternative action suggestions.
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
        val features = StepFeatureExtractor.extractFeatures(
            toolName = toolName,
            targetKey = targetKey,
            observation = obs,
            userCommand = command,
            repeatedFailures = repeatedFailures,
        )
        network.predict(features)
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
        val features = StepFeatureExtractor.extractFeatures(
            toolName = toolName,
            targetKey = targetKey,
            observation = beforeObs ?: afterObs,
            userCommand = command,
            repeatedFailures = repeatedFailures,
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
            packageName = (afterObs?.appPackage ?: beforeObs?.appPackage).orEmpty().ifBlank { "system" },
            actionCategory = category,
            targetLabel = targetKey.trim().ifBlank { category }.take(48),
            predictedSuccess = prediction.pSuccess,
            actualSucceeded = succeeded,
            screenChanged = screenChanged,
            errorDetected = errorDetected,
            loss = metrics.loss,
            recommendedAlternative = alternative,
        )

        recentEvents.add(0, event)
        while (recentEvents.size > MAX_RECENT_EVENTS) {
            recentEvents.removeAt(recentEvents.lastIndex)
        }

        publishSnapshotLocked()
        saveToDiskLocked()
        event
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
        val isYtOrSummary = ExternalAiBridge.isYouTubeContext(obs, userUtterance = command)
        val candidates = buildList {
            add("scroll")
            add("open_app")
            add("open_url")
            add("read_screen")
            if (isYtOrSummary) add("choose_other_ai")
            add("tap")
            add("type_text")
        }.distinct().filter { it != failedCat }

        var bestTool: String? = null
        var bestScore = 0.35f
        for (candidate in candidates) {
            val features = StepFeatureExtractor.extractFeatures(
                toolName = candidate,
                targetKey = command.take(32),
                observation = obs,
                userCommand = command,
                repeatedFailures = 0,
            )
            val pred = network.predict(features)
            if (pred.confidence > bestScore) {
                bestScore = pred.confidence
                bestTool = candidate
            }
        }
        return bestTool
    }

    fun buildPromptGuidance(
        obs: Observation? = null,
        command: String = "",
    ): String = synchronized(lock) {
        if (network.stepsTrained < 2) return ""
        val snap = _snapshot.value
        val lines = mutableListOf<String>()
        lines += "NEURAL STEP ADVISORIES (read-only on-device statistics from ${snap.stepsTrained} learned steps; NEVER override safety guards or confirmations):"
        if (snap.actionMasteries.isNotEmpty()) {
            val summary = snap.actionMasteries.take(5).joinToString("; ") { m ->
                "${m.actionCategory}: ${(m.empiricalRate * 100).toInt()}% ok (${m.successes}/${m.attempts})"
            }
            lines += "- Action reliability: $summary"
        }
        if (obs != null) {
            val tapPred = network.predict(
                StepFeatureExtractor.extractFeatures("tap", "", obs, command),
            )
            if (tapPred.pErrorRisk >= 0.65f) {
                val alt = suggestAlternativeLocked(obs, command, "tap") ?: "open_url"
                lines += "- Caution: tapping on ${obs.appPackage.ifBlank { "this screen" }} has high error risk (${(tapPred.pErrorRisk * 100).toInt()}%); consider $alt."
            }
        }
        lines.joinToString("\n")
    }

    fun reset() = synchronized(lock) {
        network = StepNeuralNetwork()
        actionStats.clear()
        recentEvents.clear()
        confidenceSum = 0f
        publishSnapshotLocked()
        saveToDiskLocked()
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

        val insights = buildList {
            if (network.stepsTrained > 0) {
                val best = masteries.filter { it.attempts >= 1 }.maxByOrNull { it.empiricalRate }
                val weakest = masteries.filter { it.attempts >= 1 && it.empiricalRate < 0.7f }.minByOrNull { it.empiricalRate }
                if (best != null) {
                    add("Strongest action: ${best.actionCategory} (${(best.empiricalRate * 100).toInt()}% success across ${best.attempts} steps)")
                }
                if (weakest != null && weakest.actionCategory != best?.actionCategory) {
                    add("Needs caution: ${weakest.actionCategory} (${(weakest.empiricalRate * 100).toInt()}% success — prefer fallback when blocked)")
                }
                add("On-device 20→24→12→3 MLP updated across ${network.stepsTrained} steps (${(network.accuracyEma * 100).toInt()}% EMA accuracy)")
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
                    )
                }
            }
        }
    }

    companion object {
        private const val MAX_RECENT_EVENTS = 30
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

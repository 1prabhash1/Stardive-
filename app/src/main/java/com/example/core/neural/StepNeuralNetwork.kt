package com.example.core.neural

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Pure-Kotlin Multi-Layer Perceptron v2 (`28 -> 32 -> 16 -> 4`) trained online with
 * Adam, inverse-sqrt LR decay, error-weighted BCE loss, and Prioritized Experience Replay.
 *
 * Output heads:
 *  - [0] `pSuccess`: Probability the action succeeds on this screen.
 *  - [1] `pScreenChange`: Probability the action produces meaningful screen progress.
 *  - [2] `pErrorRisk`: Probability the action encounters an error / stuck screen.
 *  - [3] `pRetryWorthIt`: Probability retrying this action will achieve real progress.
 */
class StepNeuralNetwork(
    seed: Long = DEFAULT_SEED,
) {
    data class Prediction(
        val pSuccess: Float,
        val pScreenChange: Float,
        val pErrorRisk: Float,
        val confidence: Float,
        val pRetryWorthIt: Float = 0.5f,
    )

    data class TrainMetrics(
        val loss: Float,
        val accuracyEma: Float,
        val avgLossEma: Float,
        val brierEma: Float,
        val errorRateEma: Float,
        val stepsTrained: Int,
        val consolidationRounds: Int,
    )

    private data class ReplayTransition(
        val features: FloatArray,
        val targets: FloatArray,
        var priority: Float,
    )

    private class DenseLayer(
        val inSize: Int,
        val outSize: Int,
        rng: Random,
    ) {
        val weights = FloatArray(inSize * outSize)
        val biases = FloatArray(outSize)
        val mW = FloatArray(inSize * outSize)
        val vW = FloatArray(inSize * outSize)
        val mB = FloatArray(outSize)
        val vB = FloatArray(outSize)

        init {
            val std = sqrt(2.0 / inSize).toFloat()
            for (i in weights.indices) {
                weights[i] = ((rng.nextFloat() * 2f) - 1f) * std * 1.2f
            }
        }
    }

    private var adamStep: Int = 0
    var stepsTrained: Int = 0
        private set
    var consolidationRounds: Int = 0
        private set
    var accuracyEma: Float = 0.5f
        private set
    var avgLossEma: Float = 0.5f
        private set
    var brierEma: Float = 0.25f
        private set
    var errorRateEma: Float = 0.25f
        private set
    val replaySize: Int
        get() = replayBuffer.size

    private val rng = Random(seed)
    private val layer1 = DenseLayer(INPUT_DIM, HIDDEN1_DIM, rng)
    private val layer2 = DenseLayer(HIDDEN1_DIM, HIDDEN2_DIM, rng)
    private val layer3 = DenseLayer(HIDDEN2_DIM, OUTPUT_DIM, rng)
    private val replayBuffer = ArrayDeque<ReplayTransition>(MAX_REPLAY_CAPACITY)

    fun predict(features: FloatArray): Prediction {
        require(features.size == INPUT_DIM) { "Expected $INPUT_DIM features, got ${features.size}" }
        val (_, _, out) = forward(features)
        val pSuccess = out[0].coerceIn(0f, 1f)
        val pChange = out[1].coerceIn(0f, 1f)
        val pError = out[2].coerceIn(0f, 1f)
        val pRetry = out[3].coerceIn(0f, 1f)
        val confidence = (
            pSuccess * 0.50f +
                pChange * 0.15f +
                (1f - pError) * 0.20f +
                pRetry * 0.15f
            ).coerceIn(0f, 1f)
        return Prediction(
            pSuccess = pSuccess,
            pScreenChange = pChange,
            pErrorRisk = pError,
            confidence = confidence,
            pRetryWorthIt = pRetry,
        )
    }

    fun trainStep(
        features: FloatArray,
        succeeded: Boolean,
        screenChanged: Boolean,
        errorDetected: Boolean,
    ): TrainMetrics {
        require(features.size == INPUT_DIM) { "Expected $INPUT_DIM features, got ${features.size}" }
        val retryTarget = when {
            succeeded && screenChanged -> 1f
            errorDetected || (!succeeded && !screenChanged) -> 0f
            else -> 0.5f
        }
        val targets = floatArrayOf(
            if (succeeded) 1f else 0f,
            if (screenChanged) 1f else 0f,
            if (errorDetected) 1f else 0f,
            retryTarget,
        )

        // Pre-update prediction accuracy, error-rate EMA & Brier calibration tracking
        val prePred = predict(features)
        val predictedSuccessBool = prePred.pSuccess >= 0.5f
        val correctNow = if (predictedSuccessBool == succeeded) 1f else 0f
        val isErrorNow = if (errorDetected || !succeeded) 1f else 0f
        val brierNow = (prePred.pSuccess - targets[0]) * (prePred.pSuccess - targets[0])
        if (stepsTrained == 0) {
            accuracyEma = correctNow
            brierEma = brierNow
            errorRateEma = isErrorNow
        } else {
            accuracyEma = accuracyEma * (1f - EMA_ALPHA) + correctNow * EMA_ALPHA
            brierEma = brierEma * (1f - EMA_ALPHA) + brierNow * EMA_ALPHA
            errorRateEma = errorRateEma * (1f - EMA_ALPHA) + isErrorNow * EMA_ALPHA
        }

        val currentLr = effectiveLearningRate()
        // More training passes on errors so mistakes rapidly reduce future error risk
        val onlineBoost = if (errorDetected || !succeeded) 1.18f else 1f
        var loss = applySingleBackprop(features, targets, currentLr * onlineBoost)
        loss = (loss + applySingleBackprop(features, targets, currentLr * 0.72f)) * 0.5f
        if (errorDetected || !succeeded) {
            loss = (loss + applySingleBackprop(features, targets, currentLr * 0.55f)) * 0.5f
        }

        // Training-scaled Prioritized Experience Replay: batch grows with experience (10..24)
        if (replayBuffer.isNotEmpty()) {
            val dynamicBatch = adaptiveReplayBatchSize()
            val replayIndices = selectReplayIndices(minOf(dynamicBatch, replayBuffer.size))
            for (idx in replayIndices) {
                val sample = replayBuffer[idx]
                val sampleLoss = applySingleBackprop(sample.features, sample.targets, currentLr * 0.58f)
                val isErrorSample = sample.targets[2] > 0.5f || sample.targets[0] < 0.5f
                sample.priority = (sampleLoss + if (isErrorSample) ERROR_PRIORITY_BOOST else 0.1f).coerceIn(0.05f, 10f)
            }
        }

        val newPriority = (loss + if (errorDetected || !succeeded) ERROR_PRIORITY_BOOST else 0.1f).coerceIn(0.05f, 10f)
        if (replayBuffer.size >= MAX_REPLAY_CAPACITY) {
            evictLowestPriorityOldTransition()
        }
        replayBuffer.addLast(ReplayTransition(features.copyOf(), targets, newPriority))

        stepsTrained++
        avgLossEma = if (stepsTrained == 1) {
            loss
        } else {
            avgLossEma * (1f - EMA_ALPHA) + loss * EMA_ALPHA
        }

        return TrainMetrics(
            loss = loss,
            accuracyEma = accuracyEma,
            avgLossEma = avgLossEma,
            brierEma = brierEma,
            errorRateEma = errorRateEma,
            stepsTrained = stepsTrained,
            consolidationRounds = consolidationRounds,
        )
    }

    /**
     * Runs a focused replay consolidation epoch on stored high-priority error and hard transitions
     * so more training continuously drives down loss and prevents repeated automation errors.
     */
    fun consolidateEpoch(maxSamples: Int = 36): TrainMetrics {
        if (replayBuffer.isEmpty()) {
            return TrainMetrics(
                loss = avgLossEma,
                accuracyEma = accuracyEma,
                avgLossEma = avgLossEma,
                brierEma = brierEma,
                errorRateEma = errorRateEma,
                stepsTrained = stepsTrained,
                consolidationRounds = consolidationRounds,
            )
        }
        val lr = effectiveLearningRate() * 0.45f
        val indices = selectReplayIndices(minOf(maxSamples.coerceAtLeast(1), replayBuffer.size), priorityRatio = 0.65f)
        var lossSum = 0f
        var correctCount = 0
        for (idx in indices) {
            val sample = replayBuffer[idx]
            val prePred = predict(sample.features)
            val predictedOk = prePred.pSuccess >= 0.5f
            if (predictedOk == (sample.targets[0] >= 0.5f)) correctCount++
            val l = applySingleBackprop(sample.features, sample.targets, lr)
            val isErrorSample = sample.targets[2] > 0.5f || sample.targets[0] < 0.5f
            sample.priority = (l + if (isErrorSample) ERROR_PRIORITY_BOOST else 0.1f).coerceIn(0.05f, 10f)
            lossSum += l
        }
        val epochLoss = (lossSum / indices.size).coerceAtLeast(0f)
        val epochAcc = correctCount.toFloat() / indices.size
        avgLossEma = avgLossEma * 0.8f + epochLoss * 0.2f
        accuracyEma = accuracyEma * 0.85f + epochAcc * 0.15f
        consolidationRounds++
        return TrainMetrics(
            loss = epochLoss,
            accuracyEma = accuracyEma,
            avgLossEma = avgLossEma,
            brierEma = brierEma,
            errorRateEma = errorRateEma,
            stepsTrained = stepsTrained,
            consolidationRounds = consolidationRounds,
        )
    }

    private fun adaptiveReplayBatchSize(): Int {
        // More training history => larger replay batch (10 -> 24) to eliminate catastrophic forgetting
        val scaled = BASE_REPLAY_BATCH_SIZE + (stepsTrained / 16) + (replayBuffer.size / 64)
        return scaled.coerceIn(BASE_REPLAY_BATCH_SIZE, MAX_REPLAY_BATCH_SIZE)
    }

    private fun effectiveLearningRate(): Float {
        return (BASE_LEARNING_RATE / sqrt(1f + stepsTrained * LR_DECAY_RATE)).coerceAtLeast(MIN_LEARNING_RATE)
    }

    private fun selectReplayIndices(count: Int, priorityRatio: Float = 0.55f): List<Int> {
        val total = replayBuffer.size
        if (total <= count) return (0 until total).toList()
        val chosen = LinkedHashSet<Int>(count)
        // 1) Majority from highest-priority transitions (hard failures & high-loss steps)
        val prioritySlots = (count * priorityRatio).toInt().coerceIn(1, count)
        val sortedByPriority = replayBuffer.indices.sortedByDescending { replayBuffer[it].priority }
        for (idx in sortedByPriority) {
            if (chosen.size >= prioritySlots) break
            chosen.add(idx)
        }
        // 2) Fill remaining slots with deterministic strided coverage for non-forgetting
        var cursor = (adamStep * 7) % total
        var attempts = 0
        while (chosen.size < count && attempts < total * 2) {
            chosen.add((cursor + total) % total)
            cursor = (cursor + 19) % total
            attempts++
        }
        return chosen.toList()
    }

    private fun evictLowestPriorityOldTransition() {
        val searchLimit = (replayBuffer.size / 2).coerceAtLeast(1)
        var minIdx = 0
        var minPriority = Float.MAX_VALUE
        for (i in 0 until searchLimit) {
            val p = replayBuffer[i].priority
            if (p < minPriority) {
                minPriority = p
                minIdx = i
            }
        }
        replayBuffer.removeAt(minIdx)
    }

    private fun applySingleBackprop(
        x: FloatArray,
        target: FloatArray,
        lr: Float,
    ): Float {
        val (a1, a2, a3) = forward(x)

        var weightedBce = 0f
        var weightSum = 0f
        val dz3 = FloatArray(OUTPUT_DIM)
        for (k in 0 until OUTPUT_DIM) {
            val p = a3[k].coerceIn(1e-6f, 1f - 1e-6f)
            val y = target[k]
            val sampleWeight = when {
                k == 2 && y >= 0.5f -> ERROR_POS_WEIGHT
                k == 0 && y < 0.5f -> FAILURE_NEG_WEIGHT
                k == 3 && y < 0.5f -> NO_RETRY_NEG_WEIGHT
                else -> 1f
            }
            weightedBce -= sampleWeight * (y * ln(p) + (1f - y) * ln(1f - p))
            weightSum += sampleWeight
            dz3[k] = ((a3[k] - y) * sampleWeight).coerceIn(-MAX_GRAD, MAX_GRAD)
        }
        val loss = weightedBce / weightSum.coerceAtLeast(1f)

        // Layer 3 gradients
        val dw3 = FloatArray(layer3.weights.size)
        val da2 = FloatArray(HIDDEN2_DIM)
        for (j in 0 until HIDDEN2_DIM) {
            var acc = 0f
            val base = j * OUTPUT_DIM
            for (k in 0 until OUTPUT_DIM) {
                dw3[base + k] = (a2[j] * dz3[k]).coerceIn(-MAX_GRAD, MAX_GRAD)
                acc += layer3.weights[base + k] * dz3[k]
            }
            da2[j] = acc
        }

        // Layer 2 delta (LeakyReLU derivative)
        val dz2 = FloatArray(HIDDEN2_DIM)
        for (j in 0 until HIDDEN2_DIM) {
            val actDeriv = if (a2[j] > 0f) 1f else LEAKY_ALPHA
            dz2[j] = (da2[j] * actDeriv).coerceIn(-MAX_GRAD, MAX_GRAD)
        }
        val dw2 = FloatArray(layer2.weights.size)
        val da1 = FloatArray(HIDDEN1_DIM)
        for (i in 0 until HIDDEN1_DIM) {
            var acc = 0f
            val base = i * HIDDEN2_DIM
            for (j in 0 until HIDDEN2_DIM) {
                dw2[base + j] = (a1[i] * dz2[j]).coerceIn(-MAX_GRAD, MAX_GRAD)
                acc += layer2.weights[base + j] * dz2[j]
            }
            da1[i] = acc
        }

        // Layer 1 delta
        val dz1 = FloatArray(HIDDEN1_DIM)
        for (i in 0 until HIDDEN1_DIM) {
            val actDeriv = if (a1[i] > 0f) 1f else LEAKY_ALPHA
            dz1[i] = (da1[i] * actDeriv).coerceIn(-MAX_GRAD, MAX_GRAD)
        }
        val dw1 = FloatArray(layer1.weights.size)
        for (i in 0 until INPUT_DIM) {
            val base = i * HIDDEN1_DIM
            for (j in 0 until HIDDEN1_DIM) {
                dw1[base + j] = (x[i] * dz1[j]).coerceIn(-MAX_GRAD, MAX_GRAD)
            }
        }

        adamStep++
        applyAdam(layer3, dw3, dz3, lr, adamStep)
        applyAdam(layer2, dw2, dz2, lr, adamStep)
        applyAdam(layer1, dw1, dz1, lr, adamStep)

        return if (loss.isFinite()) loss else 0f
    }

    private fun applyAdam(
        layer: DenseLayer,
        gradW: FloatArray,
        gradB: FloatArray,
        lr: Float,
        t: Int,
    ) {
        val bc1 = 1f - pow(ADAM_BETA1, t)
        val bc2 = 1f - pow(ADAM_BETA2, t)

        for (i in layer.weights.indices) {
            val g = (gradW[i] + L2_DECAY * layer.weights[i]).coerceIn(-MAX_GRAD, MAX_GRAD)
            layer.mW[i] = ADAM_BETA1 * layer.mW[i] + (1f - ADAM_BETA1) * g
            layer.vW[i] = ADAM_BETA2 * layer.vW[i] + (1f - ADAM_BETA2) * g * g
            val mHat = layer.mW[i] / bc1
            val vHat = layer.vW[i] / bc2
            layer.weights[i] -= lr * mHat / (sqrt(vHat) + ADAM_EPS)
        }
        for (i in layer.biases.indices) {
            val g = gradB[i].coerceIn(-MAX_GRAD, MAX_GRAD)
            layer.mB[i] = ADAM_BETA1 * layer.mB[i] + (1f - ADAM_BETA1) * g
            layer.vB[i] = ADAM_BETA2 * layer.vB[i] + (1f - ADAM_BETA2) * g * g
            val mHat = layer.mB[i] / bc1
            val vHat = layer.vB[i] / bc2
            layer.biases[i] -= lr * mHat / (sqrt(vHat) + ADAM_EPS)
        }
    }

    private fun forward(x: FloatArray): Triple<FloatArray, FloatArray, FloatArray> {
        val a1 = FloatArray(HIDDEN1_DIM)
        for (j in 0 until HIDDEN1_DIM) {
            var sum = layer1.biases[j]
            for (i in 0 until INPUT_DIM) {
                sum += x[i] * layer1.weights[i * HIDDEN1_DIM + j]
            }
            a1[j] = if (sum >= 0f) sum else sum * LEAKY_ALPHA
        }

        val a2 = FloatArray(HIDDEN2_DIM)
        for (j in 0 until HIDDEN2_DIM) {
            var sum = layer2.biases[j]
            for (i in 0 until HIDDEN1_DIM) {
                sum += a1[i] * layer2.weights[i * HIDDEN2_DIM + j]
            }
            a2[j] = if (sum >= 0f) sum else sum * LEAKY_ALPHA
        }

        val a3 = FloatArray(OUTPUT_DIM)
        for (k in 0 until OUTPUT_DIM) {
            var sum = layer3.biases[k]
            for (j in 0 until HIDDEN2_DIM) {
                sum += a2[j] * layer3.weights[j * OUTPUT_DIM + k]
            }
            a3[k] = sigmoid(sum)
        }

        return Triple(a1, a2, a3)
    }

    fun toJson(): JSONObject {
        val replayArr = JSONArray().apply {
            for (tr in replayBuffer) {
                put(
                    JSONObject()
                        .put("f", floatArrayToJson(tr.features))
                        .put("t", floatArrayToJson(tr.targets))
                        .put("p", tr.priority.toDouble()),
                )
            }
        }
        return JSONObject()
            .put("version", MODEL_VERSION)
            .put("inDim", INPUT_DIM)
            .put("outDim", OUTPUT_DIM)
            .put("adamStep", adamStep)
            .put("stepsTrained", stepsTrained)
            .put("consolidationRounds", consolidationRounds)
            .put("accuracyEma", accuracyEma.toDouble())
            .put("avgLossEma", avgLossEma.toDouble())
            .put("brierEma", brierEma.toDouble())
            .put("errorRateEma", errorRateEma.toDouble())
            .put("l1", layerToJson(layer1))
            .put("l2", layerToJson(layer2))
            .put("l3", layerToJson(layer3))
            .put("replay", replayArr)
    }

    companion object {
        const val MODEL_VERSION = 2
        const val INPUT_DIM = StepFeatureExtractor.INPUT_DIM
        const val HIDDEN1_DIM = 32
        const val HIDDEN2_DIM = 16
        const val OUTPUT_DIM = 4

        private const val DEFAULT_SEED = 421337L
        private const val MAX_REPLAY_CAPACITY = 512
        private const val BASE_REPLAY_BATCH_SIZE = 10
        private const val MAX_REPLAY_BATCH_SIZE = 24
        private const val LEAKY_ALPHA = 0.05f
        private const val BASE_LEARNING_RATE = 0.016f
        private const val MIN_LEARNING_RATE = 0.0025f
        private const val LR_DECAY_RATE = 0.004f
        private const val L2_DECAY = 1e-4f
        private const val MAX_GRAD = 2.0f
        private const val ERROR_POS_WEIGHT = 2.4f
        private const val FAILURE_NEG_WEIGHT = 1.8f
        private const val NO_RETRY_NEG_WEIGHT = 1.5f
        private const val ERROR_PRIORITY_BOOST = 0.55f
        private const val ADAM_BETA1 = 0.9f
        private const val ADAM_BETA2 = 0.999f
        private const val ADAM_EPS = 1e-8f
        private const val EMA_ALPHA = 0.12f

        fun fromJson(obj: JSONObject): StepNeuralNetwork {
            val version = obj.optInt("version", 1)
            val savedIn = obj.optInt("inDim", -1)
            val savedOut = obj.optInt("outDim", -1)
            // Graceful migration: legacy v1 or mismatched architecture resets cleanly to fresh v2 weights
            if (version < MODEL_VERSION || savedIn != INPUT_DIM || savedOut != OUTPUT_DIM) {
                return StepNeuralNetwork()
            }

            val net = StepNeuralNetwork()
            val l1Obj = obj.optJSONObject("l1") ?: return StepNeuralNetwork()
            val l2Obj = obj.optJSONObject("l2") ?: return StepNeuralNetwork()
            val l3Obj = obj.optJSONObject("l3") ?: return StepNeuralNetwork()
            if (!readLayerExact(l1Obj, net.layer1) ||
                !readLayerExact(l2Obj, net.layer2) ||
                !readLayerExact(l3Obj, net.layer3)
            ) {
                return StepNeuralNetwork()
            }

            net.adamStep = obj.optInt("adamStep", 0).coerceAtLeast(0)
            net.stepsTrained = obj.optInt("stepsTrained", 0).coerceAtLeast(0)
            net.consolidationRounds = obj.optInt("consolidationRounds", 0).coerceAtLeast(0)
            net.accuracyEma = obj.optDouble("accuracyEma", 0.5).toFloat().coerceIn(0f, 1f)
            net.avgLossEma = obj.optDouble("avgLossEma", 0.5).toFloat().coerceAtLeast(0f)
            net.brierEma = obj.optDouble("brierEma", 0.25).toFloat().coerceIn(0f, 1f)
            net.errorRateEma = obj.optDouble("errorRateEma", 0.25).toFloat().coerceIn(0f, 1f)

            val replayArr = obj.optJSONArray("replay")
            if (replayArr != null) {
                net.replayBuffer.clear()
                for (i in 0 until minOf(replayArr.length(), MAX_REPLAY_CAPACITY)) {
                    val item = replayArr.optJSONObject(i) ?: continue
                    val f = jsonToFloatArray(item.optJSONArray("f"), INPUT_DIM) ?: continue
                    val t = jsonToFloatArray(item.optJSONArray("t"), OUTPUT_DIM) ?: continue
                    val p = item.optDouble("p", 0.5).toFloat().coerceIn(0.05f, 10f)
                    net.replayBuffer.addLast(ReplayTransition(f, t, p))
                }
            }
            return net
        }

        private fun sigmoid(z: Float): Float {
            val clamped = z.coerceIn(-20f, 20f)
            return (1.0 / (1.0 + exp(-clamped.toDouble()))).toFloat()
        }

        private fun pow(base: Float, expVal: Int): Float {
            var res = 1.0
            val b = base.toDouble()
            repeat(expVal.coerceAtMost(10_000)) { res *= b }
            return res.toFloat().coerceAtLeast(1e-12f)
        }

        private fun layerToJson(layer: DenseLayer): JSONObject = JSONObject()
            .put("w", floatArrayToJson(layer.weights))
            .put("b", floatArrayToJson(layer.biases))
            .put("mw", floatArrayToJson(layer.mW))
            .put("vw", floatArrayToJson(layer.vW))
            .put("mb", floatArrayToJson(layer.mB))
            .put("vb", floatArrayToJson(layer.vB))

        private fun readLayerExact(obj: JSONObject, target: DenseLayer): Boolean {
            val w = jsonToFloatArray(obj.optJSONArray("w"), target.weights.size) ?: return false
            val b = jsonToFloatArray(obj.optJSONArray("b"), target.biases.size) ?: return false
            val mw = jsonToFloatArray(obj.optJSONArray("mw"), target.mW.size) ?: return false
            val vw = jsonToFloatArray(obj.optJSONArray("vw"), target.vW.size) ?: return false
            val mb = jsonToFloatArray(obj.optJSONArray("mb"), target.mB.size) ?: return false
            val vb = jsonToFloatArray(obj.optJSONArray("vb"), target.vB.size) ?: return false
            w.copyInto(target.weights)
            b.copyInto(target.biases)
            mw.copyInto(target.mW)
            vw.copyInto(target.vW)
            mb.copyInto(target.mB)
            vb.copyInto(target.vB)
            return true
        }

        private fun floatArrayToJson(arr: FloatArray): JSONArray = JSONArray().apply {
            for (v in arr) {
                put(if (v.isFinite()) v.toDouble() else 0.0)
            }
        }

        private fun jsonToFloatArray(arr: JSONArray?, expectedSize: Int): FloatArray? {
            if (arr == null || arr.length() != expectedSize) return null
            return FloatArray(expectedSize) { idx ->
                val v = arr.optDouble(idx, 0.0).toFloat()
                if (v.isFinite()) v else 0f
            }
        }
    }
}

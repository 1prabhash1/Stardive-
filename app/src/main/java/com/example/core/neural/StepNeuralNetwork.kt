package com.example.core.neural

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Pure-Kotlin Multi-Layer Perceptron (`20 -> 24 -> 12 -> 3`) trained online with Adam + Experience Replay.
 *
 * Output heads:
 *  - [0] `pSuccess`: Probability the action succeeds on this screen.
 *  - [1] `pScreenChange`: Probability the action produces meaningful screen progress.
 *  - [2] `pErrorRisk`: Probability the action encounters an error / stuck screen.
 */
class StepNeuralNetwork(
    seed: Long = DEFAULT_SEED,
) {
    data class Prediction(
        val pSuccess: Float,
        val pScreenChange: Float,
        val pErrorRisk: Float,
        val confidence: Float,
    )

    data class TrainMetrics(
        val loss: Float,
        val accuracyEma: Float,
        val avgLossEma: Float,
        val stepsTrained: Int,
    )

    private data class ReplayTransition(
        val features: FloatArray,
        val targets: FloatArray,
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
                weights[i] = ((rng.nextFloat() * 2f) - 1f) * std * 1.25f
            }
        }
    }

    private var adamStep: Int = 0
    var stepsTrained: Int = 0
        private set
    var accuracyEma: Float = 0.5f
        private set
    var avgLossEma: Float = 0.5f
        private set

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
        val confidence = (pSuccess * 0.65f + pChange * 0.20f + (1f - pError) * 0.15f).coerceIn(0f, 1f)
        return Prediction(
            pSuccess = pSuccess,
            pScreenChange = pChange,
            pErrorRisk = pError,
            confidence = confidence,
        )
    }

    fun trainStep(
        features: FloatArray,
        succeeded: Boolean,
        screenChanged: Boolean,
        errorDetected: Boolean,
    ): TrainMetrics {
        require(features.size == INPUT_DIM) { "Expected $INPUT_DIM features, got ${features.size}" }
        val targets = floatArrayOf(
            if (succeeded) 1f else 0f,
            if (screenChanged) 1f else 0f,
            if (errorDetected) 1f else 0f,
        )

        // Pre-update prediction accuracy tracking
        val prePred = predict(features)
        val predictedSuccessBool = prePred.pSuccess >= 0.5f
        val correctNow = if (predictedSuccessBool == succeeded) 1f else 0f
        accuracyEma = if (stepsTrained == 0) {
            correctNow
        } else {
            accuracyEma * (1f - EMA_ALPHA) + correctNow * EMA_ALPHA
        }

        // Perform 2 online updates on current sample so repeated failures/successes adapt rapidly
        var loss = applySingleBackprop(features, targets, LEARNING_RATE)
        loss = (loss + applySingleBackprop(features, targets, LEARNING_RATE * 0.7f)) * 0.5f

        // Experience replay on up to 6 prior transitions to avoid catastrophic forgetting
        if (replayBuffer.isNotEmpty()) {
            val replayCount = minOf(REPLAY_BATCH_SIZE, replayBuffer.size)
            val total = replayBuffer.size
            for (r in 0 until replayCount) {
                val idx = ((adamStep + r * 17) % total + total) % total
                val sample = replayBuffer[idx]
                applySingleBackprop(sample.features, sample.targets, LEARNING_RATE * 0.65f)
            }
        }

        if (replayBuffer.size >= MAX_REPLAY_CAPACITY) {
            replayBuffer.removeFirst()
        }
        replayBuffer.addLast(ReplayTransition(features.copyOf(), targets))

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
            stepsTrained = stepsTrained,
        )
    }

    private fun applySingleBackprop(
        x: FloatArray,
        target: FloatArray,
        lr: Float,
    ): Float {
        val (a1, a2, a3) = forward(x)

        var bce = 0f
        val dz3 = FloatArray(OUTPUT_DIM)
        for (k in 0 until OUTPUT_DIM) {
            val p = a3[k].coerceIn(1e-6f, 1f - 1e-6f)
            val y = target[k]
            bce -= (y * ln(p) + (1f - y) * ln(1f - p))
            // Exact derivative of BCE + sigmoid wrt z3
            dz3[k] = (a3[k] - y).coerceIn(-MAX_GRAD, MAX_GRAD)
        }
        val loss = bce / OUTPUT_DIM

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

        return loss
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
                        .put("t", floatArrayToJson(tr.targets)),
                )
            }
        }
        return JSONObject()
            .put("version", 1)
            .put("adamStep", adamStep)
            .put("stepsTrained", stepsTrained)
            .put("accuracyEma", accuracyEma.toDouble())
            .put("avgLossEma", avgLossEma.toDouble())
            .put("l1", layerToJson(layer1))
            .put("l2", layerToJson(layer2))
            .put("l3", layerToJson(layer3))
            .put("replay", replayArr)
    }

    companion object {
        const val INPUT_DIM = StepFeatureExtractor.INPUT_DIM
        const val HIDDEN1_DIM = 24
        const val HIDDEN2_DIM = 12
        const val OUTPUT_DIM = 3
        private const val DEFAULT_SEED = 421337L
        private const val MAX_REPLAY_CAPACITY = 96
        private const val REPLAY_BATCH_SIZE = 6
        private const val LEAKY_ALPHA = 0.05f
        private const val LEARNING_RATE = 0.015f
        private const val L2_DECAY = 1e-4f
        private const val MAX_GRAD = 2.0f
        private const val ADAM_BETA1 = 0.9f
        private const val ADAM_BETA2 = 0.999f
        private const val ADAM_EPS = 1e-8f
        private const val EMA_ALPHA = 0.12f

        fun fromJson(obj: JSONObject): StepNeuralNetwork {
            val net = StepNeuralNetwork()
            net.adamStep = obj.optInt("adamStep", 0).coerceAtLeast(0)
            net.stepsTrained = obj.optInt("stepsTrained", 0).coerceAtLeast(0)
            net.accuracyEma = obj.optDouble("accuracyEma", 0.5).toFloat().coerceIn(0f, 1f)
            net.avgLossEma = obj.optDouble("avgLossEma", 0.5).toFloat().coerceAtLeast(0f)

            obj.optJSONObject("l1")?.let { readLayer(it, net.layer1) }
            obj.optJSONObject("l2")?.let { readLayer(it, net.layer2) }
            obj.optJSONObject("l3")?.let { readLayer(it, net.layer3) }

            val replayArr = obj.optJSONArray("replay")
            if (replayArr != null) {
                net.replayBuffer.clear()
                for (i in 0 until replayArr.length()) {
                    val item = replayArr.optJSONObject(i) ?: continue
                    val f = jsonToFloatArray(item.optJSONArray("f"), INPUT_DIM) ?: continue
                    val t = jsonToFloatArray(item.optJSONArray("t"), OUTPUT_DIM) ?: continue
                    net.replayBuffer.addLast(ReplayTransition(f, t))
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

        private fun readLayer(obj: JSONObject, target: DenseLayer) {
            jsonToFloatArray(obj.optJSONArray("w"), target.weights.size)?.copyInto(target.weights)
            jsonToFloatArray(obj.optJSONArray("b"), target.biases.size)?.copyInto(target.biases)
            jsonToFloatArray(obj.optJSONArray("mw"), target.mW.size)?.copyInto(target.mW)
            jsonToFloatArray(obj.optJSONArray("vw"), target.vW.size)?.copyInto(target.vW)
            jsonToFloatArray(obj.optJSONArray("mb"), target.mB.size)?.copyInto(target.mB)
            jsonToFloatArray(obj.optJSONArray("vb"), target.vB.size)?.copyInto(target.vB)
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

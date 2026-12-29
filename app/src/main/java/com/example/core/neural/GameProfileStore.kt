package com.example.core.neural

import android.content.Context
import org.json.JSONObject
import java.io.File

/** Discrete actions supported by Stardive's on-device reinforcement-learning game agent. */
enum class GameAction(
    val label: String,
    val isTap: Boolean = false,
    val isSwipe: Boolean = false,
) {
    IDLE("Wait"),
    TAP_CENTER("Tap Center", isTap = true),
    TAP_TOP("Tap Top", isTap = true),
    TAP_BOTTOM("Tap Bottom", isTap = true),
    TAP_LEFT("Tap Left", isTap = true),
    TAP_RIGHT("Tap Right", isTap = true),
    SWIPE_UP("Swipe Up", isSwipe = true),
    SWIPE_DOWN("Swipe Down", isSwipe = true),
    SWIPE_LEFT("Swipe Left", isSwipe = true),
    SWIPE_RIGHT("Swipe Right", isSwipe = true),
}

/**
 * Local storage helper for neural game starter weights delivered via verified data-only OTA packs.
 * Stored in `noBackupFilesDir/neural/` so temporary model tuning stays private and off backup.
 */
object GameProfileStore {

    private const val NEURAL_DIR = "neural"
    private const val STARTER_WEIGHTS_FILE = "starter_weights.json"

    private fun neuralDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, NEURAL_DIR).apply { mkdirs() }

    fun starterWeightsFile(context: Context): File =
        File(neuralDir(context), STARTER_WEIGHTS_FILE)

    fun saveStarterWeightsPack(context: Context, weights: JSONObject) {
        val target = starterWeightsFile(context)
        val tmp = File(target.parentFile, ".tmp_$STARTER_WEIGHTS_FILE")
        tmp.writeText(weights.toString())
        if (!tmp.renameTo(target)) {
            target.writeText(weights.toString())
            tmp.delete()
        }
    }

    fun loadStarterWeightsPack(context: Context): JSONObject? {
        val file = starterWeightsFile(context)
        if (!file.isFile) return null
        return runCatching { JSONObject(file.readText()) }.getOrNull()
    }
}

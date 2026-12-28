package com.example.core.offline

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.core.protocol.ScreenElement
import com.example.service.StardiveAccessibilityService
import com.example.speech.MyVoiceCatalog
import com.example.speech.SherpaVoiceCatalog

enum class ReadinessStatus {
    PASS,
    WARN,
    FAIL,
}

data class ReadinessItem(
    val id: String,
    val title: String,
    val status: ReadinessStatus,
    val detail: String,
)

data class OfflineReadinessReport(
    val items: List<ReadinessItem>,
    val isAirplaneModeOn: Boolean,
    val isNetworkConnected: Boolean,
    val testedAtMs: Long = System.currentTimeMillis(),
) {
    val failedItems: List<ReadinessItem>
        get() = items.filter { it.status == ReadinessStatus.FAIL }

    val passedCount: Int
        get() = items.count { it.status == ReadinessStatus.PASS }

    val allCriticalReady: Boolean
        get() = failedItems.isEmpty()
}

/**
 * Evaluates Offline Mode readiness (model, speech input, voice, permissions, airplane mode)
 * and runs a purely local self-test reporting exactly what failed without any network calls.
 */
object OfflineReadinessChecker {

    fun check(context: Context): OfflineReadinessReport {
        val app = context.applicationContext
        val specs = OfflineModelCatalog.readDeviceSpecs(app)
        val airplaneOn = isAirplaneModeOn(app)
        val netConnected = isNetworkConnected(app)

        val downloadedModels = OfflineModelCatalog.downloadedModelIds(app)
        val activeModelId = OfflineModeStore.current(app).selectedModelId ?: downloadedModels.firstOrNull()
        val activeModelSpec = OfflineModelCatalog.findSpec(activeModelId)

        val installedVosk = VoskCatalog.installedModelIds(app)
        val activeVoskId = OfflineModeStore.current(app).activeVoskModelId ?: installedVosk.firstOrNull()
        val activeVoskSpec = VoskCatalog.findSpec(activeVoskId)

        val installedPiper = SherpaVoiceCatalog.installedVoiceIds(app)
        val myVoiceReady = MyVoiceCatalog.isReadyToSpeak(app)

        val micGranted = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        val a11yOn = StardiveAccessibilityService.instance.value != null

        val items = buildList {
            // 1. Hardware ABI
            add(
                ReadinessItem(
                    id = "abi",
                    title = "Device architecture (arm64-v8a)",
                    status = if (specs.isArm64) ReadinessStatus.PASS else ReadinessStatus.WARN,
                    detail = if (specs.isArm64) {
                        "arm64-v8a supported · ${specs.ramLabel()} · ${specs.storageLabel()}"
                    } else {
                        "Detected ${specs.primaryAbi}. Local llama.cpp requires arm64-v8a."
                    },
                ),
            )

            // 2. Brain (GGUF model)
            add(
                ReadinessItem(
                    id = "model",
                    title = "Offline AI model (GGUF)",
                    status = if (activeModelSpec != null) ReadinessStatus.PASS else ReadinessStatus.FAIL,
                    detail = if (activeModelSpec != null) {
                        val file = OfflineModelCatalog.modelFile(app, activeModelSpec)
                        val validHeader = OfflineModelCatalog.hasGgufMagic(file)
                        if (validHeader) {
                            "${activeModelSpec.displayName} ready (${activeModelSpec.approxSizeLabel})"
                        } else {
                            "${activeModelSpec.displayName} file is corrupted — re-download."
                        }
                    } else {
                        "No GGUF model downloaded. Open Engine Setup to install one."
                    },
                ),
            )

            // 3. Speech input (Vosk)
            add(
                ReadinessItem(
                    id = "speech_input",
                    title = "Speech input (Vosk)",
                    status = if (activeVoskSpec != null) ReadinessStatus.PASS else ReadinessStatus.FAIL,
                    detail = if (activeVoskSpec != null) {
                        "${activeVoskSpec.displayName} installed (${activeVoskSpec.approxSizeLabel})"
                    } else {
                        "No Vosk speech model installed. Download Hindi or English (India)."
                    },
                ),
            )

            // 4. Voice output (Piper / My Voice / Android fallback)
            val voiceStatus = when {
                myVoiceReady || installedPiper.isNotEmpty() -> ReadinessStatus.PASS
                else -> ReadinessStatus.WARN
            }
            val voiceDetail = buildString {
                if (installedPiper.isNotEmpty()) {
                    append("${installedPiper.size} Piper voice(s) installed")
                } else {
                    append("No Piper voice installed (will fall back to Android offline voice)")
                }
                if (myVoiceReady) append(" · My Voice encrypted & ready (EN)")
            }
            add(
                ReadinessItem(
                    id = "voice_output",
                    title = "Voice output (sherpa-onnx)",
                    status = voiceStatus,
                    detail = voiceDetail,
                ),
            )

            // 5. Permissions
            val permStatus = when {
                micGranted && a11yOn -> ReadinessStatus.PASS
                micGranted || a11yOn -> ReadinessStatus.WARN
                else -> ReadinessStatus.FAIL
            }
            val missingPerms = buildList {
                if (!micGranted) add("Microphone")
                if (!a11yOn) add("Accessibility Control")
            }
            add(
                ReadinessItem(
                    id = "permissions",
                    title = "Permissions",
                    status = permStatus,
                    detail = if (missingPerms.isEmpty()) {
                        "Microphone & Accessibility Control granted"
                    } else {
                        "Missing: ${missingPerms.joinToString(", ")}"
                    },
                ),
            )

            // 6. Fixed rules & Safety guard self-check
            val rulesOk = OfflineFixedRuleParser.parse("turn on torch") is FixedOfflineCommand.SetTorch &&
                OfflineFixedRuleParser.parse("open settings") is FixedOfflineCommand.OpenApp &&
                OfflineSafetyGuard.requiresConfirmation("call mom") &&
                OfflineSafetyGuard.isTypingBlocked(
                    ScreenElement(1, "Password", "Password", "pwd", 0.0, 0.0, 100.0, 40.0, isPassword = true),
                    "1234",
                ) != null
            add(
                ReadinessItem(
                    id = "safety",
                    title = "Fixed rules & safety guard",
                    status = if (rulesOk) ReadinessStatus.PASS else ReadinessStatus.FAIL,
                    detail = if (rulesOk) {
                        "Rules OK · Confirmations enforced · Passwords/OTPs blocked"
                    } else {
                        "Safety self-check failed."
                    },
                ),
            )

            // 7. Airplane mode / offline isolation
            add(
                ReadinessItem(
                    id = "airplane",
                    title = "Airplane mode check",
                    status = when {
                        airplaneOn && !netConnected -> ReadinessStatus.PASS
                        !netConnected -> ReadinessStatus.PASS
                        else -> ReadinessStatus.WARN
                    },
                    detail = when {
                        airplaneOn && !netConnected -> "Airplane mode ON · Verified zero network"
                        !netConnected -> "No network connection · Ready for offline test"
                        else -> "Device is online. Turn on Airplane mode to verify zero-cloud operation."
                    },
                ),
            )
        }

        return OfflineReadinessReport(
            items = items,
            isAirplaneModeOn = airplaneOn,
            isNetworkConnected = netConnected,
        )
    }

    fun isAirplaneModeOn(context: Context): Boolean = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
    }.getOrDefault(false)

    fun isNetworkConnected(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)
}

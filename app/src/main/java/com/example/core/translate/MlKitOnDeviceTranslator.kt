package com.example.core.translate

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 100% on-device translator backed by ML Kit On-Device Translation.
 * Downloads ONLY the specific language models the user chooses.
 */
object MlKitOnDeviceTranslator {

    private val mutex = Mutex()
    private val clients = linkedMapOf<String, Translator>()
    private val modelManager: RemoteModelManager by lazy { RemoteModelManager.getInstance() }

    suspend fun getDownloadedLanguageCodes(): Set<String> = withContext(Dispatchers.IO) {
        runCatching {
            suspendCancellableCoroutine { cont ->
                modelManager.getDownloadedModels(TranslateRemoteModel::class.java)
                    .addOnSuccessListener { models ->
                        val codes = models.mapNotNullTo(linkedSetOf()) { it.language }
                        if (cont.isActive) cont.resume(codes)
                    }
                    .addOnFailureListener { e ->
                        if (cont.isActive) cont.resumeWithException(e)
                    }
            }
        }.getOrDefault(emptySet())
    }

    suspend fun downloadLanguageModel(
        language: CallTranslateLanguage,
        wifiOnly: Boolean = false,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val model = TranslateRemoteModel.Builder(language.mlKitCode).build()
            val conditions = DownloadConditions.Builder().apply {
                if (wifiOnly) requireWifi()
            }.build()
            suspendCancellableCoroutine { cont ->
                modelManager.download(model, conditions)
                    .addOnSuccessListener {
                        if (cont.isActive) cont.resume(Unit)
                    }
                    .addOnFailureListener { e ->
                        if (cont.isActive) cont.resumeWithException(e)
                    }
            }
        }
    }

    suspend fun deleteLanguageModel(language: CallTranslateLanguage): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            clients.entries.removeAll { (key, client) ->
                val match = key.startsWith("${language.mlKitCode}->") || key.endsWith("->${language.mlKitCode}")
                if (match) runCatching { client.close() }
                match
            }
        }
        runCatching {
            val model = TranslateRemoteModel.Builder(language.mlKitCode).build()
            suspendCancellableCoroutine { cont ->
                modelManager.deleteDownloadedModel(model)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(true) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(false) }
            }
        }.getOrDefault(false)
    }

    suspend fun translate(
        text: String,
        source: CallTranslateLanguage,
        target: CallTranslateLanguage,
    ): Result<String> = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isEmpty()) return@withContext Result.success("")
        if (source == target) return@withContext Result.success(clean)

        runCatching {
            val key = "${source.mlKitCode}->${target.mlKitCode}"
            val translator = mutex.withLock {
                clients.getOrPut(key) {
                    val options = TranslatorOptions.Builder()
                        .setSourceLanguage(source.mlKitCode)
                        .setTargetLanguage(target.mlKitCode)
                        .build()
                    Translation.getClient(options)
                }
            }

            // Ensure both offline models exist locally; never auto-switches to cloud.
            val downloaded = getDownloadedLanguageCodes()
            if (source.mlKitCode !in downloaded || target.mlKitCode !in downloaded) {
                throw IllegalStateException("Download the ${source.displayName} and ${target.displayName} offline translation packs first.")
            }

            suspendCancellableCoroutine { cont ->
                translator.translate(clean)
                    .addOnSuccessListener { out ->
                        if (cont.isActive) cont.resume(out.trim())
                    }
                    .addOnFailureListener { e ->
                        if (cont.isActive) cont.resumeWithException(e)
                    }
            }
        }
    }

    fun closeAll() {
        clients.values.forEach { runCatching { it.close() } }
        clients.clear()
    }
}

package com.example.core.translate

import android.content.Context
import com.example.speech.MyVoiceCrypto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Privacy-first transcript store for Live Call Translate:
 * - Audio is NEVER saved or written to disk.
 * - Transcript text is saved ONLY when the user explicitly taps Save.
 * - Saved transcripts are encrypted with Android Keystore AES-256-GCM ([MyVoiceCrypto])
 *   and stored inside `noBackupFilesDir/live_call_transcripts/` (excluded from cloud backup).
 */
object LiveCallTranscriptStore {

    private const val DIR_NAME = "live_call_transcripts"
    private const val FILE_EXT = ".transcript.enc"

    private val _transcripts = MutableStateFlow<List<SavedCallTranscript>>(emptyList())
    val transcripts: StateFlow<List<SavedCallTranscript>> = _transcripts.asStateFlow()

    fun storageDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, DIR_NAME)

    fun refresh(context: Context): List<SavedCallTranscript> {
        val dir = storageDir(context)
        if (!dir.isDirectory) {
            _transcripts.value = emptyList()
            return emptyList()
        }
        val list = dir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.name.endsWith(FILE_EXT) }
            .mapNotNull { file -> decryptTranscriptFile(file) }
            .sortedByDescending { it.createdAtMs }
        _transcripts.value = list
        return list
    }

    fun saveTranscript(
        context: Context,
        myLanguage: CallTranslateLanguage,
        theirLanguage: CallTranslateLanguage,
        bubbles: List<CallTranslateBubble>,
        encryptor: (ByteArray) -> ByteArray = { MyVoiceCrypto.encrypt(it) },
    ): SavedCallTranscript? {
        if (bubbles.isEmpty()) return null
        val dir = storageDir(context)
        if (!dir.exists() && !dir.mkdirs()) return null

        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val timeFmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(now))
        val transcript = SavedCallTranscript(
            id = id,
            createdAtMs = now,
            title = "${theirLanguage.displayName} ↔ ${myLanguage.displayName} · $timeFmt",
            myLanguage = myLanguage,
            theirLanguage = theirLanguage,
            bubbles = bubbles.toList(),
        )
        val jsonBytes = encodeJson(transcript).toByteArray(Charsets.UTF_8)
        return try {
            val encrypted = encryptor(jsonBytes)
            File(dir, "$id$FILE_EXT").writeBytes(encrypted)
            refresh(context)
            transcript
        } catch (_: Throwable) {
            null
        } finally {
            MyVoiceCrypto.zeroOut(jsonBytes)
        }
    }

    fun deleteTranscript(context: Context, transcriptId: String): Boolean {
        val file = File(storageDir(context), "$transcriptId$FILE_EXT")
        val deleted = if (file.exists()) file.delete() else true
        refresh(context)
        return deleted
    }

    fun deleteAllTranscripts(context: Context): Boolean {
        val dir = storageDir(context)
        val ok = if (dir.exists()) dir.deleteRecursively() else true
        refresh(context)
        return ok
    }

    fun formatPlainTextExport(transcript: SavedCallTranscript): String =
        formatBubblesAsPlainText(transcript.title, transcript.bubbles)

    fun formatBubblesAsPlainText(header: String, bubbles: List<CallTranslateBubble>): String {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        return buildString {
            append(header).append('\n')
            append(LiveCallTranslateCatalog.ACCURACY_DISCLAIMER).append("\n\n")
            bubbles.forEach { b ->
                val who = if (b.speaker == CallSpeaker.OTHER_PERSON) "Other person" else "You"
                val time = fmt.format(Date(b.timestampMs))
                append("[$time] $who (${b.targetLanguage.displayName}): ${b.translatedText}\n")
                append("  Original (${b.sourceLanguage.displayName}): ${b.originalText}\n\n")
            }
        }.trim()
    }

    private fun decryptTranscriptFile(file: File): SavedCallTranscript? {
        var plain: ByteArray? = null
        return try {
            val cipher = file.readBytes()
            plain = MyVoiceCrypto.decrypt(cipher)
            decodeJson(String(plain, Charsets.UTF_8))
        } catch (_: Throwable) {
            null
        } finally {
            MyVoiceCrypto.zeroOut(plain)
        }
    }

    internal fun encodeJson(transcript: SavedCallTranscript): String {
        val root = JSONObject()
        root.put("id", transcript.id)
        root.put("createdAtMs", transcript.createdAtMs)
        root.put("title", transcript.title)
        root.put("myLanguage", transcript.myLanguage.code)
        root.put("theirLanguage", transcript.theirLanguage.code)
        val arr = JSONArray()
        transcript.bubbles.forEach { b ->
            arr.put(
                JSONObject()
                    .put("id", b.id)
                    .put("speaker", b.speaker.name)
                    .put("sourceLanguage", b.sourceLanguage.code)
                    .put("targetLanguage", b.targetLanguage.code)
                    .put("originalText", b.originalText)
                    .put("translatedText", b.translatedText)
                    .put("timestampMs", b.timestampMs),
            )
        }
        root.put("bubbles", arr)
        return root.toString()
    }

    internal fun decodeJson(raw: String): SavedCallTranscript? = runCatching {
        val root = JSONObject(raw)
        val myLang = CallTranslateLanguage.fromCode(root.optString("myLanguage")) ?: CallTranslateLanguage.HINDI
        val theirLang = CallTranslateLanguage.fromCode(root.optString("theirLanguage")) ?: CallTranslateLanguage.ENGLISH
        val arr = root.optJSONArray("bubbles") ?: JSONArray()
        val bubbles = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val speaker = runCatching { CallSpeaker.valueOf(o.optString("speaker")) }
                    .getOrDefault(CallSpeaker.OTHER_PERSON)
                add(
                    CallTranslateBubble(
                        id = o.optLong("id", i.toLong() + 1L),
                        speaker = speaker,
                        sourceLanguage = CallTranslateLanguage.fromCode(o.optString("sourceLanguage")) ?: theirLang,
                        targetLanguage = CallTranslateLanguage.fromCode(o.optString("targetLanguage")) ?: myLang,
                        originalText = o.optString("originalText"),
                        translatedText = o.optString("translatedText"),
                        timestampMs = o.optLong("timestampMs", 0L),
                    ),
                )
            }
        }
        SavedCallTranscript(
            id = root.optString("id"),
            createdAtMs = root.optLong("createdAtMs", 0L),
            title = root.optString("title", "Saved Transcript"),
            myLanguage = myLang,
            theirLanguage = theirLang,
            bubbles = bubbles,
        )
    }.getOrNull()
}

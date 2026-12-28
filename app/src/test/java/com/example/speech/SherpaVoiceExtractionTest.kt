package com.example.speech

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
class SherpaVoiceExtractionTest {

    @Test
    fun supportedVoicesAndUrlsMatchRequirement() {
        val ids = SherpaVoiceCatalog.SUPPORTED_VOICES.map { it.id }
        assertEquals(
            listOf(
                "hi_IN-priyamvada-medium",
                "hi_IN-pratham-medium",
                "hi_IN-rohan-medium",
                "en_US-amy-low",
                "en_US-ryan-medium",
                "en_GB-alan-medium",
                "en_US-hfc_female-medium",
            ),
            ids,
        )
        assertEquals(
            listOf(
                "hi_IN-priyamvada-medium",
                "hi_IN-pratham-medium",
                "hi_IN-rohan-medium",
            ),
            SherpaVoiceCatalog.INDIAN_VOICES.map { it.id },
        )
        SherpaVoiceCatalog.INDIAN_VOICES.forEach { spec ->
            assertEquals("~64 MB", spec.approxSizeLabel)
            assertEquals("नमस्ते, मैं आपकी कैसे मदद कर सकता हूँ?", spec.testPhrase)
            assertTrue(spec.isHindi)
            assertEquals(
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-${spec.id}.tar.bz2",
                spec.downloadUrl,
            )
        }
        assertEquals(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-amy-low.tar.bz2",
            SherpaVoiceCatalog.findSpec("en_US-amy-low")?.downloadUrl,
        )
    }

    @Test
    fun activeHindiVoiceEnablesDevanagariReplyGuidanceInPrompts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val voiceId = "hi_IN-priyamvada-medium"
        val voiceDir = SherpaVoiceCatalog.voiceDir(context, voiceId)
        voiceDir.deleteRecursively()
        try {
            assertFalse(VoiceOutputStore.isHindiVoiceActive(context))
            assertEquals("", VoiceOutputStore.buildReplyLanguageGuidance(context))

            voiceDir.mkdirs()
            File(voiceDir, "$voiceId.onnx").writeText("weights")
            File(voiceDir, "tokens.txt").writeText("a 1\n")
            File(voiceDir, "espeak-ng-data").mkdirs()

            VoiceOutputStore.selectOfflineVoice(context, voiceId)
            assertTrue(VoiceOutputStore.isHindiVoiceActive(context))
            val guidance = VoiceOutputStore.buildReplyLanguageGuidance(context)
            assertTrue(guidance.contains("Devanagari"))
            assertTrue(
                com.example.core.live.LivePhoneTools.systemInstruction(
                    replyLanguageGuidance = guidance,
                ).contains("Devanagari"),
            )
            assertTrue(
                com.example.core.actionmodels.ActionPrompt.system(
                    replyLanguageGuidance = guidance,
                ).contains("Devanagari"),
            )
        } finally {
            SherpaVoiceCatalog.deleteVoice(context, voiceId)
        }
    }

    @Test
    fun extractValidArchiveResolvesModelFiles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val archive = File(context.cacheDir, "valid-voice.tar.bz2")
        val destDir = SherpaVoiceCatalog.voiceDir(context, "en_US-amy-low")
        destDir.deleteRecursively()

        writeTarBz2(archive) { tar ->
            addDir(tar, "vits-piper-en_US-amy-low/")
            addFile(tar, "vits-piper-en_US-amy-low/en_US-amy-low.onnx", "fake-onnx-weights".toByteArray())
            addFile(tar, "vits-piper-en_US-amy-low/tokens.txt", "a 1\n".toByteArray())
            addDir(tar, "vits-piper-en_US-amy-low/espeak-ng-data/")
            addFile(tar, "vits-piper-en_US-amy-low/espeak-ng-data/en_dict", "dict".toByteArray())
        }

        try {
            SherpaVoiceDownloadWorker.extractTarBz2Safely(
                archiveFile = archive,
                destDir = destDir,
                stripTopPrefix = "vits-piper-en_US-amy-low",
            )
            val resolved = SherpaVoiceCatalog.resolveModelFiles(context, "en_US-amy-low")
            assertNotNull(resolved)
            assertTrue(File(resolved!!.modelPath).isFile)
            assertTrue(File(resolved.tokensPath).isFile)
            assertTrue(File(resolved.dataDirPath).isDirectory)

            VoiceOutputStore.selectOfflineVoice(context, "en_US-amy-low")
            assertEquals("en_US-amy-low", VoiceOutputStore.current(context).activeVoiceId)

            assertTrue(SherpaVoiceCatalog.deleteVoice(context, "en_US-amy-low"))
            assertFalse(destDir.exists())
            assertNull(VoiceOutputStore.current(context).activeVoiceId)
        } finally {
            archive.delete()
            destDir.deleteRecursively()
        }
    }

    @Test
    fun unsafeTraversalPathIsBlockedAndCleansPartialFiles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val archive = File(context.cacheDir, "unsafe-traversal.tar.bz2")
        val destDir = File(context.filesDir, "voices/test-unsafe")
        destDir.deleteRecursively()

        writeTarBz2(archive) { tar ->
            addFile(tar, "vits-piper-en_US-amy-low/tokens.txt", "ok".toByteArray())
            addFile(tar, "../escaped.txt", "bad".toByteArray())
        }

        try {
            SherpaVoiceDownloadWorker.extractTarBz2Safely(
                archiveFile = archive,
                destDir = destDir,
                stripTopPrefix = "vits-piper-en_US-amy-low",
            )
            fail("Expected SecurityException for path traversal entry")
        } catch (expected: SecurityException) {
            assertTrue(expected.message.orEmpty().contains("Blocked"))
            assertFalse("Partial directory should be deleted on failure", destDir.exists())
        } finally {
            archive.delete()
            destDir.deleteRecursively()
        }
    }

    private fun writeTarBz2(outFile: File, block: (TarArchiveOutputStream) -> Unit) {
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { fos ->
            BZip2CompressorOutputStream(fos).use { bzOut ->
                TarArchiveOutputStream(bzOut).use { tar ->
                    tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    block(tar)
                    tar.finish()
                }
            }
        }
    }

    private fun addDir(tar: TarArchiveOutputStream, name: String) {
        val entry = TarArchiveEntry(name)
        @Suppress("UNCHECKED_CAST")
        (tar as ArchiveOutputStream<ArchiveEntry>).putArchiveEntry(entry)
        tar.closeArchiveEntry()
    }

    private fun addFile(tar: TarArchiveOutputStream, name: String, bytes: ByteArray) {
        val entry = TarArchiveEntry(name)
        entry.size = bytes.size.toLong()
        @Suppress("UNCHECKED_CAST")
        (tar as ArchiveOutputStream<ArchiveEntry>).putArchiveEntry(entry)
        tar.write(bytes)
        tar.closeArchiveEntry()
    }
}

package com.example.core.offline

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.protocol.ScreenElement
import com.example.core.protocol.ScrollDirection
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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class OfflineModeTest {

    @Test
    fun ramRecommendationTiersMatchSpec() {
        assertEquals(OfflineModelCatalog.MODEL_ID_QWEN_05B, OfflineModelCatalog.recommendModelId(3.9))
        assertEquals(OfflineModelCatalog.MODEL_ID_QWEN_05B, OfflineModelCatalog.recommendModelId(5.49))
        assertEquals(OfflineModelCatalog.MODEL_ID_LLAMA_1B, OfflineModelCatalog.recommendModelId(5.5))
        assertEquals(OfflineModelCatalog.MODEL_ID_LLAMA_1B, OfflineModelCatalog.recommendModelId(6.0))
        assertEquals(OfflineModelCatalog.MODEL_ID_LLAMA_1B, OfflineModelCatalog.recommendModelId(7.5))
        assertEquals(OfflineModelCatalog.MODEL_ID_LLAMA_3B, OfflineModelCatalog.recommendModelId(7.51))
        assertEquals(OfflineModelCatalog.MODEL_ID_LLAMA_3B, OfflineModelCatalog.recommendModelId(12.0))
    }

    @Test
    fun modelAndVoskCatalogUrlsSizesAndChecksumsAreExact() {
        assertEquals(8, OfflineModelCatalog.SUPPORTED_MODELS.size)

        val qwen = OfflineModelCatalog.findSpec(OfflineModelCatalog.MODEL_ID_QWEN_05B)!!
        assertEquals(
            "https://huggingface.co/bartowski/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/Qwen2.5-0.5B-Instruct-Q4_K_M.gguf",
            qwen.downloadUrl,
        )
        assertEquals(397_808_192L, qwen.exactSizeBytes)
        assertTrue(qwen.isChecksumAvailable)

        val llama1b = OfflineModelCatalog.findSpec(OfflineModelCatalog.MODEL_ID_LLAMA_1B)!!
        assertEquals(
            "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            llama1b.downloadUrl,
        )
        assertEquals(807_694_464L, llama1b.exactSizeBytes)
        assertTrue(llama1b.isChecksumAvailable)

        val llama3b = OfflineModelCatalog.findSpec(OfflineModelCatalog.MODEL_ID_LLAMA_3B)!!
        assertEquals(
            "https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            llama3b.downloadUrl,
        )
        assertEquals(2_019_377_696L, llama3b.exactSizeBytes)
        assertTrue(llama3b.isChecksumAvailable)

        val hi = VoskCatalog.findSpec(VoskCatalog.MODEL_ID_HI)!!
        assertEquals("https://alphacephei.com/vosk/models/vosk-model-small-hi-0.22.zip", hi.downloadUrl)
        assertEquals(44_458_845L, hi.exactSizeBytes)

        val enIn = VoskCatalog.findSpec(VoskCatalog.MODEL_ID_EN_IN)!!
        assertEquals("https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip", enIn.downloadUrl)
        assertEquals(37_573_330L, enIn.exactSizeBytes)
    }

    @Test
    fun storageCheckAndGgufMagicValidationWork() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val need = 100L * 1024L * 1024L
        assertFalse(OfflineModelCatalog.hasEnoughSpaceFor(need + 50L * 1024L * 1024L, need))
        assertTrue(OfflineModelCatalog.hasEnoughSpaceFor(need + OfflineModelCatalog.SAFETY_STORAGE_BUFFER_BYTES, need))

        val good = File(ctx.cacheDir, "good.gguf")
        good.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 0x03, 0x00))
        assertTrue(OfflineModelCatalog.hasGgufMagic(good))

        val bad = File(ctx.cacheDir, "bad.gguf")
        bad.writeBytes(byteArrayOf('H'.code.toByte(), 'T'.code.toByte(), 'M'.code.toByte(), 'L'.code.toByte()))
        assertFalse(OfflineModelCatalog.hasGgufMagic(bad))
        good.delete()
        bad.delete()
    }

    @Test
    fun computeSha256MatchesKnownDigest() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val f = File(ctx.cacheDir, "sha_test.bin")
        f.writeText("abc")
        val actual = OfflineAssetDownloadWorker.computeSha256(f)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", actual)
        f.delete()
    }

    @Test
    fun extractZipSafelyAcceptsValidVoskAndBlocksTraversal() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val validZip = File(ctx.cacheDir, "valid_vosk.zip")
        val validDest = File(ctx.cacheDir, "vosk_out_ok")
        validDest.deleteRecursively()

        ZipOutputStream(FileOutputStream(validZip)).use { zos ->
            listOf(
                "vosk-model-small-en-in-0.4/am/final.mdl",
                "vosk-model-small-en-in-0.4/conf/model.conf",
                "vosk-model-small-en-in-0.4/graph/words.txt",
            ).forEach { entryName ->
                zos.putNextEntry(ZipEntry(entryName))
                zos.write("data".toByteArray())
                zos.closeEntry()
            }
        }
        OfflineAssetDownloadWorker.extractZipSafely(
            zipFile = validZip,
            destDir = validDest,
            stripTopPrefix = "vosk-model-small-en-in-0.4",
        )
        assertTrue(VoskCatalog.isValidVoskDir(validDest))

        val evilZip = File(ctx.cacheDir, "evil_vosk.zip")
        val evilDest = File(ctx.cacheDir, "vosk_out_evil")
        evilDest.deleteRecursively()
        ZipOutputStream(FileOutputStream(evilZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../pwned.txt"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }
        try {
            OfflineAssetDownloadWorker.extractZipSafely(evilZip, evilDest)
            fail("Expected SecurityException for zip path traversal")
        } catch (_: SecurityException) {
            assertFalse(evilDest.exists())
        } finally {
            validZip.delete()
            validDest.deleteRecursively()
            evilZip.delete()
            evilDest.deleteRecursively()
        }
    }

    @Test
    fun fixedRuleParserHandlesEnglishAndHindiCommands() {
        assertEquals(FixedOfflineCommand.GoHome, OfflineFixedRuleParser.parse("Go home"))
        assertEquals(FixedOfflineCommand.GoHome, OfflineFixedRuleParser.parse("होम पर जाओ"))
        assertEquals(FixedOfflineCommand.GoBack, OfflineFixedRuleParser.parse("go back"))
        assertEquals(FixedOfflineCommand.GoBack, OfflineFixedRuleParser.parse("वापस जाओ"))
        assertEquals(FixedOfflineCommand.ReadScreen, OfflineFixedRuleParser.parse("read screen"))
        assertEquals(FixedOfflineCommand.ReadScreen, OfflineFixedRuleParser.parse("स्क्रीन पर क्या है"))
        assertEquals(FixedOfflineCommand.Scroll(ScrollDirection.DOWN), OfflineFixedRuleParser.parse("scroll down"))
        assertEquals(FixedOfflineCommand.Scroll(ScrollDirection.UP), OfflineFixedRuleParser.parse("ऊपर स्क्रॉल"))
        assertEquals(FixedOfflineCommand.SetTorch(true), OfflineFixedRuleParser.parse("turn on torch"))
        assertEquals(FixedOfflineCommand.SetTorch(false), OfflineFixedRuleParser.parse("टॉर्च बंद करो"))
        assertEquals(FixedOfflineCommand.OpenApp("Calculator"), OfflineFixedRuleParser.parse("open Calculator"))
        assertEquals(FixedOfflineCommand.OpenApp("कैमरा"), OfflineFixedRuleParser.parse("कैमरा खोलो"))
        assertEquals(FixedOfflineCommand.Call("Mom"), OfflineFixedRuleParser.parse("call Mom"))
        assertEquals(FixedOfflineCommand.Call("अमित"), OfflineFixedRuleParser.parse("अमित को कॉल करो"))
        assertEquals(FixedOfflineCommand.SetAlarm(7, 30), OfflineFixedRuleParser.parse("set alarm for 7:30 am"))
        assertEquals(FixedOfflineCommand.SetAlarm(19, 0), OfflineFixedRuleParser.parse("alarm 7 pm"))
        assertEquals(FixedOfflineCommand.SetVolume(VolumeAction.UP), OfflineFixedRuleParser.parse("volume up"))
        assertEquals(FixedOfflineCommand.SetVolume(VolumeAction.MUTE), OfflineFixedRuleParser.parse("mute sound"))
        assertEquals(FixedOfflineCommand.Stop, OfflineFixedRuleParser.parse("stop"))
        assertNull(OfflineFixedRuleParser.parse("Tell me a bedtime story about space"))
    }

    @Test
    fun safetyGuardProtectsRiskyActionsAndCredentials() {
        assertTrue(OfflineSafetyGuard.requiresConfirmation("call dad"))
        assertTrue(OfflineSafetyGuard.requiresConfirmation("send message to Priya"))
        assertTrue(OfflineSafetyGuard.requiresConfirmation("delete all photos"))
        assertTrue(OfflineSafetyGuard.requiresConfirmation("pay 500 via UPI"))
        assertTrue(OfflineSafetyGuard.requiresConfirmation("मैसेज भेजो"))
        assertFalse(OfflineSafetyGuard.requiresConfirmation("turn on flashlight"))
        assertFalse(OfflineSafetyGuard.requiresConfirmation("scroll down"))

        val pwdField = ScreenElement(
            index = 1,
            kind = "edit",
            label = "Password",
            identifier = "pwd",
            x = 0.0,
            y = 0.0,
            width = 100.0,
            height = 40.0,
            isPassword = true,
        )
        val okField = ScreenElement(
            index = 2,
            kind = "edit",
            label = "Search",
            identifier = "search",
            x = 0.0,
            y = 0.0,
            width = 100.0,
            height = 40.0,
        )
        assertNotNull(OfflineSafetyGuard.isTypingBlocked(pwdField, "secret"))
        assertNotNull(OfflineSafetyGuard.isTypingBlocked(okField, "my OTP is 482910"))
        assertNull(OfflineSafetyGuard.isTypingBlocked(okField, "weather tomorrow"))

        val clean = OfflineSafetyGuard.sanitizeScreenText(listOf(pwdField, okField))
        assertEquals(listOf("2: Search"), clean)
    }

    @Test
    fun actionLogPersistsAndClearsLocally() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        OfflineActionLogStore.clear(ctx)
        OfflineActionLogStore.append(ctx, "RULE", "Torch ON", "OK")
        OfflineActionLogStore.append(ctx, "SAFETY", "Blocked OTP", "BLOCKED")

        val reloaded = OfflineActionLogStore.load(ctx)
        assertEquals(2, reloaded.size)
        assertEquals("Blocked OTP", reloaded.first().action)
        assertEquals("BLOCKED", reloaded.first().outcome)

        OfflineActionLogStore.clear(ctx)
        assertTrue(OfflineActionLogStore.load(ctx).isEmpty())
    }

    @Test
    fun readinessCheckerFlagsMissingOfflineModels() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val report = OfflineReadinessChecker.check(ctx)
        val ids = report.items.map { it.id }.toSet()
        assertTrue("abi" in ids)
        assertTrue("model" in ids)
        assertTrue("speech_input" in ids)
        assertTrue("voice_output" in ids)
        assertTrue("permissions" in ids)
        assertTrue("safety" in ids)
        assertTrue("airplane" in ids)
        assertEquals(ReadinessStatus.FAIL, report.items.first { it.id == "model" }.status)
        assertEquals(ReadinessStatus.FAIL, report.items.first { it.id == "speech_input" }.status)
        assertEquals(ReadinessStatus.PASS, report.items.first { it.id == "safety" }.status)
    }

    @Test
    fun hfTreeJsonParserExtractsLfsSizeAndSha256() {
        val sampleJson = """
            [
              {
                "type": "file",
                "path": "Qwen2.5-1.5B-Instruct-Q4_K_M.gguf",
                "size": 123,
                "lfs": {
                  "oid": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                  "size": 986049344
                }
              },
              {
                "type": "file",
                "path": "README.md",
                "size": 4500
              }
            ]
        """.trimIndent()
        val parsed = HuggingFaceCatalogClient.parseTreeJson(
            repoId = "bartowski/Qwen2.5-1.5B-Instruct-GGUF",
            jsonText = sampleJson,
            targetFiles = setOf("Qwen2.5-1.5B-Instruct-Q4_K_M.gguf"),
        )
        val gguf = parsed["bartowski/Qwen2.5-1.5B-Instruct-GGUF/Qwen2.5-1.5B-Instruct-Q4_K_M.gguf"]
        assertNotNull(gguf)
        assertEquals(986_049_344L, gguf!!.sizeBytes)
        assertEquals("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", gguf.sha256)
        assertNull(parsed["bartowski/Qwen2.5-1.5B-Instruct-GGUF/README.md"])
    }

    @Test
    fun compatibilityFilterVisionGateAndBenchmarkRerankingWork() {
        val gb = 1024L * 1024L * 1024L
        val lowRam = DeviceHardwareSpecs(
            totalRamBytes = 4L * gb,
            availableRamBytes = 2L * gb,
            freeStorageBytes = 10L * gb,
            isArm64 = true,
            primaryAbi = "arm64-v8a",
        )
        assertFalse(OfflineModelCatalog.isVisionCompatible(lowRam))
        val lowModels = OfflineModelCatalog.compatibleBrainModels(lowRam)
        assertTrue(lowModels.isNotEmpty())
        assertTrue(lowModels.any { it.id == OfflineModelCatalog.MODEL_ID_SMOLLM2_360M })
        assertFalse(lowModels.any { it.id == OfflineModelCatalog.MODEL_ID_LLAMA_3B })

        val highRam = DeviceHardwareSpecs(
            totalRamBytes = 8L * gb,
            availableRamBytes = 5L * gb,
            freeStorageBytes = 20L * gb,
            isArm64 = true,
            primaryAbi = "arm64-v8a",
        )
        assertTrue(OfflineModelCatalog.isVisionCompatible(highRam))
        val highModels = OfflineModelCatalog.compatibleBrainModels(highRam)
        assertEquals(8, highModels.size)

        // Skipping missing files returned from Hugging Face API
        val withMissing = OfflineModelCatalog.compatibleBrainModels(
            specs = highRam,
            metadataOverrides = mapOf(
                "bartowski/Phi-3.5-mini-instruct-GGUF/Phi-3.5-mini-instruct-Q4_K_M.gguf" to HfFileMetadata(
                    repoId = "bartowski/Phi-3.5-mini-instruct-GGUF",
                    fileName = "Phi-3.5-mini-instruct-Q4_K_M.gguf",
                    sizeBytes = 0L,
                    sha256 = "",
                    missing = true,
                ),
            ),
        )
        assertFalse(withMissing.any { it.id == OfflineModelCatalog.MODEL_ID_PHI35_MINI })

        // Benchmark re-ranking puts the fastest measured model first and marks it recommended.
        val benchmarks = mapOf(
            OfflineModelCatalog.MODEL_ID_QWEN_05B to 42.0f,
            OfflineModelCatalog.MODEL_ID_LLAMA_1B to 28.0f,
        )
        val reranked = OfflineModelCatalog.compatibleBrainModels(
            specs = highRam,
            benchmarksTokPerSec = benchmarks,
        )
        assertEquals(OfflineModelCatalog.MODEL_ID_QWEN_05B, reranked.first().id)
        assertEquals(
            OfflineModelCatalog.MODEL_ID_QWEN_05B,
            OfflineModelCatalog.recommendedVisibleModelId(reranked, 8.0, benchmarks),
        )
        // Non-arm64 hides all brain and vision models.
        val x86 = highRam.copy(primaryAbi = "x86_64", isArm64 = false)
        assertTrue(OfflineModelCatalog.compatibleBrainModels(x86).isEmpty())
        assertFalse(OfflineModelCatalog.isVisionCompatible(x86))
    }

    @Test
    fun jsonActionParserAllowsSafeActionsAndRejectsRawCoordinates() {
        val validElements = setOf(1, 2, 3)

        val tap = OfflineJsonActionParser.parse("""{"action":"tap","element":2}""", validElements)
        assertTrue(tap is JsonActionParseResult.Valid && tap.command == OfflineActionCommand.Tap(2))

        val type = OfflineJsonActionParser.parse("""{"action":"type","element":1,"text":"hello"}""", validElements)
        assertTrue(type is JsonActionParseResult.Valid && type.command == OfflineActionCommand.Type(1, "hello"))

        val scroll = OfflineJsonActionParser.parse("""{"action":"scroll","direction":"down"}""", validElements)
        assertTrue(scroll is JsonActionParseResult.Valid && scroll.command == OfflineActionCommand.Scroll(ScrollDirection.DOWN))

        val openApp = OfflineJsonActionParser.parse("""{"action":"open_app","app":"Settings"}""", validElements)
        assertTrue(openApp is JsonActionParseResult.Valid && openApp.command == OfflineActionCommand.OpenApp("Settings"))

        val back = OfflineJsonActionParser.parse("""{"action":"back"}""", validElements)
        assertTrue(back is JsonActionParseResult.Valid && back.command == OfflineActionCommand.Back)

        val home = OfflineJsonActionParser.parse("""{"action":"home"}""", validElements)
        assertTrue(home is JsonActionParseResult.Valid && home.command == OfflineActionCommand.Home)

        // Reject raw coordinates
        assertTrue(OfflineJsonActionParser.parse("""{"action":"tap","x":120,"y":400}""", validElements) is JsonActionParseResult.Rejected)
        assertTrue(OfflineJsonActionParser.parse("""{"action":"tap","element":2,"coordinates":[10,20]}""", validElements) is JsonActionParseResult.Rejected)
        // Reject out-of-range element numbers
        assertTrue(OfflineJsonActionParser.parse("""{"action":"tap","element":99}""", validElements) is JsonActionParseResult.Rejected)
        // Reject disallowed actions
        assertTrue(OfflineJsonActionParser.parse("""{"action":"shell","cmd":"rm -rf /"}""", validElements) is JsonActionParseResult.Rejected)
    }

    @Test
    fun safetyGuardConfirmsInstallAndPermissionsSummaryCountsEight() {
        assertTrue(OfflineSafetyGuard.requiresConfirmation("install WhatsApp APK"))
        assertTrue(OfflineSafetyGuard.requiresConfirmation("ऐप इनस्टॉल करो"))

        val empty = com.example.ui.SessionUiState()
        val s0 = com.example.ui.screens.summarizePermissions(empty)
        assertEquals(8, s0.total)
        assertTrue(s0.completed in 0..8)

        val allOn = empty.copy(
            accessibilityConnected = true,
            micPermissionGranted = true,
            overlayPermissionGranted = true,
            mediaProjectionReady = true,
            notificationAccessEnabled = true,
            clipboardPermissionEnabled = true,
            wakeWordEnabled = true,
            wakeWordReady = true,
            personalizationEnabled = true,
        )
        val s8 = com.example.ui.screens.summarizePermissions(allOn)
        assertEquals(8, s8.completed)
        assertEquals("8/8", s8.fractionLabel)
        assertTrue(s8.allComplete)
    }
}

package com.example.core.wakeword

import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WakeWordEngineTest {

    private val context: android.content.Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        WakeWordStore.clearTemplates(context)
        WakeWordStore.setTriggerMode(context, WakeTriggerMode.OFFLINE_MIC)
        WakeWordStore.setAutoStartOnExternalWake(context, true)
        WakeWordStore.setPhrase(context, "Hey Stardive")
        WakeWordStore.setSensitivity(context, 0.6f)
    }

    private fun synthChirp(
        startHz: Double,
        endHz: Double,
        durationSec: Double = 0.6,
        amp: Double = 0.5,
    ): ShortArray {
        val sr = MelFeatureExtractor.SAMPLE_RATE
        val n = (sr * durationSec).toInt()
        val out = ShortArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / n
            val freq = startHz + (endHz - startHz) * t
            phase += 2.0 * PI * freq / sr
            val env = sin(PI * t) // smooth speech-like envelope
            out[i] = (sin(phase) * env * amp * 32767.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    @Test
    fun `MelFeatureExtractor rejects silence and extracts normalized frames from voiced audio`() {
        val silence = ShortArray(16_000)
        assertNull(MelFeatureExtractor.extract(silence))

        val speech = synthChirp(startHz = 300.0, endHz = 1800.0, durationSec = 0.6)
        val frames = MelFeatureExtractor.extract(speech)
        assertNotNull(frames)
        assertTrue(frames!!.size >= MelFeatureExtractor.MIN_SPEECH_FRAMES)
        assertEquals(MelFeatureExtractor.NUM_MEL_BANDS, frames[0].size)

        val heatmap = MelFeatureExtractor.toHeatmap(frames)
        assertTrue(heatmap.all { row -> row.all { it in 0f..1f } })
    }

    @Test
    fun `WakeWordClassifier matches same phrase and rejects different sound pattern`() {
        val sampleA = synthChirp(startHz = 350.0, endHz = 1900.0, durationSec = 0.65, amp = 0.5)
        val sampleSameDifferentVol = synthChirp(startHz = 360.0, endHz = 1880.0, durationSec = 0.62, amp = 0.25)
        val sampleDifferent = synthChirp(startHz = 4200.0, endHz = 900.0, durationSec = 0.65, amp = 0.5)

        val template = WakeWordClassifier.enrollSample("t1", sampleA)
        assertNotNull(template)

        val sameFrames = MelFeatureExtractor.extract(sampleSameDifferentVol)!!
        val sameMatch = WakeWordClassifier.evaluate(sameFrames, listOf(template!!), sensitivity = 0.6f)
        assertTrue("Expected matching phrase to pass: $sameMatch", sameMatch.matched)

        val diffFrames = MelFeatureExtractor.extract(sampleDifferent)!!
        val diffMatch = WakeWordClassifier.evaluate(diffFrames, listOf(template), sensitivity = 0.6f)
        assertFalse("Expected unrelated phrase to be rejected: $diffMatch", diffMatch.matched)
        assertTrue(sameMatch.score > diffMatch.score)
    }

    @Test
    fun `WakeWordStore persists templates and blocks enable until trained`() {
        val disabledAttempt = WakeWordStore.setEnabled(context, true)
        assertFalse("Cannot enable wake word before recording a sample", disabledAttempt.enabled)

        val tpl = WakeWordClassifier.enrollSample("s1", synthChirp(400.0, 1500.0, 0.55))!!
        WakeWordStore.setPhrase(context, "Wake Nova")
        WakeWordStore.addTemplate(context, tpl)
        WakeWordStore.setSensitivity(context, 0.75f)
        WakeWordStore.setEnabled(context, true)

        val reloaded = WakeWordStore.load(context)
        assertTrue(reloaded.enabled)
        assertEquals("Wake Nova", reloaded.phrase)
        assertEquals(0.75f, reloaded.sensitivity, 0.001f)
        assertEquals(1, reloaded.templates.size)

        WakeWordStore.removeTemplate(context, "s1")
        val afterRemove = WakeWordStore.load(context)
        assertFalse(afterRemove.enabled)
        assertTrue(afterRemove.templates.isEmpty())
    }

    @Test
    fun `Zero-Mic Mode disables background microphone and blocks enable`() {
        val tpl = WakeWordClassifier.enrollSample("s1", synthChirp(400.0, 1500.0, 0.55))!!
        WakeWordStore.addTemplate(context, tpl)
        val listening = WakeWordStore.setEnabled(context, true)
        assertTrue(listening.usesBackgroundMic)

        val zeroMic = WakeWordStore.setTriggerMode(context, WakeTriggerMode.NO_MIC_TRIGGERS)
        assertEquals(WakeTriggerMode.NO_MIC_TRIGGERS, zeroMic.triggerMode)
        assertFalse(zeroMic.enabled)
        assertFalse(zeroMic.usesBackgroundMic)

        val attemptEnable = WakeWordStore.setEnabled(context, true)
        assertFalse("Background mic must remain disabled in Zero-Mic Mode", attemptEnable.enabled)
        assertFalse(attemptEnable.usesBackgroundMic)

        WakeWordStore.setAutoStartOnExternalWake(context, false)
        val reloaded = WakeWordStore.load(context)
        assertEquals(WakeTriggerMode.NO_MIC_TRIGGERS, reloaded.triggerMode)
        assertFalse(reloaded.autoStartOnExternalWake)
        assertFalse(reloaded.usesBackgroundMic)
    }

    @Test
    fun `ZeroMicWakeHelper recognizes Hey Google deep link, tile, shortcut, and assist intents`() {
        assertTrue(ZeroMicWakeHelper.isZeroMicWakeIntent(Intent(ZeroMicWakeHelper.ACTION_ZERO_MIC_WAKE)))
        assertTrue(ZeroMicWakeHelper.isZeroMicWakeIntent(Intent(Intent.ACTION_ASSIST)))
        assertTrue(
            ZeroMicWakeHelper.isZeroMicWakeIntent(
                Intent(Intent.ACTION_VIEW, Uri.parse("stardive://wake")),
            ),
        )
        assertFalse(ZeroMicWakeHelper.isZeroMicWakeIntent(Intent(Intent.ACTION_MAIN)))
        assertFalse(
            ZeroMicWakeHelper.isZeroMicWakeIntent(
                Intent(Intent.ACTION_VIEW, Uri.parse("stardive://other")),
            ),
        )
        assertFalse(ZeroMicWakeHelper.isZeroMicWakeIntent(null))
    }

    @Test
    fun `WakeWordStore manages selectable custom wake words list with dedupe and fallback`() {
        val loaded = WakeWordStore.load(context)
        assertTrue(loaded.customPhrases.contains(WakeWordStore.DEFAULT_PHRASE))
        assertTrue(loaded.customPhrases.size >= 4)

        val added = WakeWordStore.addCustomPhrase(context, "  Hey   Buddy  ")
        assertEquals("Hey Buddy", added.phrase)
        assertTrue(added.customPhrases.contains("Hey Buddy"))

        val beforeCount = added.customPhrases.size
        val deduped = WakeWordStore.addCustomPhrase(context, "hey buddy")
        assertEquals(beforeCount, deduped.customPhrases.size)

        val afterReload = WakeWordStore.load(context)
        assertEquals("Hey Buddy", afterReload.phrase)
        assertTrue(afterReload.customPhrases.contains("Hey Buddy"))

        val afterRemove = WakeWordStore.removeCustomPhrase(context, "Hey Buddy")
        assertFalse(afterRemove.customPhrases.contains("Hey Buddy"))
        assertTrue(afterRemove.phrase.isNotBlank())
        assertTrue(afterRemove.customPhrases.isNotEmpty())
    }

    private fun synthVoiceTone(
        f0Hz: Double,
        durationSec: Double = 0.6,
        amp: Double = 0.4,
    ): ShortArray {
        val sr = MelFeatureExtractor.SAMPLE_RATE
        val n = (sr * durationSec).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / sr
            val env = sin(PI * (i.toDouble() / n))
            // Fundamental + 2 harmonics to resemble a voiced human vowel
            val wave = 0.65 * sin(2.0 * PI * f0Hz * t) +
                0.25 * sin(2.0 * PI * f0Hz * 2.0 * t) +
                0.10 * sin(2.0 * PI * f0Hz * 3.0 * t)
            out[i] = (wave * env * amp * 32767.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    @Test
    fun `amplifyAndNormalize boosts quiet bottom-mic audio without boosting silence`() {
        val silence = ShortArray(4000)
        val silenceOut = MelFeatureExtractor.amplifyAndNormalize(silence)
        assertEquals(0f, MelFeatureExtractor.computeRms(silenceOut), 0.0001f)

        val quiet = synthVoiceTone(f0Hz = 140.0, durationSec = 0.6, amp = 0.04)
        val boosted = MelFeatureExtractor.amplifyAndNormalize(quiet)
        val quietRms = MelFeatureExtractor.computeRms(quiet)
        val boostedRms = MelFeatureExtractor.computeRms(boosted)
        assertTrue("Expected quiet audio to be amplified (quiet=$quietRms, boosted=$boostedRms)", boostedRms > quietRms * 4f)
    }

    @Test
    fun `voice-frequency lock accepts same speaker pitch and blocks different voice pitch`() {
        val ownerSample = synthVoiceTone(f0Hz = 135.0, durationSec = 0.65, amp = 0.4)
        val ownerQuiet = synthVoiceTone(f0Hz = 138.0, durationSec = 0.65, amp = 0.05)
        val otherPerson = synthVoiceTone(f0Hz = 270.0, durationSec = 0.65, amp = 0.4)

        val tpl = WakeWordClassifier.enrollSample("owner", ownerSample, autoAmplify = true)!!
        assertTrue("Expected enrolled pitch near 135 Hz, got ${tpl.fundamentalHz}", tpl.fundamentalHz in 115f..155f)

        // Same owner speaking quietly through bottom mic
        val ownerBoosted = MelFeatureExtractor.trimSilence(MelFeatureExtractor.amplifyAndNormalize(ownerQuiet))
        val ownerFrames = MelFeatureExtractor.extract(ownerBoosted, trim = false)!!
        val ownerVoice = MelFeatureExtractor.estimateVoiceProfile(ownerBoosted)
        val ownerMatch = WakeWordClassifier.evaluate(
            candidateFrames = ownerFrames,
            templates = listOf(tpl),
            sensitivity = 0.6f,
            candidateVoice = ownerVoice,
            voiceLockEnabled = true,
        )
        assertTrue("Expected owner quiet voice to match: $ownerMatch", ownerMatch.matched)
        assertTrue(ownerMatch.voiceMatch)

        // Different person with octave-higher pitch (270 Hz vs 135 Hz)
        val otherTrimmed = MelFeatureExtractor.trimSilence(MelFeatureExtractor.amplifyAndNormalize(otherPerson))
        val otherFrames = MelFeatureExtractor.extract(otherTrimmed, trim = false)!!
        val otherVoice = MelFeatureExtractor.estimateVoiceProfile(otherTrimmed)
        val otherMatch = WakeWordClassifier.evaluate(
            candidateFrames = otherFrames,
            templates = listOf(tpl),
            sensitivity = 0.6f,
            candidateVoice = otherVoice,
            voiceLockEnabled = true,
        )
        assertFalse("Expected different speaker pitch to be blocked: $otherMatch", otherMatch.matched)
        assertFalse(otherMatch.voiceMatch)
    }

    @Test
    fun `WakeWordStore persists auto-amplify, voice lock, and template voiceprint`() {
        val tpl = WakeWordClassifier.enrollSample("vp1", synthVoiceTone(150.0, 0.6, 0.4))!!
        WakeWordStore.addTemplate(context, tpl)
        WakeWordStore.setAutoAmplifyEnabled(context, false)
        WakeWordStore.setVoiceLockEnabled(context, true)

        val reloaded = WakeWordStore.load(context)
        assertFalse(reloaded.autoAmplifyEnabled)
        assertTrue(reloaded.voiceLockEnabled)
        assertTrue(reloaded.hasVoiceprint)
        assertEquals(tpl.fundamentalHz, reloaded.templates.first().fundamentalHz, 0.5f)
        assertEquals(tpl.spectralCentroidHz, reloaded.templates.first().spectralCentroidHz, 1.0f)

        WakeWordStore.setAutoAmplifyEnabled(context, true)
    }
}

package com.example.core.wakeword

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
}

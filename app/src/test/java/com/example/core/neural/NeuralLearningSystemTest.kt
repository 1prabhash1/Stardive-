package com.example.core.neural

import com.example.core.live.LiveFunctionCall
import com.example.core.live.LivePhoneTools
import com.example.core.protocol.Action
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NeuralLearningSystemTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private fun sampleYouTubeObs(): Observation = Observation(
        jpegBytes = null,
        width = 1080.0,
        height = 2400.0,
        elements = listOf(
            ScreenElement(1, "StaticText", "Jetpack Compose Animation Guide", "title", 40.0, 680.0, 960.0, 90.0),
            ScreenElement(2, "Button", "...more", "expand", 860.0, 780.0, 180.0, 64.0, isClickable = true),
            ScreenElement(3, "RecyclerView", "Comments", "comments_list", 0.0, 900.0, 1080.0, 1200.0, isScrollable = true, canScrollForward = true),
        ),
        appPackage = "com.google.android.youtube",
    )

    @Test
    fun `mlp learns to separate failing and succeeding actions across repeated steps`() {
        val net = StepNeuralNetwork()
        val obs = sampleYouTubeObs()
        val failFeatures = StepFeatureExtractor.extractFeatures(
            toolName = "tap",
            targetKey = "...more",
            observation = obs,
            userCommand = "summarize video",
            repeatedFailures = 2,
        )
        val okFeatures = StepFeatureExtractor.extractFeatures(
            toolName = "scroll",
            targetKey = "down",
            observation = obs,
            userCommand = "summarize video",
            repeatedFailures = 0,
        )

        repeat(10) {
            net.trainStep(failFeatures, succeeded = false, screenChanged = false, errorDetected = true)
            net.trainStep(okFeatures, succeeded = true, screenChanged = true, errorDetected = false)
        }

        val failPred = net.predict(failFeatures)
        val okPred = net.predict(okFeatures)

        assertTrue("Expected succeeding action probability > failing probability ($okPred vs $failPred)", okPred.pSuccess > failPred.pSuccess + 0.15f)
        assertTrue("Expected failing error risk > succeeding error risk ($failPred vs $okPred)", failPred.pErrorRisk > okPred.pErrorRisk + 0.15f)
        assertEquals(20, net.stepsTrained)
    }

    @Test
    fun `engine persists learned weights and telemetry atomically across restarts`() {
        val modelFile = File(tempFolder.root, "stardive_neural_model.json")
        val obs = sampleYouTubeObs()

        val engine1 = StepLearningEngine(storageFile = modelFile)
        repeat(4) {
            engine1.learnFromStep(
                toolName = "scroll",
                targetKey = "down",
                beforeObs = obs,
                afterObs = obs,
                command = "scroll down",
                succeeded = true,
                screenChanged = true,
                errorDetected = false,
            )
        }
        assertTrue(modelFile.exists())
        val predBeforeRestart = engine1.predictStep("scroll", "down", obs, "scroll down")

        val engine2 = StepLearningEngine(storageFile = modelFile)
        assertEquals(4, engine2.snapshot.value.stepsTrained)
        assertEquals(1, engine2.snapshot.value.actionMasteries.size)
        val predAfterRestart = engine2.predictStep("scroll", "down", obs, "scroll down")
        assertEquals(predBeforeRestart.pSuccess, predAfterRestart.pSuccess, 0.0001f)
        assertEquals(predBeforeRestart.pErrorRisk, predAfterRestart.pErrorRisk, 0.0001f)

        engine2.reset()
        assertEquals(0, engine2.snapshot.value.stepsTrained)
        assertTrue(engine2.snapshot.value.recentEvents.isEmpty())
    }

    @Test
    fun `suggestAlternative skips failing tap and recommends learned working fallback`() {
        val engine = StepLearningEngine(storageFile = null)
        val obs = sampleYouTubeObs()

        repeat(6) {
            engine.learnFromStep(
                toolName = "tap",
                targetKey = "...more",
                beforeObs = obs,
                afterObs = obs,
                command = "summarize yt video",
                succeeded = false,
                screenChanged = false,
                errorDetected = true,
                repeatedFailures = 2,
            )
            engine.learnFromStep(
                toolName = "open_url",
                targetKey = "https://www.youtube.com/watch?v=abc",
                beforeObs = obs,
                afterObs = obs,
                command = "summarize yt video",
                succeeded = true,
                screenChanged = true,
                errorDetected = false,
            )
        }

        val alt = engine.suggestAlternative(obs, "summarize yt video", failedTool = "tap")
        assertNotNull(alt)
        assertNotEquals("tap", alt)
    }

    @Test
    fun `prompt guidance remains strictly read only and preserves safety instructions`() {
        val engine = StepLearningEngine(storageFile = null)
        val obs = sampleYouTubeObs()
        repeat(3) {
            engine.learnFromStep(
                toolName = "tap",
                targetKey = "broken_btn",
                beforeObs = obs,
                afterObs = obs,
                command = "tap button",
                succeeded = false,
                screenChanged = false,
                errorDetected = true,
            )
        }

        val guidance = engine.buildPromptGuidance(obs, "tap button")
        assertTrue(guidance.contains("read-only", ignoreCase = true))
        assertTrue(guidance.contains("NEVER override safety guards", ignoreCase = true))

        val prompt = LivePhoneTools.systemInstruction(
            allowScheduleCreation = true,
            unrestrictedMode = false,
            neuralGuidance = guidance,
        )
        assertTrue(prompt.contains("PRIVACY & CONFIRMATION"))
        assertTrue(prompt.contains("NEURAL STEP ADVISORIES"))
        assertFalse(prompt.contains("UNRESTRICTED AUTONOMOUS MODE ENABLED"))
    }

    @Test
    fun `LivePhoneTools execute records step outcome and attaches neuralLearning json`() = runBlocking {
        val engine = StepLearningEngine(storageFile = null)
        val beforeObs = sampleYouTubeObs()
        val afterObs = beforeObs.copy(
            elements = listOf(
                ScreenElement(1, "StaticText", "Full Video Transcript Loaded", "transcript", 40.0, 500.0, 960.0, 300.0),
                ScreenElement(2, "RecyclerView", "Comments", "comments_list", 0.0, 900.0, 1080.0, 1200.0, isScrollable = true, canScrollBackward = true),
            ),
        )
        var currentObs = beforeObs
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = currentObs
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                currentObs = afterObs
            }
        }

        val res = LivePhoneTools.execute(
            call = LiveFunctionCall("n1", "scroll", org.json.JSONObject().put("direction", "down")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = beforeObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            rawUserUtterance = "scroll down to read transcript",
            stepLearner = engine,
        )

        assertEquals("scrolled", res.getString("status"))
        assertTrue("Expected neuralLearning metadata on tool result", res.has("neuralLearning"))
        val neuralObj = res.getJSONObject("neuralLearning")
        assertEquals(1, neuralObj.getInt("stepsTrained"))
        assertTrue(neuralObj.getBoolean("actualSucceeded"))
        assertEquals(1, engine.snapshot.value.stepsTrained)
        assertEquals("scroll", engine.snapshot.value.recentEvents.first().actionCategory)
    }
}

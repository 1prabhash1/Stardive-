package com.example.data

import androidx.test.core.app.ApplicationProvider
import com.example.core.live.GeminiModelCategory
import com.example.core.live.GeminiModelOption
import com.example.core.protocol.AssistantFeature
import com.example.core.protocol.ExternalAssistantPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FetchedModelsStoreAndSpecificationTest {

    private val context: android.content.Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        FetchedModelsStore.clearProvider(context, KeyProvider.GEMINI)
        FetchedModelsStore.clearProvider(context, KeyProvider.OPEN_ROUTER)
    }

    @Test
    fun `FetchedModelsStore is empty until models are verified working`() {
        FetchedModelsStore.saveGeminiModels(
            context,
            GeminiModelCategory.STATIC,
            listOf(
                GeminiModelOption(
                    id = "models/gemini-2.5-pro",
                    displayName = "Gemini 2.5 Pro",
                    description = "Fetched from Gemini API key",
                    category = GeminiModelCategory.STATIC,
                ),
            ),
        )
        FetchedModelsStore.saveOpenRouterModels(
            context,
            listOf(
                CatalogModel(
                    id = "anthropic/claude-3.7-sonnet",
                    name = "Claude 3.7 Sonnet",
                    provider = "Anthropic",
                    inputPrice = "$3",
                    outputPrice = "$15",
                ),
            ),
        )

        val capabilityModels = FetchedModelsStore.load(context)
        assertTrue(
            "Fetched but unverified models should not appear in Model Specification",
            capabilityModels.isEmpty(),
        )
    }

    @Test
    fun `FetchedModelsStore persists working Gemini Live, Static, and OpenRouter models and clears or removes accurately`() {
        val geminiLive = FetchedModelOption("gemini-4-live", "Gemini 4 Live", "Gemini Live")
        val geminiStatic = FetchedModelOption("gemini-2.5-pro", "Gemini 2.5 Pro", "Gemini")
        val openRouter = FetchedModelOption("anthropic/claude-3.7-sonnet", "Claude 3.7 Sonnet", "OpenRouter")

        FetchedModelsStore.recordWorkingModel(context, geminiLive)
        FetchedModelsStore.recordWorkingModel(context, geminiStatic)
        FetchedModelsStore.recordWorkingModel(context, openRouter)
        // Recording same ID updates rather than duplicates
        FetchedModelsStore.recordWorkingModel(context, geminiStatic.copy(displayName = "Gemini 2.5 Pro (Verified)"))

        val combined = FetchedModelsStore.load(context)
        assertEquals(3, combined.size)
        assertEquals(listOf("gemini-4-live", "gemini-2.5-pro", "anthropic/claude-3.7-sonnet"), combined.map { it.id })
        assertEquals("Gemini 2.5 Pro (Verified)", combined[1].displayName)
        assertEquals(setOf("gemini-4-live", "gemini-2.5-pro"), FetchedModelsStore.getWorkingIds(context, "Gemini"))
        assertEquals(setOf("anthropic/claude-3.7-sonnet"), FetchedModelsStore.getWorkingIds(context, "OpenRouter"))

        FetchedModelsStore.removeWorkingModel(context, "OpenRouter", "anthropic/claude-3.7-sonnet")
        assertEquals(listOf("gemini-4-live", "gemini-2.5-pro"), FetchedModelsStore.load(context).map { it.id })

        FetchedModelsStore.recordWorkingModel(context, openRouter)
        FetchedModelsStore.clearProvider(context, KeyProvider.GEMINI)
        val afterClear = FetchedModelsStore.load(context)
        assertEquals(listOf("anthropic/claude-3.7-sonnet"), afterClear.map { it.id })
    }

    @Test
    fun `specificationEnabled persists and gates modelOverrideFor without erasing saved choice`() {
        val updated = ExternalAssistantPrefs.update(context) { cur ->
            cur.copy(specificationEnabled = true)
                .withFeatureModelOverride(AssistantFeature.CODING, "anthropic/claude-3.7-sonnet")
        }
        assertTrue(updated.specificationEnabled)
        assertEquals("anthropic/claude-3.7-sonnet", updated.modelOverrideFor(AssistantFeature.CODING))

        val turnedOff = ExternalAssistantPrefs.update(context) { it.copy(specificationEnabled = false) }
        val reloadedOff = ExternalAssistantPrefs.load(context)
        assertFalse(turnedOff.specificationEnabled)
        assertFalse(reloadedOff.specificationEnabled)
        assertNull(reloadedOff.modelOverrideFor(AssistantFeature.CODING))
        assertEquals("anthropic/claude-3.7-sonnet", reloadedOff.rawModelOverrideFor(AssistantFeature.CODING))
    }

    @Test
    fun `isLiveModelId identifies Gemini Live models and excludes static options`() {
        assertTrue(com.example.core.live.GeminiModelCatalog.isLiveModelId("models/gemini-4-live"))
        assertTrue(com.example.core.live.GeminiModelCatalog.isLiveModelId("gemini-2.5-flash-native-audio-preview-12-2025"))
        assertFalse(com.example.core.live.GeminiModelCatalog.isLiveModelId("gemini-2.5-pro"))
        assertFalse(com.example.core.live.GeminiModelCatalog.isLiveModelId("anthropic/claude-3.7-sonnet"))
    }
}


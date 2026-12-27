package com.example.core.personalization

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.wakeword.WakeWordStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PersonalizationAndShakeTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        PersonalizationStore.clearAll(context)
        PersonalizationStore.setEnabled(context, false)
        WakeWordStore.setShakeToListenEnabled(context, false)
        WakeWordStore.setShakeListenSeconds(context, 4)
        WakeWordStore.setShakeSensitivity(context, 0.55f)
    }

    @Test
    fun `PersonalizationStore supports add, update, delete, clear, and consent prompt gating`() {
        val initial = PersonalizationStore.load(context)
        assertFalse(initial.enabled)
        assertTrue(initial.items.isEmpty())
        assertEquals("", PersonalizationStore.buildPromptGuidance(initial))

        val added = PersonalizationStore.addItem(context, "Name", "Alex", PersonalCategory.IDENTITY)
        val itemId = added.items.first().id
        assertEquals("Alex", added.items.first().value)
        // Still empty when toggle is OFF
        assertEquals("", PersonalizationStore.buildPromptGuidance(added))

        val enabled = PersonalizationStore.setEnabled(context, true)
        val prompt = PersonalizationStore.buildPromptGuidance(enabled)
        assertTrue(prompt.contains("Alex"))
        assertTrue(prompt.contains("ASK", ignoreCase = true))

        val updated = PersonalizationStore.updateItem(
            context,
            itemId,
            "Name",
            "Jordan",
            PersonalCategory.IDENTITY,
        )
        assertEquals("Jordan", updated.items.first().value)
        assertTrue(PersonalizationStore.buildPromptGuidance(updated).contains("Jordan"))

        val reloaded = PersonalizationStore.load(context)
        assertTrue(reloaded.enabled)
        assertEquals("Jordan", reloaded.items.first().value)

        val afterDelete = PersonalizationStore.deleteItem(context, itemId)
        assertTrue(afterDelete.items.isEmpty())
        assertEquals("", PersonalizationStore.buildPromptGuidance(afterDelete))
    }

    @Test
    fun `WakeWordStore persists Shake-to-Listen toggle, duration window, and sensitivity`() {
        WakeWordStore.setShakeToListenEnabled(context, true)
        WakeWordStore.setShakeListenSeconds(context, 6)
        WakeWordStore.setShakeSensitivity(context, 0.8f)

        val reloaded = WakeWordStore.load(context)
        assertTrue(reloaded.shakeToListenEnabled)
        assertEquals(6, reloaded.shakeListenSeconds)
        assertEquals(0.8f, reloaded.shakeSensitivity, 0.001f)

        // Clamping check
        val clampedHigh = WakeWordStore.setShakeListenSeconds(context, 99)
        assertEquals(WakeWordStore.MAX_SHAKE_LISTEN_SECONDS, clampedHigh.shakeListenSeconds)
        val clampedLow = WakeWordStore.setShakeListenSeconds(context, 1)
        assertEquals(WakeWordStore.MIN_SHAKE_LISTEN_SECONDS, clampedLow.shakeListenSeconds)
    }
}

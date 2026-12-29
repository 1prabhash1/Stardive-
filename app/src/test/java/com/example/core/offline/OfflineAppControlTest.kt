package com.example.core.offline

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.appcontrol.AppLogoVariant
import com.example.core.appcontrol.AppSelfCommand
import com.example.core.appcontrol.StardiveAppController
import com.example.core.protocol.Action
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineAppControlTest {

    @Test
    fun `offline fixed rule parser recognizes stardive self control commands`() {
        val logoCmd = OfflineFixedRuleParser.parse("Change Stardive app icon to solar gold")
        assertTrue(logoCmd is FixedOfflineCommand.AppControl)
        assertEquals(
            AppSelfCommand.SwitchLogo(AppLogoVariant.SOLAR),
            (logoCmd as FixedOfflineCommand.AppControl).command,
        )

        val tourCmd = OfflineFixedRuleParser.parse("Open hint tour")
        assertTrue(tourCmd is FixedOfflineCommand.AppControl)
        assertEquals(
            AppSelfCommand.OpenScreen("hint_tour"),
            (tourCmd as FixedOfflineCommand.AppControl).command,
        )

        val translateCmd = OfflineFixedRuleParser.parse("Open live call translate")
        assertTrue(translateCmd is FixedOfflineCommand.AppControl)
        assertEquals(
            AppSelfCommand.OpenScreen("live_call_translate"),
            (translateCmd as FixedOfflineCommand.AppControl).command,
        )

        val modeCmd = OfflineFixedRuleParser.parse("Switch to hint mode")
        assertTrue(modeCmd is FixedOfflineCommand.AppControl)
        assertEquals(
            AppSelfCommand.SwitchInteractionMode("hint"),
            (modeCmd as FixedOfflineCommand.AppControl).command,
        )
    }

    @Test
    fun `protected screen fallback returns null when no offline gguf model is downloaded`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Clean any stray downloaded model directories in test sandbox
        OfflineModelCatalog.modelsRootDir(context).deleteRecursively()
        OfflineModeStore.selectModel(context, null)

        val fakePhone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = Observation(
                jpegBytes = null,
                width = 1080.0,
                height = 2400.0,
                elements = listOf(
                    ScreenElement(
                        index = 1,
                        kind = "EditText",
                        label = "Password",
                        identifier = "password_input",
                        x = 0.0,
                        y = 0.0,
                        width = 100.0,
                        height = 100.0,
                        isClickable = true,
                        isEditable = true,
                        isPassword = true,
                    ),
                ),
                appPackage = "com.bank.app",
            )

            override suspend fun perform(action: Action, decidedFrom: Observation) {}
        }

        val result = LocalProtectedScreenFallback.handleProtectedScreenLocally(
            context = context,
            phone = fakePhone,
            llmEngine = OfflineLlmEngine(context),
            reason = "Password or OTP field detected",
            commandOrTarget = "Continue",
            toolName = "read_screen",
        )
        assertNull(result)
    }

    @Test
    fun `app logo parser handles aliases cleanly`() {
        assertEquals(AppLogoVariant.DEFAULT, AppLogoVariant.parse("cosmic"))
        assertEquals(AppLogoVariant.SOLAR, AppLogoVariant.parse("gold"))
        assertEquals(AppLogoVariant.EMERALD, AppLogoVariant.parse("emerald"))
        assertEquals(AppLogoVariant.CRIMSON, AppLogoVariant.parse("ruby"))
        assertEquals("hint_tour", StardiveAppController.normalizeRouteKey("walkthrough"))
        assertEquals("live_call_translate", StardiveAppController.normalizeRouteKey("call_translate"))
    }
}

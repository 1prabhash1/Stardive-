package com.example

import com.example.core.overlay.FloatingCharacter3D
import com.example.core.overlay.FloatingStopStyle
import com.example.core.reader.PdfBookReaderEngine
import com.example.core.updates.OtaPackageManager
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FeatureVerificationTest {

    @Test
    fun parseGitHubRepo_handlesUserStardiveGitUrl() {
        val parsed = OtaPackageManager.parseGitHubRepo("https://github.com/1prabhash1/Stardive-.git")
        assertNotNull(parsed)
        assertEquals("1prabhash1", parsed?.first)
        assertEquals("Stardive-", parsed?.second)

        val shortForm = OtaPackageManager.parseGitHubRepo("1prabhash1/Stardive-")
        assertEquals("1prabhash1" to "Stardive-", shortForm)

        assertNull(OtaPackageManager.parseGitHubRepo("https://example.com/not-github/repo"))
    }

    @Test
    fun compareVersions_handlesLeadingVAndPatchNumbers() {
        assertEquals("1.2.3", OtaPackageManager.normalizeVersionTag("v1.2.3"))
        assertTrue(OtaPackageManager.compareVersions("1.0.1", "1.0.0") > 0)
        assertTrue(OtaPackageManager.compareVersions("1.2.0", "1.1.9") > 0)
        assertEquals(0, OtaPackageManager.compareVersions("1.0", "1.0.0"))
        assertTrue(OtaPackageManager.compareVersions("1.0", "2.0.0") < 0)
    }

    @Test
    fun shouldCheckUpdateForPrompt_matchesNaturalRequests() {
        assertTrue(OtaPackageManager.shouldCheckUpdateForPrompt("check whether you have any update"))
        assertTrue(OtaPackageManager.shouldCheckUpdateForPrompt("Is there a new version on GitHub?"))
        assertFalse(OtaPackageManager.shouldCheckUpdateForPrompt("Open WhatsApp and call mom"))
    }

    @Test
    fun otaSafetyValidation_blocksExecutableCodeAndBadSha() {
        val maliciousPayload = JSONObject().put("note", "evil.dex loader")
        val maliciousPack = JSONObject()
            .put("version", "2.0.0")
            .put("sha256", OtaPackageManager.computeSha256Hex(maliciousPayload.toString()))
            .put("payload", maliciousPayload)
        assertTrue(OtaPackageManager.validatePackSafetyAndIntegrity(maliciousPack).isFailure)

        val goodPayload = JSONObject().put("call_translate_hint", "Fast turn switch")
        val goodPack = JSONObject()
            .put("version", "1.0.5")
            .put("sha256", OtaPackageManager.computeSha256Hex(goodPayload.toString()))
            .put("payload", goodPayload)
        assertTrue(OtaPackageManager.validatePackSafetyAndIntegrity(goodPack).isSuccess)

        val tamperedPack = JSONObject()
            .put("version", "1.0.5")
            .put("sha256", "0".repeat(64))
            .put("payload", goodPayload)
        assertTrue(OtaPackageManager.validatePackSafetyAndIntegrity(tamperedPack).isFailure)
    }

    @Test
    fun pdfBookReader_chunksAndExplainsTextCleanly() {
        val longText = List(40) { "Sentence number $it explains how the solar system orbits stably." }.joinToString(" ")
        val pages = PdfBookReaderEngine.chunkTextIntoPages(longText, maxCharsPerPage = 400)
        assertTrue(pages.size >= 4)

        val explained = PdfBookReaderEngine.buildStructuredExplanation("Astronomy", 0, pages.first())
        assertTrue(explained.contains("Overview (Part 1)"))
        assertTrue(explained.contains("Key takeaways"))
    }

    @Test
    fun floatingStopStyleAndCharacters_roundTripWireValues() {
        assertEquals(FloatingStopStyle.CLASSIC, FloatingStopStyle.fromWire("classic"))
        assertEquals(FloatingStopStyle.CHARACTER_3D, FloatingStopStyle.fromWire("character_3d"))
        assertEquals(FloatingCharacter3D.AERO, FloatingCharacter3D.fromWire("aero"))
        assertEquals(FloatingCharacter3D.NOVA, FloatingCharacter3D.fromWire("nova"))
        assertEquals(FloatingCharacter3D.LUMI, FloatingCharacter3D.fromWire("lumi"))
    }
}

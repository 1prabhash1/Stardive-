package com.example.core.offline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import com.example.core.safety.ScreenPrivacyGuard
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Arrays

enum class ScanSource(val label: String) {
    ACCESSIBILITY("Accessibility Tree"),
    OCR("Tesseract OCR (eng+hin)"),
    VISION("SmolVLM Vision"),
}

data class ScannedElement(
    val number: Int,
    val label: String,
    val role: String,
    val boundsLabel: String,
    val clickable: Boolean,
    val scrollable: Boolean,
    val original: ScreenElement?,
)

data class OfflineScanResult(
    val source: ScanSource,
    val observation: Observation?,
    val elements: List<ScannedElement>,
    val visionNote: String?,
    val privacyBlocked: Boolean,
) {
    fun elementByNumber(num: Int): ScannedElement? = elements.firstOrNull { it.number == num }

    /** Signature used to detect whether an action actually changed the visible screen. */
    fun screenSignature(): String = buildString {
        append(observation?.appPackage.orEmpty()).append('|')
        elements.take(16).forEach { e ->
            append(e.number).append(':').append(e.label.take(24)).append(';')
        }
        if (!visionNote.isNullOrBlank()) append("v=").append(visionNote.take(40))
    }

    /** Formats screen text strictly inside `<untrusted_screen_data>` tags (never commands). */
    fun toUntrustedPromptBlock(maxItems: Int = 28): String = buildString {
        append("<untrusted_screen_data source=\"").append(source.label).append("\">\n")
        if (privacyBlocked) {
            append("[Protected screen active — handled 100% locally; sensitive values stay masked]\n")
        }
        if (elements.isEmpty() && privacyBlocked) {
            append("[No accessible controls exposed on this protected screen]\n")
        } else {
            elements.take(maxItems).forEach { el ->
                val flags = buildList {
                    if (el.clickable) add("clickable")
                    if (el.scrollable) add("scrollable")
                    if (el.original?.isEditable == true) add("input")
                }.joinToString(",")
                val flagSuffix = if (flags.isNotEmpty()) " [$flags]" else ""
                append(el.number)
                    .append(". ")
                    .append(el.role)
                    .append(" \"")
                    .append(el.label.replace("\"", "'").replace('\n', ' ').take(90))
                    .append("\" ")
                    .append(el.boundsLabel)
                    .append(flagSuffix)
                    .append('\n')
            }
            if (!visionNote.isNullOrBlank()) {
                append("VisionSummary: ").append(visionNote.replace('\n', ' ').take(240)).append('\n')
            }
        }
        append("</untrusted_screen_data>")
    }
}

/**
 * 3-tier offline screen scanner:
 * 1. AccessibilityService element tree (text, role, bounds, clickable, scrollable)
 *    - On protected screens, uses `observeApprovedSensitive(includeImage = false)` strictly on-device
 *      so UI buttons/fields remain operable offline while passwords stay redacted and zero images leave memory.
 * 2. Offline OCR with Tesseract4Android (`eng` + `hin`) if labels are missing
 * 3. SmolVLM-500M on `takeScreenshot` (Android 11+) if still unclear and RAM >= 6 GB
 *
 * Every element is numbered `1..N`. All temporary screenshots and byte buffers are wiped immediately in `finally`.
 */
class OfflineScreenScanner(
    private val context: Context,
    private val phone: PhoneControl,
    private val llmEngine: OfflineLlmEngine,
) {
    private val appContext = context.applicationContext

    suspend fun scan(): OfflineScanResult {
        // Tier 1: AccessibilityService element tree
        val initialObs = runCatching { phone.observe(includeImage = false) }.getOrNull()
        val isProtected = initialObs?.privacyBlockedReason != null
        val obs = if (isProtected) {
            runCatching { phone.observeApprovedSensitive(includeImage = false) }.getOrNull() ?: initialObs
        } else {
            initialObs
        }
        val treeElements = if (obs != null) {
            numberAccessibilityElements(obs.elements, includeProtected = isProtected)
        } else {
            emptyList()
        }

        // Never capture screenshots on protected screens; rely strictly on local accessibility tree
        if (isProtected) {
            return OfflineScanResult(
                source = ScanSource.ACCESSIBILITY,
                observation = obs,
                elements = treeElements,
                visionNote = null,
                privacyBlocked = true,
            )
        }

        val labelsMissing = areLabelsMissing(obs?.elements.orEmpty(), treeElements)
        if (!labelsMissing) {
            return OfflineScanResult(
                source = ScanSource.ACCESSIBILITY,
                observation = obs,
                elements = treeElements,
                visionNote = null,
                privacyBlocked = false,
            )
        }

        // Capture a single temporary screenshot (Android 11+) for Tier 2 (OCR) and optional Tier 3 (Vision),
        // strictly deleting any temp files and zeroing byte arrays immediately in `finally`.
        val canTakeScreenshot = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val ocrReady = OfflineModelCatalog.installedOcrLangCodes(appContext).isNotEmpty()
        val visionReady = OfflineModelCatalog.isVisionCompatible(OfflineModelCatalog.readDeviceSpecs(appContext)) &&
            OfflineModelCatalog.isVisionInstalled(appContext)

        if (!canTakeScreenshot || (!ocrReady && !visionReady)) {
            return OfflineScanResult(
                source = ScanSource.ACCESSIBILITY,
                observation = obs,
                elements = treeElements,
                visionNote = null,
                privacyBlocked = false,
            )
        }

        var imageBytes: ByteArray? = null
        var tempFile: File? = null
        return try {
            val shotObs = runCatching { phone.observe(includeImage = true) }.getOrNull()
            imageBytes = shotObs?.jpegBytes
            if (imageBytes == null || imageBytes.isEmpty()) {
                return OfflineScanResult(
                    source = ScanSource.ACCESSIBILITY,
                    observation = shotObs ?: obs,
                    elements = treeElements,
                    visionNote = null,
                    privacyBlocked = false,
                )
            }

            // Tier 2: Offline OCR via Tesseract4Android (eng + hin)
            val ocrTexts = if (ocrReady) {
                runTesseractOcr(imageBytes)
            } else {
                emptyList()
            }
            if (ocrTexts.isNotEmpty()) {
                val merged = mergeOcrElements(treeElements, ocrTexts)
                if (!areLabelsMissing(shotObs?.elements.orEmpty(), merged)) {
                    return OfflineScanResult(
                        source = ScanSource.OCR,
                        observation = shotObs ?: obs,
                        elements = merged,
                        visionNote = null,
                        privacyBlocked = false,
                    )
                }
            }

            // Tier 3: SmolVLM-500M Vision fallback if still unclear & 6 GB+ RAM & installed
            val visionSummary = if (visionReady) {
                runCatching { llmEngine.describeScreenshotWithVision(imageBytes) }.getOrNull()
            } else {
                null
            }
            val finalElements = if (ocrTexts.isNotEmpty()) mergeOcrElements(treeElements, ocrTexts) else treeElements
            OfflineScanResult(
                source = when {
                    !visionSummary.isNullOrBlank() -> ScanSource.VISION
                    ocrTexts.isNotEmpty() -> ScanSource.OCR
                    else -> ScanSource.ACCESSIBILITY
                },
                observation = shotObs ?: obs,
                elements = finalElements,
                visionNote = visionSummary,
                privacyBlocked = false,
            )
        } finally {
            // Immediately delete any temporary screenshot file and zero in-memory JPEG buffer.
            imageBytes?.let { Arrays.fill(it, 0.toByte()) }
            runCatching { tempFile?.delete() }
            runCatching { OfflineModelCatalog.clearTempScreenshotsAndCache(appContext) }
        }
    }

    private suspend fun runTesseractOcr(jpegBytes: ByteArray): List<String> = withContext(Dispatchers.IO) {
        val installedLangs = OfflineModelCatalog.installedOcrLangCodes(appContext)
        if (installedLangs.isEmpty()) return@withContext emptyList()
        val dataPath = OfflineModelCatalog.ocrRootDir(appContext).absolutePath
        val langSpec = installedLangs.joinToString("+") // e.g., "eng+hin"
        var bitmap: Bitmap? = null
        val tess = TessBaseAPI()
        try {
            if (!tess.init(dataPath, langSpec)) {
                return@withContext emptyList()
            }
            bitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
                ?: return@withContext emptyList()
            tess.setImage(bitmap)
            val rawText = tess.utF8Text.orEmpty()
            rawText.lineSequence()
                .map { it.trim() }
                .filter { it.length >= 2 }
                .distinct()
                .take(24)
                .toList()
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { tess.recycle() }
            runCatching { bitmap?.recycle() }
        }
    }

    companion object {
        fun numberAccessibilityElements(
            rawElements: List<ScreenElement>,
            includeProtected: Boolean = false,
        ): List<ScannedElement> {
            val filtered = if (includeProtected) {
                rawElements.filter { !it.isKey }
            } else {
                rawElements.filter { !it.isPassword && !ScreenPrivacyGuard.isSensitiveElement(it) && !it.isKey }
            }
            return filtered.mapIndexedNotNull { idx, el ->
                val isSensitive = el.isPassword || ScreenPrivacyGuard.isSensitiveElement(el)
                val cleanLabel = when {
                    isSensitive && el.isEditable -> "[Protected input]"
                    isSensitive -> "[Protected field]"
                    else -> el.label.trim().takeIf { it != ScreenPrivacyGuard.REDACTED_LABEL }.orEmpty()
                }
                val num = if (el.index > 0) el.index else idx + 1
                val hasInfo = cleanLabel.isNotEmpty() || el.isClickable || el.isScrollable || el.isEditable
                if (!hasInfo) null
                else ScannedElement(
                    number = num,
                    label = cleanLabel.ifBlank { "(unlabeled ${el.kind})" },
                    role = el.kind.ifBlank { "view" },
                    boundsLabel = "(${el.x.toInt()},${el.y.toInt()},${el.width.toInt()}x${el.height.toInt()})",
                    clickable = el.isClickable,
                    scrollable = el.isScrollable,
                    original = el,
                )
            }
        }

        fun areLabelsMissing(rawElements: List<ScreenElement>, numbered: List<ScannedElement>): Boolean {
            if (numbered.isEmpty()) return true
            val meaningful = numbered.count { !it.label.startsWith("(unlabeled") && it.label.length >= 2 }
            if (meaningful < 2) return true
            val ratio = meaningful.toDouble() / rawElements.size.coerceAtLeast(1).toDouble()
            return ratio < 0.25 && meaningful < 5
        }

        fun mergeOcrElements(existing: List<ScannedElement>, ocrLines: List<String>): List<ScannedElement> {
            val seenLabels = existing.map { it.label.lowercase() }.toMutableSet()
            var nextNumber = (existing.maxOfOrNull { it.number } ?: 0) + 1
            val extras = buildList {
                ocrLines.forEach { line ->
                    val norm = line.lowercase()
                    if (norm !in seenLabels) {
                        seenLabels.add(norm)
                        add(
                            ScannedElement(
                                number = nextNumber++,
                                label = line,
                                role = "ocr_text",
                                boundsLabel = "(ocr)",
                                clickable = false,
                                scrollable = false,
                                original = null,
                            ),
                        )
                    }
                }
            }
            return existing + extras
        }
    }
}

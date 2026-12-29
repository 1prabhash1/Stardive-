package com.example.core.appcontrol

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class IconAiAssessment(
    val score: Int,
    val badge: String,
    val summary: String,
    val recommendedVariant: AppLogoVariant,
    val contrastRatioScore: Int,
    val vibrancyScore: Int,
    val sharpnessScore: Int,
)

data class CustomIconUiState(
    val customIconPath: String? = null,
    val assessment: IconAiAssessment? = null,
    val isAnalyzing: Boolean = false,
    val statusNote: String? = null,
)

/**
 * Evaluates user-selected gallery images with on-device vision heuristics (contrast, center
 * composition, vibrancy, edge sharpness), recommends the matching Stardive adaptive icon theme,
 * saves a crisp cropped PNG in private app storage, and pins a custom home-screen shortcut via
 * ShortcutManagerCompat — using ZERO storage permissions (Photo Picker only).
 */
object AppIconAiAdvisor {

    private const val ICON_FILE_NAME = "custom_launcher_icon.png"
    private const val META_FILE_NAME = "custom_launcher_icon_meta.json"
    private const val TARGET_SIZE_PX = 256

    private val _state = MutableStateFlow(CustomIconUiState())
    val state: StateFlow<CustomIconUiState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context): CustomIconUiState {
        if (loaded) return _state.value
        val ctx = context.applicationContext
        val iconFile = iconFile(ctx)
        val metaFile = metaFile(ctx)
        val assessment = if (metaFile.isFile) {
            runCatching {
                val obj = JSONObject(metaFile.readText())
                IconAiAssessment(
                    score = obj.optInt("score", 80),
                    badge = obj.optString("badge", "Custom Icon Ready"),
                    summary = obj.optString("summary", "Saved from your gallery."),
                    recommendedVariant = AppLogoVariant.parse(obj.optString("variant")) ?: AppLogoVariant.DEFAULT,
                    contrastRatioScore = obj.optInt("contrast", 80),
                    vibrancyScore = obj.optInt("vibrancy", 80),
                    sharpnessScore = obj.optInt("sharpness", 80),
                )
            }.getOrNull()
        } else null

        _state.value = CustomIconUiState(
            customIconPath = if (iconFile.isFile) iconFile.absolutePath else null,
            assessment = assessment,
        )
        loaded = true
        return _state.value
    }

    suspend fun analyzeAndSaveFromUri(context: Context, uri: Uri): CustomIconUiState {
        val ctx = context.applicationContext
        _state.value = _state.value.copy(isAnalyzing = true, statusNote = "AI is analyzing icon contrast & framing…")
        return withContext(Dispatchers.IO) {
            val decoded = decodeSampledBitmap(ctx, uri, TARGET_SIZE_PX)
            if (decoded == null) {
                val errState = _state.value.copy(
                    isAnalyzing = false,
                    statusNote = "Could not read selected image.",
                )
                _state.value = errState
                return@withContext errState
            }

            val cropped = renderRoundedAdaptiveSquare(decoded, TARGET_SIZE_PX)
            if (cropped !== decoded) decoded.recycle()

            val pixels = IntArray(cropped.width * cropped.height)
            cropped.getPixels(pixels, 0, cropped.width, 0, 0, cropped.width, cropped.height)
            val assessment = evaluatePixels(pixels, cropped.width, cropped.height)

            val outFile = iconFile(ctx)
            FileOutputStream(outFile).use { fos ->
                cropped.compress(Bitmap.CompressFormat.PNG, 96, fos)
            }
            cropped.recycle()

            saveMeta(ctx, assessment)
            StardiveAppController.switchLogo(ctx, assessment.recommendedVariant)

            val next = CustomIconUiState(
                customIconPath = outFile.absolutePath,
                assessment = assessment,
                isAnalyzing = false,
                statusNote = "Saved custom icon · Synced launcher ring to ${assessment.recommendedVariant.label}.",
            )
            _state.value = next
            loaded = true
            next
        }
    }

    fun pinCustomShortcutToHome(context: Context, label: String = "Stardive"): Boolean {
        val ctx = context.applicationContext
        val file = iconFile(ctx)
        if (!file.isFile) return false
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) {
            _state.value = _state.value.copy(statusNote = "Launcher does not support pinned shortcuts.")
            return false
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return false
        val shortcut = ShortcutInfoCompat.Builder(ctx, "stardive_custom_gallery_icon")
            .setShortLabel(label.take(18).ifBlank { "Stardive" })
            .setLongLabel("Open Stardive")
            .setIcon(IconCompat.createWithBitmap(bmp))
            .setIntent(
                Intent(ctx, MainActivity::class.java).apply {
                    action = Intent.ACTION_VIEW
                },
            )
            .build()
        val ok = ShortcutManagerCompat.requestPinShortcut(ctx, shortcut, null)
        bmp.recycle()
        _state.value = _state.value.copy(
            statusNote = if (ok) {
                "Home screen custom icon prompt sent!"
            } else {
                "Could not request pinned shortcut."
            },
        )
        return ok
    }

    fun clearCustomIcon(context: Context) {
        val ctx = context.applicationContext
        runCatching { iconFile(ctx).delete() }
        runCatching { metaFile(ctx).delete() }
        _state.value = CustomIconUiState(statusNote = "Reset to built-in Stardive launcher icon.")
    }

    /** Pure-Kotlin image assessment helper so contrast/sharpness/color mapping is fast and testable. */
    internal fun evaluatePixels(pixels: IntArray, width: Int, height: Int): IconAiAssessment {
        if (pixels.isEmpty() || width <= 2 || height <= 2) {
            return IconAiAssessment(
                score = 50,
                badge = "Default",
                summary = "Basic icon fit.",
                recommendedVariant = AppLogoVariant.DEFAULT,
                contrastRatioScore = 50,
                vibrancyScore = 50,
                sharpnessScore = 50,
            )
        }

        var minLum = 255f
        var maxLum = 0f
        var sumSat = 0f
        var edgeSum = 0f
        var count = 0
        var rWarm = 0.0
        var gCool = 0.0
        var bCyan = 0.0
        val hsv = FloatArray(3)

        val step = max(1, (width * height) / 4096)
        var i = 0
        while (i < pixels.size) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            if (lum < minLum) minLum = lum
            if (lum > maxLum) maxLum = lum

            android.graphics.Color.RGBToHSV(r, g, b, hsv)
            sumSat += hsv[1]
            rWarm += r
            gCool += g
            bCyan += b

            if (i + 1 < pixels.size) {
                val c2 = pixels[i + 1]
                val lum2 = 0.299f * ((c2 shr 16) and 0xFF) + 0.587f * ((c2 shr 8) and 0xFF) + 0.114f * (c2 and 0xFF)
                edgeSum += abs(lum - lum2)
            }
            count++
            i += step
        }

        val contrastScore = (((maxLum - minLum) / 220f) * 100f).toInt().coerceIn(25, 100)
        val vibrancyScore = ((sumSat / max(1, count)) * 135f).toInt().coerceIn(30, 100)
        val avgEdge = edgeSum / max(1, count)
        val sharpnessScore = ((avgEdge / 28f) * 100f).toInt().coerceIn(35, 100)
        val total = ((contrastScore * 0.45f) + (vibrancyScore * 0.25f) + (sharpnessScore * 0.30f))
            .toInt()
            .coerceIn(30, 99)

        val recommended = when {
            rWarm > gCool * 1.25 && rWarm > bCyan * 1.35 ->
                if (gCool > bCyan * 1.2) AppLogoVariant.SOLAR else AppLogoVariant.CRIMSON
            gCool > rWarm * 1.15 && gCool >= bCyan * 1.05 -> AppLogoVariant.EMERALD
            else -> AppLogoVariant.DEFAULT
        }

        val badge = when {
            total >= 82 -> "AI Pick · Crisp Contrast"
            total >= 65 -> "Good App Icon"
            else -> "Low Contrast · Crop Tighter"
        }
        val tip = when {
            contrastScore < 55 -> "Low foreground contrast; centered crop works best."
            sharpnessScore < 55 -> "Slightly soft edges; try a sharper logo or emblem."
            else -> "Balanced edges & color; paired with ${recommended.label}."
        }
        return IconAiAssessment(
            score = total,
            badge = badge,
            summary = tip,
            recommendedVariant = recommended,
            contrastRatioScore = contrastScore,
            vibrancyScore = vibrancyScore,
            sharpnessScore = sharpnessScore,
        )
    }

    private fun decodeSampledBitmap(context: Context, uri: Uri, reqSize: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        } ?: return null

        var inSample = 1
        val minSide = min(boundsOpts.outWidth, boundsOpts.outHeight)
        while (minSide / (inSample * 2) >= reqSize && minSide > 0) {
            inSample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = inSample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        }
    }

    private fun renderRoundedAdaptiveSquare(src: Bitmap, outSize: Int): Bitmap {
        val minSide = min(src.width, src.height).coerceAtLeast(1)
        val left = (src.width - minSide) / 2
        val top = (src.height - minSide) / 2
        val out = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val path = Path().apply {
            addRoundRect(
                RectF(0f, 0f, outSize.toFloat(), outSize.toFloat()),
                outSize * 0.24f,
                outSize * 0.24f,
                Path.Direction.CW,
            )
        }
        canvas.clipPath(path)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(
            src,
            Rect(left, top, left + minSide, top + minSide),
            RectF(0f, 0f, outSize.toFloat(), outSize.toFloat()),
            paint,
        )
        return out
    }

    private fun iconFile(context: Context): File = File(context.filesDir, ICON_FILE_NAME)
    private fun metaFile(context: Context): File = File(context.filesDir, META_FILE_NAME)

    private fun saveMeta(context: Context, a: IconAiAssessment) {
        runCatching {
            metaFile(context).writeText(
                JSONObject()
                    .put("score", a.score)
                    .put("badge", a.badge)
                    .put("summary", a.summary)
                    .put("variant", a.recommendedVariant.wire)
                    .put("contrast", a.contrastRatioScore)
                    .put("vibrancy", a.vibrancyScore)
                    .put("sharpness", a.sharpnessScore)
                    .toString(),
            )
        }
    }
}

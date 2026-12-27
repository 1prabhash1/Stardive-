package com.example.core.wakeword

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.R
import com.example.service.StardiveWakeTileService

/**
 * Reports which zero-background-microphone wake features this specific device supports.
 */
data class ZeroMicCapabilities(
    val heyGoogleAvailable: Boolean,
    val quickSettingsTileAvailable: Boolean,
    val pinShortcutAvailable: Boolean,
    val assistantSettingsAvailable: Boolean,
) {
    /** True when at least one zero-background-mic trigger is genuinely supported on this device. */
    val isAnySupported: Boolean
        get() = heyGoogleAvailable ||
            quickSettingsTileAvailable ||
            pinShortcutAvailable ||
            assistantSettingsAvailable
}

/**
 * Helper for zero-background-microphone wake triggers:
 * - "Hey Google, open Stardive" (via Google Assistant / Gemini DSP)
 * - Google Assistant Routine guide for custom wake words
 * - Quick Settings tile (StatusBarManager on API 33+)
 * - Pinned home-screen shortcut
 * - System Digital Assistant button (ACTION_ASSIST / ACTION_VOICE_INPUT_SETTINGS)
 */
object ZeroMicWakeHelper {

    const val ACTION_ZERO_MIC_WAKE = "com.example.action.ZERO_MIC_WAKE"
    const val URI_SCHEME = "stardive"
    const val URI_HOST_WAKE = "wake"
    private const val PINNED_SHORTCUT_ID = "pinned_wake_stardive"
    private const val DYNAMIC_SHORTCUT_ID = "dynamic_wake_custom_phrase"

    private val GOOGLE_ASSISTANT_PACKAGES = listOf(
        "com.google.android.googlequicksearchbox",
        "com.google.android.apps.googleassistant",
        "com.google.android.apps.bard",
    )

    fun capabilities(context: Context): ZeroMicCapabilities {
        val pm = context.packageManager
        val heyGoogle = GOOGLE_ASSISTANT_PACKAGES.any { pkg -> isPackageInstalled(pm, pkg) }
        val qsTile = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.getSystemService(StatusBarManager::class.java) != null
        val pinShortcut = runCatching {
            ShortcutManagerCompat.isRequestPinShortcutSupported(context)
        }.getOrDefault(false)
        val assistSettings = runCatching {
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).resolveActivity(pm) != null
        }.getOrDefault(false)
        return ZeroMicCapabilities(
            heyGoogleAvailable = heyGoogle,
            quickSettingsTileAvailable = qsTile,
            pinShortcutAvailable = pinShortcut,
            assistantSettingsAvailable = assistSettings,
        )
    }

    fun isZeroMicModeSupported(context: Context): Boolean = capabilities(context).isAnySupported

    private fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0)
        }
        true
    }.getOrDefault(false)

    fun isZeroMicWakeIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        return when (intent.action) {
            ACTION_ZERO_MIC_WAKE,
            Intent.ACTION_ASSIST,
            -> true
            Intent.ACTION_VIEW -> {
                val data = intent.data ?: return false
                data.scheme.equals(URI_SCHEME, ignoreCase = true) &&
                    data.host.equals(URI_HOST_WAKE, ignoreCase = true)
            }
            else -> false
        }
    }

    fun buildWakeLaunchIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_ZERO_MIC_WAKE
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

    fun canRequestAddTile(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun requestAddQuickSettingsTile(
        context: Context,
        onResult: (message: String, isError: Boolean) -> Unit,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            onResult(
                "Pull down Quick Settings, tap Edit (pencil), and drag \"Wake Stardive\" into your tiles.",
                false,
            )
            return
        }
        val statusBarManager = context.getSystemService(StatusBarManager::class.java)
        if (statusBarManager == null) {
            onResult("Couldn’t access Quick Settings on this device.", true)
            return
        }
        val component = ComponentName(context, StardiveWakeTileService::class.java)
        val icon = Icon.createWithResource(context, R.drawable.ic_stat_stardive)
        val label = context.getString(R.string.wake_tile_label)
        runCatching {
            statusBarManager.requestAddTileService(
                component,
                label,
                icon,
                ContextCompat.getMainExecutor(context),
            ) { resultCode ->
                when (resultCode) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                        onResult("Quick Settings tile added! Pull down anytime to wake Stardive.", false)
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                        onResult("“Wake Stardive” tile is already in Quick Settings.", false)
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED ->
                        onResult("Tile wasn’t added. You can add it anytime from Quick Settings edit.", false)
                    else ->
                        onResult("Unable to add tile automatically (code $resultCode). Try Quick Settings edit.", true)
                }
            }
        }.onFailure {
            onResult("Couldn’t open tile prompt. Add \"Wake Stardive\" from Quick Settings edit.", true)
        }
    }

    /**
     * Publishes a dynamic shortcut labeled with the user's chosen custom wake word
     * so launcher search and Assistant suggestions reflect their custom phrase.
     */
    fun syncDynamicWakeShortcut(context: Context, phrase: String) {
        val clean = phrase.trim().ifBlank { return }
        val shortLabel = clean.take(25)
        val longLabel = "Wake Stardive: \"$clean\"".take(60)
        runCatching {
            val shortcut = ShortcutInfoCompat.Builder(context, DYNAMIC_SHORTCUT_ID)
                .setShortLabel(shortLabel)
                .setLongLabel(longLabel)
                .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
                .setIntent(buildWakeLaunchIntent(context))
                .build()
            ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
        }
    }

    fun pinHomeScreenShortcut(context: Context, phrase: String? = null): Pair<String, Boolean> {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            return "Long-press the Stardive app icon and drag “Wake Stardive” to your home screen." to false
        }
        val clean = phrase?.trim()?.takeIf { it.isNotEmpty() }
        val shortLabel = (clean ?: context.getString(R.string.wake_shortcut_short_label)).take(25)
        val longLabel = if (clean != null) {
            "Wake Stardive: \"$clean\"".take(60)
        } else {
            context.getString(R.string.wake_shortcut_long_label)
        }
        val shortcut = ShortcutInfoCompat.Builder(context, PINNED_SHORTCUT_ID)
            .setShortLabel(shortLabel)
            .setLongLabel(longLabel)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(buildWakeLaunchIntent(context))
            .build()
        val ok = runCatching {
            ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
        }.getOrDefault(false)
        return if (ok) {
            "Shortcut prompt sent for “$shortLabel”! Zero background mic." to false
        } else {
            "Your launcher didn’t allow pinning. Long-press Stardive icon instead." to true
        }
    }

    fun openGoogleAssistant(context: Context): Boolean {
        val pm = context.packageManager
        for (pkg in GOOGLE_ASSISTANT_PACKAGES) {
            val launch = pm.getLaunchIntentForPackage(pkg) ?: continue
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(launch) }.isSuccess) return true
        }
        return openDigitalAssistantSettings(context)
    }

    fun openDigitalAssistantSettings(context: Context): Boolean {
        val candidates = listOf(
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return true
        }
        return false
    }
}

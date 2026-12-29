package com.example.core.wakeword

import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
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

data class WakeSetupDiagnostic(
    val deepLinkResolves: Boolean,
    val assistantAppInstalled: Boolean,
    val shortcutSynced: Boolean,
    val summary: String,
)

/**
 * Helper for zero-background-microphone wake triggers:
 * - "Hey Google, open Stardive" / "Hey Google, hey Stardive" (App Actions OPEN_APP_FEATURE + Assistant Routine)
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
    private const val CAPABILITY_OPEN_APP_FEATURE = "actions.intent.OPEN_APP_FEATURE"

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
            "com.google.android.gms.actions.SEARCH_ACTION",
            Intent.ACTION_SEARCH,
            -> {
                val q = (intent.getStringExtra("query") ?: intent.getStringExtra("feature")).orEmpty()
                q.contains("stardive", ignoreCase = true)
            }
            else -> {
                val feature = intent.getStringExtra("feature").orEmpty()
                feature.contains("stardive", ignoreCase = true)
            }
        }
    }

    fun buildWakeLaunchIntent(context: Context, featurePhrase: String = "Hey Stardive"): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("$URI_SCHEME://$URI_HOST_WAKE?feature=${Uri.encode(featurePhrase)}")
            putExtra("feature", featurePhrase)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

    fun testWakeDeepLink(context: Context, phrase: String): Pair<String, Boolean> {
        val clean = phrase.trim().ifBlank { "Hey Stardive" }
        syncDynamicWakeShortcut(context, clean)
        val deepLinkIntent = buildWakeLaunchIntent(context, clean)
        val resolved = deepLinkIntent.resolveActivity(context.packageManager) != null
        if (!resolved) {
            return "Wake deep link failed to resolve for $URI_SCHEME://$URI_HOST_WAKE." to true
        }
        return runCatching {
            context.startActivity(deepLinkIntent)
            "Wake deep link verified and triggered for “$clean”." to false
        }.getOrElse { e ->
            (e.localizedMessage ?: "Couldn't launch wake deep link.") to true
        }
    }

    fun copyRoutineStarterPhrase(context: Context, phrase: String): String {
        val clean = phrase.trim().ifBlank { "Hey Stardive" }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Stardive Assistant Phrase", clean))
        return "Copied “$clean”. In Google Assistant Routines, set Starter = “$clean” and Action = “Open Stardive”."
    }

    fun inspectWakeSetup(context: Context, phrase: String): WakeSetupDiagnostic {
        val clean = phrase.trim().ifBlank { "Hey Stardive" }
        val deepLinkIntent = buildWakeLaunchIntent(context, clean)
        val deepLinkResolves = runCatching {
            deepLinkIntent.resolveActivity(context.packageManager) != null
        }.getOrDefault(false)
        val assistantInstalled = GOOGLE_ASSISTANT_PACKAGES.any { isPackageInstalled(context.packageManager, it) }
        val shortcutSynced = runCatching {
            ShortcutManagerCompat.getDynamicShortcuts(context).any { it.id == DYNAMIC_SHORTCUT_ID }
        }.getOrDefault(false)
        val summary = when {
            deepLinkResolves && assistantInstalled && shortcutSynced ->
                "Ready · Deep link, Assistant shortcut, and App Action binding active."
            deepLinkResolves && assistantInstalled ->
                "Deep link ready · Re-syncing dynamic shortcut for “$clean”."
            deepLinkResolves ->
                "Deep link ready · Install Google Assistant app for “Hey Google” voice handoff."
            else ->
                "Manifest wake route missing."
        }
        return WakeSetupDiagnostic(
            deepLinkResolves = deepLinkResolves,
            assistantAppInstalled = assistantInstalled,
            shortcutSynced = shortcutSynced,
            summary = summary,
        )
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
     * Publishes a dynamic shortcut labeled with the user's chosen wake phrase and bound to
     * `actions.intent.OPEN_APP_FEATURE` so Assistant / Gemini recognizes both "Hey Stardive"
     * and custom phrases reliably without background mic usage.
     */
    fun syncDynamicWakeShortcut(context: Context, phrase: String) {
        val clean = phrase.trim().ifBlank { return }
        val shortLabel = clean.take(25)
        val longLabel = "Wake Stardive: \"$clean\"".take(60)
        runCatching {
            val aliases = listOf(clean, "Hey Stardive", "Stardive", "Voice Control")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            val shortcut = ShortcutInfoCompat.Builder(context, DYNAMIC_SHORTCUT_ID)
                .setShortLabel(shortLabel)
                .setLongLabel(longLabel)
                .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
                .addCapabilityBinding(CAPABILITY_OPEN_APP_FEATURE, "feature", aliases)
                .setIntent(buildWakeLaunchIntent(context, clean))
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
            .setIntent(buildWakeLaunchIntent(context, clean ?: "Hey Stardive"))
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

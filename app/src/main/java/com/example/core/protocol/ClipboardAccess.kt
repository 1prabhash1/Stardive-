package com.example.core.protocol

import android.content.Context

/**
 * Persists the user's in-app Clipboard Access toggle so accessibility pasting
 * and external AI prompt copying respect the permission switch in Settings.
 */
object ClipboardAccess {
    private const val PREFS_NAME = "stardive_prefs"
    private const val KEY_CLIPBOARD_ENABLED = "clipboard_enabled"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CLIPBOARD_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CLIPBOARD_ENABLED, enabled)
            .apply()
    }
}

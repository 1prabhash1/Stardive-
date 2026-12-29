package com.example.core.overlay

import android.content.Context
import androidx.annotation.DrawableRes
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class FloatingStopStyle(val wire: String, val label: String) {
    CLASSIC("classic", "Classic Stop Pill"),
    CHARACTER_3D("character_3d", "3D Character"),
    ;

    companion object {
        fun fromWire(value: String?): FloatingStopStyle =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: CLASSIC
    }
}

enum class FloatingCharacter3D(
    val wire: String,
    val displayName: String,
    val subtitle: String,
    @DrawableRes val drawableRes: Int,
    val ringColorHex: Long,
) {
    AERO(
        wire = "aero",
        displayName = "Aero 3D",
        subtitle = "Amber drone",
        drawableRes = R.drawable.img_char_aero_3d,
        ringColorHex = 0xFFF59E0BL,
    ),
    NOVA(
        wire = "nova",
        displayName = "Nova 3D",
        subtitle = "Cat-ear porcelain",
        drawableRes = R.drawable.img_char_nova_3d,
        ringColorHex = 0xFFE879F9L,
    ),
    LUMI(
        wire = "lumi",
        displayName = "Lumi 3D",
        subtitle = "Crystal astrolabe",
        drawableRes = R.drawable.img_char_lumi_3d,
        ringColorHex = 0xFF38BDF8L,
    ),
    ;

    companion object {
        fun fromWire(value: String?): FloatingCharacter3D =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: LUMI
    }
}

data class FloatingStopUiState(
    val style: FloatingStopStyle = FloatingStopStyle.CLASSIC,
    val character: FloatingCharacter3D = FloatingCharacter3D.LUMI,
)

object FloatingStopStyleStore {
    private const val PREFS_NAME = "stardive_floating_stop_prefs"
    private const val KEY_STYLE = "floating_stop_style"
    private const val KEY_CHARACTER = "floating_stop_character"

    private val _state = MutableStateFlow(FloatingStopUiState())
    val state: StateFlow<FloatingStopUiState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context): FloatingStopUiState {
        if (loaded) return _state.value
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val next = FloatingStopUiState(
            style = FloatingStopStyle.fromWire(sp.getString(KEY_STYLE, null)),
            character = FloatingCharacter3D.fromWire(sp.getString(KEY_CHARACTER, null)),
        )
        _state.value = next
        loaded = true
        return next
    }

    fun setStyle(context: Context, style: FloatingStopStyle) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_STYLE, style.wire).apply()
        _state.value = _state.value.copy(style = style)
        loaded = true
    }

    fun setCharacter(context: Context, character: FloatingCharacter3D) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CHARACTER, character.wire)
            .putString(KEY_STYLE, FloatingStopStyle.CHARACTER_3D.wire)
            .apply()
        _state.value = FloatingStopUiState(style = FloatingStopStyle.CHARACTER_3D, character = character)
        loaded = true
    }
}

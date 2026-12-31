package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Reactive theme palette tokens backed by AppThemeStore (defaults to Blue)
val Obsidian: Color get() = AppThemeStore.palette.obsidian
val DeepSpace: Color get() = AppThemeStore.palette.deepSpace
val NavyMid: Color get() = AppThemeStore.palette.navyMid
val MutedSlate: Color get() = AppThemeStore.palette.mutedSlate

// Translucent Glass Surfaces
val SurfaceSlate: Color get() = AppThemeStore.palette.surfaceSlate
val SurfaceElevated: Color get() = AppThemeStore.palette.surfaceElevated
val SurfaceHighest: Color get() = AppThemeStore.palette.surfaceHighest
val GlassFillTop: Color get() = AppThemeStore.palette.glassFillTop
val GlassFillBottom: Color get() = AppThemeStore.palette.glassFillBottom
val GlassPurpleTop: Color get() = AppThemeStore.palette.glassPurpleTop
val GlassBlueTop: Color get() = AppThemeStore.palette.glassBlueTop
val GlassCyanTop: Color get() = AppThemeStore.palette.glassCyanTop
val GlassOverlayBar: Color get() = AppThemeStore.palette.glassOverlayBar

// Glowing Borders & Accents
val BorderSubtle: Color get() = AppThemeStore.palette.borderSubtle
val GlassHighlight: Color get() = AppThemeStore.palette.glassHighlight
val NeonBlue: Color get() = AppThemeStore.palette.neonBlue
val HorizonCyan: Color get() = AppThemeStore.palette.horizonCyan
val HorizonCyanDim: Color get() = AppThemeStore.palette.horizonCyanDim
val AuroraIndigo: Color get() = AppThemeStore.palette.auroraIndigo
val NeonPurple: Color get() = AppThemeStore.palette.neonPurple

// High-Contrast Typography
val StarlightWhite: Color get() = AppThemeStore.palette.starlightWhite
val StarlightMuted: Color get() = AppThemeStore.palette.starlightMuted
val StarlightSubtle: Color get() = AppThemeStore.palette.starlightSubtle

// Semantic Status Signals (constant across themes for clarity)
val SignalEmerald = Color(0xFF00E879)    // Ready / selected tick green
val SignalAmber = Color(0xFFFFB800)      // Caution amber
val SignalAmberContainer = Color(0xCC281B04)
val SignalCrimson = Color(0xFFFF252F)    // Warning / stop red
val SignalCrimsonContainer = Color(0xCC30070D)
val StarGold: Color get() = AppThemeStore.palette.starGold

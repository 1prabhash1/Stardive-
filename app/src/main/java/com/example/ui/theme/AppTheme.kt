package com.example.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppThemeId(
    val wire: String,
    val displayName: String,
    val swatchPrimary: Color,
    val swatchSecondary: Color,
    val swatchBackground: Color,
) {
    BLUE(
        wire = "blue",
        displayName = "Blue",
        swatchPrimary = Color(0xFF087BFF),
        swatchSecondary = Color(0xFF00D4FF),
        swatchBackground = Color(0xFF000814),
    ),
    ORANGE(
        wire = "orange",
        displayName = "Orange",
        swatchPrimary = Color(0xFFFF6D00),
        swatchSecondary = Color(0xFFFFB74D),
        swatchBackground = Color(0xFF140800),
    ),
    GREEN(
        wire = "green",
        displayName = "Green",
        swatchPrimary = Color(0xFF00C853),
        swatchSecondary = Color(0xFF00E6A0),
        swatchBackground = Color(0xFF02120B),
    ),
    PURPLE(
        wire = "purple",
        displayName = "Purple",
        swatchPrimary = Color(0xFF8B4DFF),
        swatchSecondary = Color(0xFFC57BFF),
        swatchBackground = Color(0xFF0A0416),
    ),
    RED(
        wire = "red",
        displayName = "Red",
        swatchPrimary = Color(0xFFFF2E4D),
        swatchSecondary = Color(0xFFFF7A85),
        swatchBackground = Color(0xFF160306),
    ),
    TEAL(
        wire = "teal",
        displayName = "Teal",
        swatchPrimary = Color(0xFF00ACC1),
        swatchSecondary = Color(0xFF26F0DC),
        swatchBackground = Color(0xFF021214),
    ),
    GOLD(
        wire = "gold",
        displayName = "Gold",
        swatchPrimary = Color(0xFFD99B00),
        swatchSecondary = Color(0xFFFFD54F),
        swatchBackground = Color(0xFF120E02),
    );

    companion object {
        fun fromWire(wire: String?): AppThemeId =
            entries.firstOrNull { it.wire == wire } ?: BLUE
    }
}

data class AppThemePalette(
    val id: AppThemeId,
    val obsidian: Color,
    val deepSpace: Color,
    val navyMid: Color,
    val mutedSlate: Color,
    val surfaceSlate: Color,
    val surfaceElevated: Color,
    val surfaceHighest: Color,
    val glassFillTop: Color,
    val glassFillBottom: Color,
    val glassPurpleTop: Color,
    val glassBlueTop: Color,
    val glassCyanTop: Color,
    val glassOverlayBar: Color,
    val borderSubtle: Color,
    val glassHighlight: Color,
    val neonBlue: Color,
    val horizonCyan: Color,
    val horizonCyanDim: Color,
    val auroraIndigo: Color,
    val neonPurple: Color,
    val starlightWhite: Color,
    val starlightMuted: Color,
    val starlightSubtle: Color,
    val starGold: Color,
)

fun paletteForTheme(id: AppThemeId): AppThemePalette = when (id) {
    AppThemeId.BLUE -> AppThemePalette(
        id = AppThemeId.BLUE,
        obsidian = Color(0xFF000814),
        deepSpace = Color(0xFF041226),
        navyMid = Color(0xFF08203D),
        mutedSlate = Color(0xFF1A3554),
        surfaceSlate = Color(0xD605162B),
        surfaceElevated = Color(0xEB081E3A),
        surfaceHighest = Color(0xF00D2A4E),
        glassFillTop = Color(0xC408254A),
        glassFillBottom = Color(0xC4020B1A),
        glassPurpleTop = Color(0x400A66C2),
        glassBlueTop = Color(0x47087BFF),
        glassCyanTop = Color(0x3600D4FF),
        glassOverlayBar = Color(0xD9010B19),
        borderSubtle = Color(0x6B1C426B),
        glassHighlight = Color(0x6600D4FF),
        neonBlue = Color(0xFF087BFF),
        horizonCyan = Color(0xFF00D4FF),
        horizonCyanDim = Color(0xFF063459),
        auroraIndigo = Color(0xFF2B8EFF),
        neonPurple = Color(0xFF2B8EFF),
        starlightWhite = Color(0xFFF5FAFF),
        starlightMuted = Color(0xFF9AC2E0),
        starlightSubtle = Color(0xFF5D84A8),
        starGold = Color(0xFF00D4FF),
    )

    AppThemeId.ORANGE -> AppThemePalette(
        id = AppThemeId.ORANGE,
        obsidian = Color(0xFF140800),
        deepSpace = Color(0xFF241004),
        navyMid = Color(0xFF3A1A08),
        mutedSlate = Color(0xFF5C2D12),
        surfaceSlate = Color(0xD6261206),
        surfaceElevated = Color(0xEB351908),
        surfaceHighest = Color(0xF048230D),
        glassFillTop = Color(0xC44A2208),
        glassFillBottom = Color(0xC41A0B02),
        glassPurpleTop = Color(0x40E65100),
        glassBlueTop = Color(0x47FF6D00),
        glassCyanTop = Color(0x36FFB74D),
        glassOverlayBar = Color(0xD9190A01),
        borderSubtle = Color(0x6B7A3B18),
        glassHighlight = Color(0x66FFB74D),
        neonBlue = Color(0xFFFF6D00),
        horizonCyan = Color(0xFFFFB74D),
        horizonCyanDim = Color(0xFF542806),
        auroraIndigo = Color(0xFFFF8F2B),
        neonPurple = Color(0xFFFF8F2B),
        starlightWhite = Color(0xFFFFF8F2),
        starlightMuted = Color(0xFFE0BC9A),
        starlightSubtle = Color(0xFFA87B56),
        starGold = Color(0xFFFFB74D),
    )

    AppThemeId.GREEN -> AppThemePalette(
        id = AppThemeId.GREEN,
        obsidian = Color(0xFF02120B),
        deepSpace = Color(0xFF062115),
        navyMid = Color(0xFF0A3322),
        mutedSlate = Color(0xFF185038),
        surfaceSlate = Color(0xD6062417),
        surfaceElevated = Color(0xEB093020),
        surfaceHighest = Color(0xF00F422D),
        glassFillTop = Color(0xC40A422B),
        glassFillBottom = Color(0xC402140C),
        glassPurpleTop = Color(0x4000A859),
        glassBlueTop = Color(0x4700C853),
        glassCyanTop = Color(0x3600E6A0),
        glassOverlayBar = Color(0xD902120B),
        borderSubtle = Color(0x6B1F684A),
        glassHighlight = Color(0x6600E6A0),
        neonBlue = Color(0xFF00C853),
        horizonCyan = Color(0xFF00E6A0),
        horizonCyanDim = Color(0xFF06472F),
        auroraIndigo = Color(0xFF2EDB8F),
        neonPurple = Color(0xFF2EDB8F),
        starlightWhite = Color(0xFFF3FFF9),
        starlightMuted = Color(0xFF9ED4BC),
        starlightSubtle = Color(0xFF5E997F),
        starGold = Color(0xFF00E6A0),
    )

    AppThemeId.PURPLE -> AppThemePalette(
        id = AppThemeId.PURPLE,
        obsidian = Color(0xFF0A0416),
        deepSpace = Color(0xFF150A2B),
        navyMid = Color(0xFF231144),
        mutedSlate = Color(0xFF3E2269),
        surfaceSlate = Color(0xD6170C2E),
        surfaceElevated = Color(0xEB211140),
        surfaceHighest = Color(0xF02D1756),
        glassFillTop = Color(0xC42B1554),
        glassFillBottom = Color(0xC40D051C),
        glassPurpleTop = Color(0x407C3AED),
        glassBlueTop = Color(0x478B4DFF),
        glassCyanTop = Color(0x36C57BFF),
        glassOverlayBar = Color(0xD90B0417),
        borderSubtle = Color(0x6B54308A),
        glassHighlight = Color(0x66C57BFF),
        neonBlue = Color(0xFF8B4DFF),
        horizonCyan = Color(0xFFC57BFF),
        horizonCyanDim = Color(0xFF34185C),
        auroraIndigo = Color(0xFFA86BFF),
        neonPurple = Color(0xFFA86BFF),
        starlightWhite = Color(0xFFFAF6FF),
        starlightMuted = Color(0xFFC4B0E3),
        starlightSubtle = Color(0xFF846BA8),
        starGold = Color(0xFFC57BFF),
    )

    AppThemeId.RED -> AppThemePalette(
        id = AppThemeId.RED,
        obsidian = Color(0xFF160306),
        deepSpace = Color(0xFF26070D),
        navyMid = Color(0xFF3D0D16),
        mutedSlate = Color(0xFF5E1B28),
        surfaceSlate = Color(0xD629080E),
        surfaceElevated = Color(0xEB380C14),
        surfaceHighest = Color(0xF04B121D),
        glassFillTop = Color(0xC44A101B),
        glassFillBottom = Color(0xC41A0307),
        glassPurpleTop = Color(0x40D91B3A),
        glassBlueTop = Color(0x47FF2E4D),
        glassCyanTop = Color(0x36FF7A85),
        glassOverlayBar = Color(0xD9170205),
        borderSubtle = Color(0x6B7D2434),
        glassHighlight = Color(0x66FF7A85),
        neonBlue = Color(0xFFFF2E4D),
        horizonCyan = Color(0xFFFF7A85),
        horizonCyanDim = Color(0xFF57101C),
        auroraIndigo = Color(0xFFFF526B),
        neonPurple = Color(0xFFFF526B),
        starlightWhite = Color(0xFFFFF5F6),
        starlightMuted = Color(0xFFE0AAB0),
        starlightSubtle = Color(0xFFA6666E),
        starGold = Color(0xFFFF7A85),
    )

    AppThemeId.TEAL -> AppThemePalette(
        id = AppThemeId.TEAL,
        obsidian = Color(0xFF021214),
        deepSpace = Color(0xFF052126),
        navyMid = Color(0xFF09343B),
        mutedSlate = Color(0xFF17515C),
        surfaceSlate = Color(0xD6052429),
        surfaceElevated = Color(0xEB083138),
        surfaceHighest = Color(0xF00E444D),
        glassFillTop = Color(0xC40A424A),
        glassFillBottom = Color(0xC4021316),
        glassPurpleTop = Color(0x40008EA1),
        glassBlueTop = Color(0x4700ACC1),
        glassCyanTop = Color(0x3626F0DC),
        glassOverlayBar = Color(0xD9021114),
        borderSubtle = Color(0x6B1C6773),
        glassHighlight = Color(0x6626F0DC),
        neonBlue = Color(0xFF00ACC1),
        horizonCyan = Color(0xFF26F0DC),
        horizonCyanDim = Color(0xFF06454D),
        auroraIndigo = Color(0xFF2DD4E0),
        neonPurple = Color(0xFF2DD4E0),
        starlightWhite = Color(0xFFF2FFFE),
        starlightMuted = Color(0xFF9AD4D9),
        starlightSubtle = Color(0xFF5A979E),
        starGold = Color(0xFF26F0DC),
    )

    AppThemeId.GOLD -> AppThemePalette(
        id = AppThemeId.GOLD,
        obsidian = Color(0xFF120E02),
        deepSpace = Color(0xFF211A05),
        navyMid = Color(0xFF332809),
        mutedSlate = Color(0xFF544314),
        surfaceSlate = Color(0xD6241C06),
        surfaceElevated = Color(0xEB332709),
        surfaceHighest = Color(0xF045350D),
        glassFillTop = Color(0xC445350B),
        glassFillBottom = Color(0xC4171203),
        glassPurpleTop = Color(0x40BA8700),
        glassBlueTop = Color(0x47D99B00),
        glassCyanTop = Color(0x36FFD54F),
        glassOverlayBar = Color(0xD9141002),
        borderSubtle = Color(0x6B735C1E),
        glassHighlight = Color(0x66FFD54F),
        neonBlue = Color(0xFFD99B00),
        horizonCyan = Color(0xFFFFD54F),
        horizonCyanDim = Color(0xFF4D3906),
        auroraIndigo = Color(0xFFFFB733),
        neonPurple = Color(0xFFFFB733),
        starlightWhite = Color(0xFFFFFBF0),
        starlightMuted = Color(0xFFE0CFA0),
        starlightSubtle = Color(0xFFA6925D),
        starGold = Color(0xFFFFD54F),
    )
}

object AppThemeStore {
    private const val PREFS_NAME = "stardive_app_theme"
    private const val KEY_THEME_ID = "selected_theme_id"

    private val _themeIdFlow = MutableStateFlow(AppThemeId.BLUE)
    val themeIdFlow: StateFlow<AppThemeId> = _themeIdFlow.asStateFlow()

    var currentThemeId: AppThemeId by mutableStateOf(AppThemeId.BLUE)
        private set

    var palette: AppThemePalette by mutableStateOf(paletteForTheme(AppThemeId.BLUE))
        private set

    @Volatile
    private var loaded = false

    fun load(context: Context): AppThemeId {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val id = AppThemeId.fromWire(prefs.getString(KEY_THEME_ID, AppThemeId.BLUE.wire))
        applyInMemory(id)
        AppIconSwitcher.syncIcon(context, id)
        loaded = true
        return id
    }

    fun selectTheme(context: Context, id: AppThemeId) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_THEME_ID, id.wire).apply()
        applyInMemory(id)
        AppIconSwitcher.syncIcon(context, id)
        loaded = true
    }

    fun current(context: Context): AppThemeId = if (loaded) currentThemeId else load(context)

    private fun applyInMemory(id: AppThemeId) {
        currentThemeId = id
        palette = paletteForTheme(id)
        _themeIdFlow.value = id
    }
}

object AppIconSwitcher {
    private val aliasSuffixByTheme = mapOf(
        AppThemeId.BLUE to "com.example.MainActivityBlue",
        AppThemeId.ORANGE to "com.example.MainActivityOrange",
        AppThemeId.GREEN to "com.example.MainActivityGreen",
        AppThemeId.PURPLE to "com.example.MainActivityPurple",
        AppThemeId.RED to "com.example.MainActivityRed",
        AppThemeId.TEAL to "com.example.MainActivityTeal",
        AppThemeId.GOLD to "com.example.MainActivityGold",
    )

    fun syncIcon(context: Context, themeId: AppThemeId) {
        val appCtx = context.applicationContext
        val pm = appCtx.packageManager
        val pkgName = appCtx.packageName
        val targetClass = aliasSuffixByTheme[themeId] ?: aliasSuffixByTheme.getValue(AppThemeId.BLUE)

        // Enable the active alias FIRST so the home screen never briefly shows zero launcher icons.
        runCatching {
            val targetCn = ComponentName(pkgName, targetClass)
            if (pm.getComponentEnabledSetting(targetCn) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                pm.setComponentEnabledSetting(
                    targetCn,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }

        aliasSuffixByTheme.values.forEach { aliasClass ->
            if (aliasClass != targetClass) {
                runCatching {
                    val cn = ComponentName(pkgName, aliasClass)
                    val cur = pm.getComponentEnabledSetting(cn)
                    if (cur != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                        pm.setComponentEnabledSetting(
                            cn,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP,
                        )
                    }
                }
            }
        }
    }
}


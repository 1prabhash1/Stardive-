package com.example.core.gaming

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import com.example.core.protocol.Observation
import java.util.Locale

data class GameDetectionResult(
    val isGame: Boolean,
    val confidence: Float,
    val packageName: String,
    val gameLabel: String,
    val gameCompleted: Boolean,
    val reason: String,
)

/**
 * Automatically detects whether the foreground app/screen is a game or puzzle and whether
 * a completion/victory state is visible — requiring zero manual toggle on the Home screen.
 */
object GameAutoDetector {

    private val GAME_PACKAGE_KEYWORDS = listOf(
        "game", "puzzle", "chess", "sudoku", "wordle", "2048", "tetris", "solitaire",
        "clash", "candy", "minecraft", "roblox", "pubg", "freefire", "bgmi", "codm",
        "subway", "temple", "ludo", "carrom", "arcade", "runner", "racing", "shooter",
        "trivia", "quiz", "match3", "minesweeper", "tictactoe", "checkers", "mahjong",
        "uno", "brawl", "genshin", "honkai", "valorant", "fortnite", "mario", "sonic",
        "angrybirds", "cuttherope", "crossword", "nonogram", "kakuro", "jigsaw",
    )

    private val GAME_HUD_KEYWORDS = listOf(
        "score", "high score", "level", "stage", "health", "hp", "lives", "hearts",
        "coins", "gems", "moves", "moves left", "puzzle", "board", "hint", "combo",
        "timer", "restart", "retry", "play again", "next level", "start game", "resume",
        "game over", "pause", "xp", "energy", "shield", "ammo", "wave", "round",
    )

    private val COMPLETION_KEYWORDS = listOf(
        "victory", "you win", "level complete", "level cleared", "stage clear",
        "puzzle solved", "congratulations", "well done", "completed!", "game complete",
        "mission complete", "quest complete", "all levels cleared", "next level",
        "play again", "solved!",
    )

    fun detect(
        context: Context? = null,
        observation: Observation? = null,
        snapshot: GameStateSnapshot? = null,
        explicitUserRequestedGame: Boolean = false,
    ): GameDetectionResult {
        val pkg = observation?.appPackage.orEmpty().ifBlank { snapshot?.packageName.orEmpty() }
        val pkgLower = pkg.lowercase(Locale.US)
        val reasons = mutableListOf<String>()
        var score = 0f

        // 1. OS-level Android ApplicationInfo.CATEGORY_GAME check (API 26+)
        if (context != null && pkg.isNotBlank()) {
            val isOsGame = runCatching {
                val appInfo = context.packageManager.getApplicationInfo(pkg, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appInfo.category == ApplicationInfo.CATEGORY_GAME
                } else {
                    @Suppress("DEPRECATION")
                    (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                }
            }.getOrDefault(false)
            if (isOsGame) {
                score += 0.80f
                reasons += "Android game category"
            }
        }

        // 2. Package-name keyword heuristic
        if (pkgLower.isNotBlank() && GAME_PACKAGE_KEYWORDS.any { pkgLower.contains(it) }) {
            score += 0.55f
            reasons += "game package signal"
        }

        // 3. Visible HUD / puzzle / control cues from Accessibility & lightweight perception
        val combinedLabels = buildList {
            observation?.elements?.forEach { el ->
                val l = el.label.trim().lowercase(Locale.US)
                if (l.isNotEmpty()) add(l)
            }
            snapshot?.elements?.forEach { el ->
                val l = el.label.trim().lowercase(Locale.US)
                if (l.isNotEmpty()) add(l)
            }
        }
        val hudHits = combinedLabels.count { label ->
            GAME_HUD_KEYWORDS.any { kw -> label.contains(kw) }
        }
        if (hudHits >= 2) {
            score += 0.50f
            reasons += "$hudHits game HUD cues"
        } else if (hudHits == 1) {
            score += 0.25f
            reasons += "1 game HUD cue"
        }

        if (snapshot != null && (snapshot.hasHealthIndicator || snapshot.hasScoreIndicator || snapshot.hasMapIndicator)) {
            score += 0.30f
            reasons += "HUD bars detected"
        }

        // 4. Web / embedded game canvas hint when user explicitly says "solve the game on screen"
        val isBrowserOrEmbedded = pkgLower.contains("chrome") || pkgLower.contains("browser") ||
            pkgLower.contains("webview") || pkgLower.contains("firefox") || pkgLower.contains("edge")
        if (explicitUserRequestedGame) {
            score = maxOf(score, 0.72f)
            reasons += if (isBrowserOrEmbedded) "user requested on-screen web/embedded game" else "user requested on-screen game"
        }

        val completed = combinedLabels.any { label ->
            COMPLETION_KEYWORDS.any { kw -> label.contains(kw) }
        }

        val label = friendlyLabel(context, pkg).ifBlank { "On-screen game" }
        val confidence = score.coerceIn(0f, 1f)
        return GameDetectionResult(
            isGame = confidence >= 0.45f,
            confidence = confidence,
            packageName = pkg,
            gameLabel = label,
            gameCompleted = completed,
            reason = if (reasons.isEmpty()) "no game signals detected" else reasons.joinToString(", "),
        )
    }

    private fun friendlyLabel(context: Context?, pkg: String): String {
        if (pkg.isBlank()) return ""
        if (context != null) {
            val fromPm = runCatching {
                val info = context.packageManager.getApplicationInfo(pkg, 0)
                context.packageManager.getApplicationLabel(info).toString()
            }.getOrNull()?.trim()
            if (!fromPm.isNullOrBlank()) return fromPm
        }
        return pkg.substringAfterLast('.')
            .replace('_', ' ')
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
    }
}

package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable
data class RemoteEyeAnchorsDto(
    val leftX: Float = 0.44f,
    val leftY: Float = 0.42f,
    val rightX: Float = 0.58f,
    val rightY: Float = 0.42f,
    val eyeW: Float = 0.08f,
    val eyeH: Float = 0.06f,
    val mouthX: Float? = 0.51f,
    val mouthY: Float? = 0.49f,
    val allowBlink: Boolean = true,
)

@Serializable
data class RemoteAgentDto(
    val id: String,
    val name: String,
    val defaultColor: String = "amber",
    val basePath: String? = null,
    val moods: Map<String, String> = emptyMap(),
    val colors: Map<String, Map<String, String>> = emptyMap(),
    val eyes: RemoteEyeAnchorsDto? = null,
)

@Serializable
data class RemoteAgentsManifestDto(
    val characters: List<RemoteAgentDto> = emptyList(),
)

@Serializable
data class SavedRemoteAgent(
    val id: String,
    val name: String,
    val sourceRepo: String,
    val defaultColor: String = "amber",
    val availableColors: List<String> = listOf("default"),
    val downloadedMoods: List<String> = emptyList(),
    val eyes: RemoteEyeAnchorsDto = RemoteEyeAnchorsDto(),
)

data class GitHubAgentsState(
    val repoInput: String = "",
    val isSyncing: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val remoteAgents: List<SavedRemoteAgent> = emptyList(),
)

internal data class ParsedGitHubRepo(
    val owner: String,
    val repo: String,
    val preferredBranch: String? = null,
    val directManifestUrl: String? = null,
) {
    val slug: String get() = "$owner/$repo"
}

/**
 * Fetches custom companion characters from a GitHub repository and caches their
 * 7-mood transparent PNG poses on-device under filesDir/github_agents/<id>/<color>/<mood>.png.
 */
object GitHubAgentRepository {
    private const val PREFS_NAME = "stardive_github_agents"
    private const val KEY_REPO_INPUT = "repo_input"
    private const val KEY_SAVED_AGENTS = "saved_agents_json"
    private const val CACHE_DIR = "github_agents"

    private val MOOD_FILES = listOf(
        "idle",
        "listening",
        "thinking",
        "working_tasks",
        "speaking",
        "success",
        "trying",
    )
    private val COLOR_FOLDERS = listOf("amber", "cyan", "emerald", "violet", "coral")

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    private val _state = MutableStateFlow(GitHubAgentsState())
    val state: StateFlow<GitHubAgentsState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedRepo = prefs.getString(KEY_REPO_INPUT, "") ?: ""
            val savedJson = prefs.getString(KEY_SAVED_AGENTS, null)
            val parsed = if (!savedJson.isNullOrBlank()) {
                runCatching { json.decodeFromString<List<SavedRemoteAgent>>(savedJson) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            _state.value = GitHubAgentsState(
                repoInput = savedRepo,
                remoteAgents = parsed,
            )
            loaded = true
        }
    }

    fun loadSavedAgentIds(context: Context): List<String> {
        ensureLoaded(context)
        return _state.value.remoteAgents.map { it.id }
    }

    fun spriteFile(context: Context, agentId: String, colorKey: String, moodSuffix: String): File? {
        val root = File(context.filesDir, "$CACHE_DIR/${sanitizeId(agentId)}")
        if (!root.exists()) return null
        val candidates = listOfNotNull(
            File(root, "$colorKey/$moodSuffix.png").takeIf { it.isFile },
            File(root, "default/$moodSuffix.png").takeIf { it.isFile },
            File(root, "$colorKey/idle.png").takeIf { it.isFile },
            File(root, "default/idle.png").takeIf { it.isFile },
        )
        return candidates.firstOrNull()
    }

    suspend fun syncFromGitHub(
        context: Context,
        rawRepoInput: String,
    ): Result<List<SavedRemoteAgent>> = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        val trimmed = rawRepoInput.trim()
        val parsedRepo = parseGitHubInput(trimmed)
        if (parsedRepo == null) {
            val msg = "Enter owner/repo or a https://github.com/owner/repo URL."
            _state.value = _state.value.copy(
                repoInput = trimmed,
                isSyncing = false,
                errorMessage = msg,
                statusMessage = null,
            )
            return@withContext Result.failure(IllegalArgumentException(msg))
        }

        _state.value = _state.value.copy(
            repoInput = trimmed,
            isSyncing = true,
            errorMessage = null,
            statusMessage = "Connecting to ${parsedRepo.slug}…",
        )

        try {
            val resolved = resolveManifestOrFolders(parsedRepo)
            if (resolved == null || resolved.characters.isEmpty()) {
                val msg = "No characters found. Add characters.json or PNG folders under agents/<name>/idle.png in ${parsedRepo.slug}."
                _state.value = _state.value.copy(
                    isSyncing = false,
                    errorMessage = msg,
                    statusMessage = null,
                )
                return@withContext Result.failure(IllegalStateException(msg))
            }

            val synced = mutableListOf<SavedRemoteAgent>()
            for (dto in resolved.characters) {
                val saved = downloadCharacterAssets(
                    context = context,
                    repo = parsedRepo,
                    branch = resolved.branch,
                    dto = dto,
                )
                if (saved != null) {
                    synced.add(saved)
                }
            }

            if (synced.isEmpty()) {
                val msg = "Manifest found, but no valid pose PNGs (e.g. idle.png) could be downloaded."
                _state.value = _state.value.copy(
                    isSyncing = false,
                    errorMessage = msg,
                    statusMessage = null,
                )
                return@withContext Result.failure(IllegalStateException(msg))
            }

            // Merge/update by ID so custom characters fetched across syncs stay available
            val merged = (_state.value.remoteAgents.filterNot { old -> synced.any { it.id == old.id } } + synced)
            persist(context, trimmed, merged)
            _state.value = _state.value.copy(
                repoInput = trimmed,
                isSyncing = false,
                errorMessage = null,
                statusMessage = "Synced ${synced.size} character${if (synced.size == 1) "" else "s"} from ${parsedRepo.slug}",
                remoteAgents = merged,
            )
            Result.success(synced)
        } catch (t: Throwable) {
            val msg = t.message?.takeIf { it.isNotBlank() } ?: "GitHub sync failed"
            _state.value = _state.value.copy(
                isSyncing = false,
                errorMessage = msg,
                statusMessage = null,
            )
            Result.failure(t)
        }
    }

    fun removeAgent(context: Context, agentId: String) {
        ensureLoaded(context)
        val remaining = _state.value.remoteAgents.filterNot { it.id == agentId }
        runCatching {
            File(context.filesDir, "$CACHE_DIR/${sanitizeId(agentId)}").deleteRecursively()
        }
        persist(context, _state.value.repoInput, remaining)
        _state.value = _state.value.copy(
            remoteAgents = remaining,
            statusMessage = "Removed character",
            errorMessage = null,
        )
    }

    private fun persist(context: Context, repoInput: String, agents: List<SavedRemoteAgent>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_REPO_INPUT, repoInput)
            .putString(KEY_SAVED_AGENTS, json.encodeToString(agents))
            .apply()
    }

    private data class ResolvedManifest(
        val branch: String,
        val characters: List<RemoteAgentDto>,
    )

    private fun resolveManifestOrFolders(repo: ParsedGitHubRepo): ResolvedManifest? {
        if (repo.directManifestUrl != null) {
            val body = fetchText(repo.directManifestUrl) ?: return null
            val manifest = runCatching { json.decodeFromString<RemoteAgentsManifestDto>(body) }.getOrNull()
                ?: return null
            return ResolvedManifest(repo.preferredBranch ?: "main", manifest.characters)
        }

        val branches = listOfNotNull(repo.preferredBranch, "main", "master").distinct()
        val manifestPaths = listOf("characters.json", "agents/characters.json", "manifest.json")

        for (branch in branches) {
            for (path in manifestPaths) {
                val url = rawUrl(repo.owner, repo.repo, branch, path)
                val body = fetchText(url)
                if (body != null) {
                    val parsed = runCatching { json.decodeFromString<RemoteAgentsManifestDto>(body) }.getOrNull()
                    if (parsed != null && parsed.characters.isNotEmpty()) {
                        return ResolvedManifest(branch, parsed.characters)
                    }
                }
            }
        }

        // Auto-discovery fallback via GitHub Contents API for folders under agents/ (or repo root)
        for (branch in branches) {
            val fromAgentsDir = discoverFromContentsApi(repo, branch, "agents")
            if (fromAgentsDir.isNotEmpty()) {
                return ResolvedManifest(branch, fromAgentsDir)
            }
            val fromRoot = discoverFromContentsApi(repo, branch, "")
            if (fromRoot.isNotEmpty()) {
                return ResolvedManifest(branch, fromRoot)
            }
        }
        return null
    }

    private fun discoverFromContentsApi(
        repo: ParsedGitHubRepo,
        branch: String,
        subPath: String,
    ): List<RemoteAgentDto> {
        val cleanSub = subPath.trim('/')
        val apiPath = if (cleanSub.isEmpty()) "" else "/$cleanSub"
        val apiUrl = "https://api.github.com/repos/${repo.owner}/${repo.repo}/contents$apiPath?ref=$branch"
        val listingJson = fetchText(apiUrl) ?: return emptyList()
        val array = runCatching { JSONArray(listingJson) }.getOrNull() ?: return emptyList()

        val result = mutableListOf<RemoteAgentDto>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("type") != "dir") continue
            val folderName = item.optString("name")
            if (folderName.startsWith(".") || folderName in setOf("app", "gradle", "src", "docs", "res")) continue
            val charPath = if (cleanSub.isEmpty()) folderName else "$cleanSub/$folderName"
            // Verify this folder looks like a character folder (contains idle.png or amber/idle.png or cyan/idle.png)
            val hasIdleDirect = urlExists(rawUrl(repo.owner, repo.repo, branch, "$charPath/idle.png"))
            val hasAmberIdle = !hasIdleDirect && urlExists(rawUrl(repo.owner, repo.repo, branch, "$charPath/amber/idle.png"))
            val hasCyanIdle = !hasIdleDirect && !hasAmberIdle && urlExists(rawUrl(repo.owner, repo.repo, branch, "$charPath/cyan/idle.png"))
            if (hasIdleDirect || hasAmberIdle || hasCyanIdle) {
                result.add(
                    RemoteAgentDto(
                        id = sanitizeId(folderName),
                        name = folderName.replace('_', ' ').replace('-', ' ')
                            .split(' ')
                            .filter { it.isNotBlank() }
                            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
                            .ifBlank { folderName },
                        basePath = charPath,
                    ),
                )
            }
        }
        return result
    }

    private fun downloadCharacterAssets(
        context: Context,
        repo: ParsedGitHubRepo,
        branch: String,
        dto: RemoteAgentDto,
    ): SavedRemoteAgent? {
        val safeId = sanitizeId(dto.id)
        if (safeId.isBlank()) return null
        val basePath = (dto.basePath ?: "agents/$safeId").trim('/')
        val agentDir = File(context.filesDir, "$CACHE_DIR/$safeId").apply { mkdirs() }

        val downloadedMoods = linkedSetOf<String>()
        val availableColors = linkedSetOf<String>()

        // 1. Download explicit color maps if specified in characters.json
        if (dto.colors.isNotEmpty()) {
            dto.colors.forEach { (colorKey, moodMap) ->
                val colorDir = File(agentDir, colorKey).apply { mkdirs() }
                moodMap.forEach { (moodKey, relOrUrl) ->
                    val url = resolveAssetUrl(repo, branch, basePath, relOrUrl)
                    val dest = File(colorDir, "${moodKey.lowercase()}.png")
                    if (downloadBytesToFile(url, dest)) {
                        availableColors.add(colorKey)
                        downloadedMoods.add(moodKey.lowercase())
                    }
                }
            }
        }

        // 2. Download explicit moods map OR standard <basePath>/<mood>.png into "default/"
        val flatTargetDir = File(agentDir, "default").apply { mkdirs() }
        if (dto.moods.isNotEmpty()) {
            dto.moods.forEach { (moodKey, relOrUrl) ->
                val url = resolveAssetUrl(repo, branch, basePath, relOrUrl)
                val dest = File(flatTargetDir, "${moodKey.lowercase()}.png")
                if (downloadBytesToFile(url, dest)) {
                    availableColors.add("default")
                    downloadedMoods.add(moodKey.lowercase())
                }
            }
        } else if (dto.colors.isEmpty()) {
            // Try flat pose files first: <basePath>/<mood>.png
            for (mood in MOOD_FILES) {
                val url = rawUrl(repo.owner, repo.repo, branch, "$basePath/$mood.png")
                val dest = File(flatTargetDir, "$mood.png")
                if (downloadBytesToFile(url, dest)) {
                    availableColors.add("default")
                    downloadedMoods.add(mood)
                }
            }
            // Also probe standard color subfolders if no flat idle.png existed
            if (!downloadedMoods.contains("idle")) {
                for (colorKey in COLOR_FOLDERS) {
                    val probeUrl = rawUrl(repo.owner, repo.repo, branch, "$basePath/$colorKey/idle.png")
                    val probeDest = File(File(agentDir, colorKey).apply { mkdirs() }, "idle.png")
                    if (downloadBytesToFile(probeUrl, probeDest)) {
                        availableColors.add(colorKey)
                        downloadedMoods.add("idle")
                        for (mood in MOOD_FILES) {
                            if (mood == "idle") continue
                            val moodUrl = rawUrl(repo.owner, repo.repo, branch, "$basePath/$colorKey/$mood.png")
                            val moodDest = File(File(agentDir, colorKey), "$mood.png")
                            if (downloadBytesToFile(moodUrl, moodDest)) {
                                downloadedMoods.add(mood)
                            }
                        }
                    }
                }
            }
        }

        if (downloadedMoods.isEmpty()) return null

        return SavedRemoteAgent(
            id = "gh_$safeId",
            name = dto.name.ifBlank { safeId },
            sourceRepo = repo.slug,
            defaultColor = dto.defaultColor,
            availableColors = availableColors.toList(),
            downloadedMoods = downloadedMoods.toList(),
            eyes = dto.eyes ?: RemoteEyeAnchorsDto(),
        )
    }

    private fun resolveAssetUrl(
        repo: ParsedGitHubRepo,
        branch: String,
        basePath: String,
        relOrUrl: String,
    ): String {
        val clean = relOrUrl.trim()
        if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
        val combined = if (clean.startsWith("/")) {
            clean.trimStart('/')
        } else {
            "${basePath.trim('/')}/${clean.trimStart('/')}"
        }
        return rawUrl(repo.owner, repo.repo, branch, combined)
    }

    private fun rawUrl(owner: String, repo: String, branch: String, path: String): String =
        "https://raw.githubusercontent.com/$owner/$repo/$branch/${path.trimStart('/')}"

    private fun fetchText(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json, application/json")
            .header("User-Agent", "Stardive-Android")
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun urlExists(url: String): Boolean {
        val req = Request.Builder()
            .url(url)
            .head()
            .header("User-Agent", "Stardive-Android")
            .build()
        return runCatching {
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    private fun downloadBytesToFile(url: String, dest: File): Boolean {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Stardive-Android")
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val bytes = resp.body?.bytes() ?: return false
                if (bytes.size < 64) return false
                dest.parentFile?.mkdirs()
                dest.writeBytes(bytes)
                true
            }
        }.getOrDefault(false)
    }

    internal fun parseGitHubInput(input: String): ParsedGitHubRepo? {
        val s = input.trim().removeSuffix("/")
        if (s.isEmpty()) return null

        if (s.startsWith("https://raw.githubusercontent.com/")) {
            val parts = s.removePrefix("https://raw.githubusercontent.com/").split("/").filter { it.isNotBlank() }
            if (parts.size >= 4) {
                return ParsedGitHubRepo(
                    owner = parts[0],
                    repo = parts[1].removeSuffix(".git"),
                    preferredBranch = parts[2],
                    directManifestUrl = s,
                )
            }
            return null
        }

        val cleaned = s
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
        val parts = cleaned.split("/").filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1].removeSuffix(".git")
        val branch = if (parts.size >= 4 && (parts[2] == "tree" || parts[2] == "blob")) {
            parts[3]
        } else {
            null
        }
        return ParsedGitHubRepo(owner = owner, repo = repo, preferredBranch = branch)
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "_")
}

package com.example.core.updates

import android.content.Context
import com.example.BuildConfig
import com.example.core.neural.GameProfileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class OtaPackInfo(
    val version: String,
    val title: String,
    val changelog: String,
    val sha256: String,
    val sizeBytes: Long,
    val appliedAtMs: Long,
)

data class GitHubReleaseInfo(
    val repoSlug: String,
    val latestVersion: String,
    val currentVersion: String,
    val updateAvailable: Boolean,
    val releaseName: String,
    val releaseNotes: String,
    val releaseUrl: String,
    val packAssetUrl: String?,
)

data class OtaUpdateUiState(
    val installedPack: OtaPackInfo? = null,
    val canRollback: Boolean = false,
    val availablePack: OtaPackInfo? = null,
    val manifestUrl: String = OtaPackageManager.DEFAULT_GITHUB_REPO_URL,
    val latestRelease: GitHubReleaseInfo? = null,
    val isChecking: Boolean = false,
    val isApplying: Boolean = false,
    val progress: Float = 0f,
    val statusNote: String = "Up to date · Data-only packs (no APK reinstall needed)",
    val errorMessage: String? = null,
)

/**
 * Play-Policy-Compliant Over-the-Air Small Package Updater:
 * - Scans GitHub releases (`https://github.com/1prabhash1/Stardive-.git`) or HTTPS JSON manifests
 *   and compares remote release tags against the installed app/pack version.
 * - Downloads or imports verified small JSON/weight/config packs (< 2 MB) under `noBackupFilesDir/ota_packs/`.
 * - Strictly forbids executable code (`.dex`, `.jar`, `.so`, `.apk`, `.sh`, or bytecode fields) so Dynamic Code Loading never occurs.
 * - Verifies SHA-256 checksum over the canonical payload, applies updates cleanly, and supports instant Rollback.
 */
object OtaPackageManager {

    const val DEFAULT_GITHUB_REPO_URL = "https://github.com/1prabhash1/Stardive-.git"

    private const val PREFS_NAME = "stardive_ota_prefs"
    private const val KEY_MANIFEST_URL = "ota_manifest_url"
    private const val ACTIVE_PACK_FILE = "active_pack.json"
    private const val PREVIOUS_PACK_FILE = "previous_pack.json"
    private const val OVERRIDES_FILE = "active_overrides.json"
    private const val MAX_PACK_BYTES = 2 * 1024 * 1024L

    private val FORBIDDEN_CODE_PATTERN = Regex("""\.(?:dex|jar|so|apk|odex|vdex|art|sh)\b""", RegexOption.IGNORE_CASE)
    private val GITHUB_REPO_REGEX = Regex(
        """^(?:https?://github\.com/)?([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\.git)?/?$""",
        RegexOption.IGNORE_CASE,
    )
    private val UPDATE_PROMPT_REGEX = Regex(
        """\b(check|any|new|available|latest|fetch|scan)\b.{0,28}\b(update|updates|version|release|patch|package)\b|\b(are you updated|have any update|is there an update)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val _state = MutableStateFlow(OtaUpdateUiState())
    val state: StateFlow<OtaUpdateUiState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun packDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "ota_packs").apply { mkdirs() }

    fun parseGitHubRepo(input: String): Pair<String, String>? {
        val clean = input.trim().substringBefore('#').substringBefore('?')
        val match = GITHUB_REPO_REGEX.matchEntire(clean) ?: return null
        val owner = match.groupValues[1]
        val repo = match.groupValues[2]
        if (owner.isEmpty() || repo.isEmpty()) return null
        return owner to repo
    }

    fun normalizeVersionTag(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").trim().ifEmpty { "0.0.0" }

    fun shouldCheckUpdateForPrompt(text: String): Boolean =
        UPDATE_PROMPT_REGEX.containsMatchIn(text.trim())

    fun ensureLoaded(context: Context): OtaUpdateUiState {
        if (loaded) return _state.value
        val ctx = context.applicationContext
        val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val url = sp.getString(KEY_MANIFEST_URL, DEFAULT_GITHUB_REPO_URL)
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_GITHUB_REPO_URL
        val activeFile = File(packDir(ctx), ACTIVE_PACK_FILE)
        val prevFile = File(packDir(ctx), PREVIOUS_PACK_FILE)
        val activeInfo = if (activeFile.isFile) {
            runCatching { parsePackInfo(JSONObject(activeFile.readText()), activeFile.length()) }.getOrNull()
        } else null

        _state.value = OtaUpdateUiState(
            installedPack = activeInfo,
            canRollback = activeInfo != null || prevFile.isFile,
            manifestUrl = url,
            statusNote = if (activeInfo != null) {
                "Pack v${activeInfo.version} active · No APK reinstall required"
            } else {
                "Baseline v${BuildConfig.VERSION_NAME} · Checks GitHub releases"
            },
        )
        loaded = true
        return _state.value
    }

    fun setManifestUrl(context: Context, url: String) {
        val ctx = context.applicationContext
        ensureLoaded(ctx)
        val clean = url.trim().ifEmpty { DEFAULT_GITHUB_REPO_URL }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_MANIFEST_URL, clean).apply()
        _state.value = _state.value.copy(manifestUrl = clean, errorMessage = null)
    }

    /** Checks GitHub releases (`owner/repo`) OR a direct HTTPS JSON manifest URL. */
    suspend fun checkForUpdates(context: Context): Result<OtaPackInfo?> {
        val ctx = context.applicationContext
        ensureLoaded(ctx)
        val url = _state.value.manifestUrl.trim().ifEmpty { DEFAULT_GITHUB_REPO_URL }
        if (parseGitHubRepo(url) != null && !url.endsWith(".json", ignoreCase = true)) {
            val ghResult = checkGitHubReleases(ctx, url)
            return ghResult.map { _state.value.availablePack }
        }
        if (url.isEmpty()) {
            val msg = "Configure a GitHub repo URL or HTTPS JSON manifest URL."
            _state.value = _state.value.copy(statusNote = msg, errorMessage = null)
            return Result.success(null)
        }
        if (!url.startsWith("https://", ignoreCase = true)) {
            val msg = "Only HTTPS update URLs are allowed."
            _state.value = _state.value.copy(errorMessage = msg)
            return Result.failure(IllegalArgumentException(msg))
        }


        _state.value = _state.value.copy(isChecking = true, progress = 0.25f, errorMessage = null, statusNote = "Checking pack manifest…")
        return withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(url).get().build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body?.string()?.takeIf { it.toByteArray().size <= MAX_PACK_BYTES }
                        ?: error("Manifest empty or exceeds 2 MB cap.")
                    val json = JSONObject(body)
                    val validation = validatePackSafetyAndIntegrity(json)
                    if (validation.isFailure) throw validation.exceptionOrNull()!!
                    val info = parsePackInfo(json, body.toByteArray().size.toLong())
                    val installedVer = _state.value.installedPack?.version ?: BuildConfig.VERSION_NAME
                    val isNewer = compareVersions(info.version, installedVer) > 0
                    if (isNewer) {
                        val staged = File(packDir(ctx), "staged_pack.json")
                        staged.writeText(body)
                        _state.value = _state.value.copy(
                            isChecking = false,
                            progress = 1f,
                            availablePack = info,
                            statusNote = "Update v${info.version} ready (${info.title})",
                        )
                        info
                    } else {
                        _state.value = _state.value.copy(
                            isChecking = false,
                            progress = 1f,
                            availablePack = null,
                            statusNote = "Already on latest pack (v$installedVer).",
                        )
                        null
                    }
                }
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    isChecking = false,
                    progress = 0f,
                    errorMessage = "Update check failed: ${err.localizedMessage ?: "Network error"}",
                )
            }
        }
    }

    /**
     * Scans GitHub Releases for `repoUrl` (defaulting to `https://github.com/1prabhash1/Stardive-.git`),
     * compares the latest release version against the installed app/pack version, and automatically
     * stages any small verified `.json` OTA pack asset (< 2 MB). Never downloads APKs or executable code.
     */
    suspend fun checkGitHubReleases(
        context: Context,
        repoUrl: String = _state.value.manifestUrl.ifBlank { DEFAULT_GITHUB_REPO_URL },
    ): Result<GitHubReleaseInfo> {
        val ctx = context.applicationContext
        ensureLoaded(ctx)
        val (owner, repo) = parseGitHubRepo(repoUrl)
            ?: return Result.failure(IllegalArgumentException("Invalid GitHub repository URL: $repoUrl"))
        val slug = "$owner/$repo"
        val currentVer = _state.value.installedPack?.version ?: BuildConfig.VERSION_NAME
        _state.value = _state.value.copy(
            isChecking = true,
            progress = 0.25f,
            errorMessage = null,
            statusNote = "Scanning GitHub releases for $slug…",
        )
        return withContext(Dispatchers.IO) {
            runCatching {
                val latestApi = "https://api.github.com/repos/$owner/$repo/releases/latest"
                val relJson: JSONObject? = fetchGitHubJsonObject(latestApi)
                    ?: fetchGitHubJsonArrayFirst("https://api.github.com/repos/$owner/$repo/releases")
                    ?: fetchGitHubJsonArrayFirst("https://api.github.com/repos/$owner/$repo/tags")?.let { tagObj ->
                        JSONObject()
                            .put("tag_name", tagObj.optString("name"))
                            .put("name", tagObj.optString("name"))
                            .put("body", "Latest repository tag detected on GitHub.")
                            .put("html_url", "https://github.com/$owner/$repo/releases")
                    }

                val info = if (relJson == null) {
                    GitHubReleaseInfo(
                        repoSlug = slug,
                        latestVersion = currentVer,
                        currentVersion = currentVer,
                        updateAvailable = false,
                        releaseName = "No releases published yet",
                        releaseNotes = "No GitHub releases or version tags were found in $slug.",
                        releaseUrl = "https://github.com/$owner/$repo/releases",
                        packAssetUrl = null,
                    )
                } else {
                    val rawTag = relJson.optString("tag_name").ifBlank { relJson.optString("name") }
                    val remoteVer = normalizeVersionTag(rawTag)
                    val localVer = normalizeVersionTag(currentVer)
                    val updateAvailable = compareVersions(remoteVer, localVer) > 0
                    val assets = relJson.optJSONArray("assets")
                    var jsonAssetUrl: String? = null
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.optJSONObject(i) ?: continue
                            val name = asset.optString("name").lowercase()
                            val size = asset.optLong("size", Long.MAX_VALUE)
                            val dl = asset.optString("browser_download_url")
                            if (name.endsWith(".json") && size <= MAX_PACK_BYTES && dl.startsWith("https://", ignoreCase = true)) {
                                jsonAssetUrl = dl
                                break
                            }
                        }
                    }
                    GitHubReleaseInfo(
                        repoSlug = slug,
                        latestVersion = remoteVer,
                        currentVersion = localVer,
                        updateAvailable = updateAvailable,
                        releaseName = relJson.optString("name").ifBlank { rawTag },
                        releaseNotes = relJson.optString("body").trim().take(600),
                        releaseUrl = relJson.optString("html_url").ifBlank { "https://github.com/$owner/$repo/releases" },
                        packAssetUrl = jsonAssetUrl,
                    )
                }

                var stagedPackInfo: OtaPackInfo? = null
                if (info.updateAvailable && info.packAssetUrl != null) {
                    _state.value = _state.value.copy(progress = 0.65f, statusNote = "Staging small JSON pack v${info.latestVersion}…")
                    val assetReq = Request.Builder()
                        .url(info.packAssetUrl)
                        .header("Accept", "application/json")
                        .header("User-Agent", "Stardive-Android/${BuildConfig.VERSION_NAME}")
                        .get()
                        .build()
                    httpClient.newCall(assetReq).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string()
                            if (body != null && body.toByteArray().size <= MAX_PACK_BYTES) {
                                val packJson = JSONObject(body)
                                if (validatePackSafetyAndIntegrity(packJson).isSuccess) {
                                    File(packDir(ctx), "staged_pack.json").writeText(body)
                                    stagedPackInfo = parsePackInfo(packJson, body.toByteArray().size.toLong())
                                }
                            }
                        }
                    }
                }

                val summary = when {
                    stagedPackInfo != null -> "Update v${info.latestVersion} staged from GitHub · Tap Apply Update!"
                    info.updateAvailable -> "New GitHub release v${info.latestVersion} available (current v${info.currentVersion})."
                    else -> "Up to date on v${info.currentVersion} (GitHub: v${info.latestVersion})."
                }
                _state.value = _state.value.copy(
                    isChecking = false,
                    progress = 1f,
                    latestRelease = info,
                    availablePack = stagedPackInfo,
                    statusNote = summary,
                    errorMessage = null,
                )
                info
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    isChecking = false,
                    progress = 0f,
                    errorMessage = "GitHub check failed: ${err.localizedMessage ?: "Network error"}",
                )
            }
        }
    }

    private fun fetchGitHubJsonObject(url: String): JSONObject? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Stardive-Android/${BuildConfig.VERSION_NAME}")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            if (body.toByteArray().size > MAX_PACK_BYTES) return null
            JSONObject(body)
        }
    }.getOrNull()

    private fun fetchGitHubJsonArrayFirst(url: String): JSONObject? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Stardive-Android/${BuildConfig.VERSION_NAME}")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            if (body.toByteArray().size > MAX_PACK_BYTES) return null
            org.json.JSONArray(body).optJSONObject(0)
        }
    }.getOrNull()


    suspend fun applyAvailableUpdate(context: Context): Result<OtaPackInfo> {
        val ctx = context.applicationContext
        val staged = File(packDir(ctx), "staged_pack.json")
        if (!staged.isFile) {
            return Result.failure(IllegalStateException("No staged update pack available."))
        }
        return importAndApplyRawJson(ctx, staged.readText())
    }

    suspend fun importAndApplyRawJson(context: Context, rawJson: String): Result<OtaPackInfo> {
        val ctx = context.applicationContext
        ensureLoaded(ctx)
        _state.value = _state.value.copy(isApplying = true, progress = 0.3f, errorMessage = null)
        return withContext(Dispatchers.IO) {
            runCatching {
                val bytes = rawJson.toByteArray(Charsets.UTF_8)
                require(bytes.size <= MAX_PACK_BYTES) { "Pack exceeds 2 MB limit." }
                val json = JSONObject(rawJson)
                val check = validatePackSafetyAndIntegrity(json)
                if (check.isFailure) throw check.exceptionOrNull()!!

                _state.value = _state.value.copy(progress = 0.65f)
                val dir = packDir(ctx)
                val activeFile = File(dir, ACTIVE_PACK_FILE)
                val prevFile = File(dir, PREVIOUS_PACK_FILE)
                if (activeFile.isFile) {
                    activeFile.copyTo(prevFile, overwrite = true)
                }
                val tmp = File(dir, ".tmp_pack.json")
                tmp.writeText(json.toString())
                if (!tmp.renameTo(activeFile)) {
                    activeFile.writeText(json.toString())
                    tmp.delete()
                }

                // Apply data-only payloads into Stardive stores immediately
                val payload = json.optJSONObject("payload") ?: JSONObject()
                payload.optJSONObject("game_starter_weights")?.let { weights ->
                    GameProfileStore.saveStarterWeightsPack(ctx, weights)
                }
                File(dir, OVERRIDES_FILE).writeText(payload.toString())

                val info = parsePackInfo(json, bytes.size.toLong()).copy(appliedAtMs = System.currentTimeMillis())
                _state.value = _state.value.copy(
                    installedPack = info,
                    availablePack = null,
                    canRollback = true,
                    isApplying = false,
                    progress = 1f,
                    statusNote = "Applied pack v${info.version} (${info.title}) cleanly!",
                    errorMessage = null,
                )
                info
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    isApplying = false,
                    progress = 0f,
                    errorMessage = err.localizedMessage ?: "Invalid update pack.",
                )
            }
        }
    }

    /** Generates & applies a local verified patch pack so users can test OTA config patching offline too. */
    suspend fun buildAndApplySampleFeaturePack(context: Context): Result<OtaPackInfo> {
        val payload = JSONObject()
            .put(
                "game_starter_weights",
                JSONObject().put("action_bias", org.json.JSONArray(listOf(0.0, 0.25, 0.05, 0.05, 0.05, 0.05, 0.30, 0.10, 0.10))),
            )
            .put("call_translate_hint", "Prefer fast turn switch with echo cancellation")
            .put("pack_note", "Optimized game RL starter biases & call-turn tuning")
        val digest = computeSha256Hex(payload.toString())
        val currentVer = _state.value.installedPack?.version ?: BuildConfig.VERSION_NAME
        val nextPatch = (currentVer.split(".").lastOrNull()?.toIntOrNull() ?: 0) + 1
        val nextVer = "1.0.$nextPatch"
        val pack = JSONObject()
            .put("version", nextVer)
            .put("title", "Game Weights & Call Tuning")
            .put("changelog", "Updates neural game starter weights and call translate speaker tuning.")
            .put("sha256", digest)
            .put("payload", payload)
        return importAndApplyRawJson(context, pack.toString())
    }

    fun rollback(context: Context): Boolean {
        val ctx = context.applicationContext
        val dir = packDir(ctx)
        val activeFile = File(dir, ACTIVE_PACK_FILE)
        val prevFile = File(dir, PREVIOUS_PACK_FILE)
        val overridesFile = File(dir, OVERRIDES_FILE)

        return if (prevFile.isFile) {
            val prevText = prevFile.readText()
            prevFile.copyTo(activeFile, overwrite = true)
            prevFile.delete()
            val json = runCatching { JSONObject(prevText) }.getOrNull()
            val info = json?.let { parsePackInfo(it, activeFile.length()) }
            json?.optJSONObject("payload")?.let { payload ->
                overridesFile.writeText(payload.toString())
            }
            _state.value = _state.value.copy(
                installedPack = info,
                canRollback = info != null,
                statusNote = "Rolled back to v${info?.version ?: BuildConfig.VERSION_NAME}.",
                errorMessage = null,
            )
            true
        } else {
            runCatching { activeFile.delete() }
            runCatching { overridesFile.delete() }
            runCatching { GameProfileStore.starterWeightsFile(ctx).delete() }
            _state.value = _state.value.copy(
                installedPack = null,
                canRollback = false,
                statusNote = "Restored factory baseline v${BuildConfig.VERSION_NAME}.",
                errorMessage = null,
            )
            true
        }
    }

    fun validatePackSafetyAndIntegrity(packJson: JSONObject): Result<Unit> {
        val rawStr = packJson.toString()
        if (FORBIDDEN_CODE_PATTERN.containsMatchIn(rawStr)) {
            return Result.failure(SecurityException("Blocked: dynamic executable binaries (.dex/.jar/.so) are prohibited."))
        }
        val payload = packJson.optJSONObject("payload")
            ?: return Result.failure(IllegalArgumentException("Missing payload object."))
        if (payload.has("dex") || payload.has("bytecode") || payload.has("native_lib")) {
            return Result.failure(SecurityException("Blocked: executable code fields are prohibited."))
        }
        val version = packJson.optString("version").trim()
        if (version.isEmpty()) {
            return Result.failure(IllegalArgumentException("Missing version string."))
        }
        val expectedSha = packJson.optString("sha256").trim().lowercase()
        if (expectedSha.length != 64) {
            return Result.failure(IllegalArgumentException("Missing or invalid SHA-256 digest."))
        }
        val actualSha = computeSha256Hex(payload.toString())
        if (actualSha != expectedSha) {
            return Result.failure(SecurityException("SHA-256 checksum mismatch."))
        }
        return Result.success(Unit)
    }

    fun computeSha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        val len = maxOf(pa.size, pb.size)
        for (i in 0 until len) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun parsePackInfo(json: JSONObject, sizeBytes: Long): OtaPackInfo = OtaPackInfo(
        version = json.optString("version", "1.0.0"),
        title = json.optString("title", "Data Pack"),
        changelog = json.optString("changelog", "Data & model weights update"),
        sha256 = json.optString("sha256", ""),
        sizeBytes = sizeBytes,
        appliedAtMs = json.optLong("appliedAtMs", System.currentTimeMillis()),
    )
}

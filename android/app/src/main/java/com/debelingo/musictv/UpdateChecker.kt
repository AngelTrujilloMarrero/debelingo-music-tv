package com.debelingo.musictv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Auto-actualización al estilo PerenkeGain (`GitHubReleaseClient` /
 * `UpdateChecker`), adaptada a Android.
 *
 * Consulta la **GitHub Releases API** (`/repos/{ownerRepo}/releases/latest`),
 * compara la versión del tag (`vX.Y.Z`) con [BuildConfig.VERSION_NAME] y busca
 * el asset `.apk`. **No se puede instalar silenciosamente** en Android: la
 * instalación requiere `REQUEST_INSTALL_PACKAGES` + confirmación del usuario
 * (ver [UpdateManager]).
 */
object UpdateChecker {
    const val OWNER_REPO = "AngelTrujilloMarrero/debelingo-music-tv"
    private const val API_BASE = "https://api.github.com"
    private const val TIMEOUT_MS = 8000L

    data class UpdateAsset(
        val name: String,
        val downloadUrl: String,
        val sizeBytes: Long,
    )

    data class UpdateInfo(
        val checked: Boolean = false,
        val available: Boolean = false,
        val currentVersion: String,
        val latestVersion: String? = null,
        val releaseName: String? = null,
        val releaseNotes: String? = null,
        val releaseUrl: String? = null,
        val apkAsset: UpdateAsset? = null,
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    suspend fun fetchLatest(
        currentVersion: String = BuildConfig.VERSION_NAME,
        ownerRepo: String = OWNER_REPO,
    ): UpdateInfo = withContext(Dispatchers.IO) {
        val current = normaliseVersion(currentVersion)
        val empty = UpdateInfo(checked = false, available = false, currentVersion = current)
        runCatching {
            val request = Request.Builder()
                .url("$API_BASE/repos/$ownerRepo/releases/latest")
                .header("User-Agent", "DeBelingoMusicTv-Updater/$currentVersion")
                .header("Accept", "application/vnd.github+json")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching empty
                val json = JSONObject(response.body?.string().orEmpty())
                val latest = normaliseVersion(json.optString("tag_name"))
                val apkAsset = findApkAsset(json)
                UpdateInfo(
                    checked = true,
                    available = latest.isNotEmpty() && isNewerVersion(latest, current),
                    currentVersion = current,
                    latestVersion = latest.ifEmpty { null },
                    releaseName = json.optString("name").ifBlank { null },
                    releaseNotes = json.optString("body").ifBlank { null },
                    releaseUrl = json.optString("html_url").ifBlank { null },
                    apkAsset = apkAsset,
                )
            }
        }.getOrDefault(empty)
    }

    private fun findApkAsset(json: JSONObject): UpdateAsset? {
        val assets = json.optJSONArray("assets") ?: return null
        var fallback: UpdateAsset? = null
        for (i in 0 until assets.length()) {
            val item = assets.optJSONObject(i) ?: continue
            val name = item.optString("name")
            val rawUrl = item.optString("browser_download_url")
            if (rawUrl.isBlank()) continue
            val asset = UpdateAsset(name = name, downloadUrl = rawUrl, sizeBytes = item.optLong("size", 0L))
            if (name.endsWith(".apk", ignoreCase = true)) {
                // Preferir el APK de esta app si hay varios.
                if (name.contains("musictv", ignoreCase = true) || name.contains("debelingo", ignoreCase = true)) {
                    return asset
                }
                if (fallback == null) fallback = asset
            }
        }
        return fallback
    }

    /** `v0.1.1`, `0.1.1`, `V1.2` → `1.2.0`. */
    fun normaliseVersion(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim()
            .removePrefix("v").removePrefix("V")
            .substringBefore('-').substringBefore('+').substringBefore(' ')
            .trim()
    }

    /** Compara semver numérico `major.minor.patch`. `isNewerVersion("1.2.0","1.1.9")==true`. */
    fun isNewerVersion(latest: String?, current: String?): Boolean {
        val a = parts(normaliseVersion(latest))
        val b = parts(normaliseVersion(current))
        val n = maxOf(a.size, b.size)
        for (i in 0 until n) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parts(v: String): List<Int> =
        v.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
}

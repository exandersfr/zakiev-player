package fr.zakiev.player.data

import fr.zakiev.player.BuildConfig
import fr.zakiev.player.util.NetBounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class AppUpdateInfo(
    val currentVersion: String,
    val latestVersion: String?,
    val hasUpdate: Boolean,
    val releasePageUrl: String,
    val releaseNotes: String?,
    val error: String? = null,
)

object SemverComparator {
    fun parse(raw: String): Triple<Int, Int, Int>? {
        val cleaned = raw.trim().trimStart('v', 'V').substringBefore('-')
        if (cleaned.isBlank()) return null
        val parts = cleaned.split('.')
        val major = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
        if (major < 0 || minor < 0 || patch < 0) return null
        return Triple(major, minor, patch)
    }

    fun isNewer(latest: String, current: String): Boolean {
        val l = parse(latest) ?: return false
        val c = parse(current) ?: return false
        return when {
            l.first != c.first -> l.first > c.first
            l.second != c.second -> l.second > c.second
            else -> l.third > c.third
        }
    }
}

/**
 * Lightweight GitHub Releases update checker (check-only):
 * - Locked to compile-time official repository (zero token required)
 * - Never downloads or installs APKs inside the app (no REQUEST_INSTALL_PACKAGES permission)
 * - Offers a validated HTTPS link to GitHub Releases so the user updates via their browser
 */
class GitHubUpdateChecker {

    fun getOfficialRepo(): String = BuildConfig.GITHUB_REPO.trim().ifBlank { DEFAULT_OFFICIAL_REPO }

    fun getReleasesPageUrl(): String = "https://github.com/${getOfficialRepo()}/releases/latest"

    suspend fun checkForUpdate(): AppUpdateInfo = withContext(Dispatchers.IO) {
        val repo = getOfficialRepo()
        val fallbackUrl = getReleasesPageUrl()
        if (!NetBounds.isValidGitHubRepoSlug(repo)) {
            return@withContext AppUpdateInfo(
                currentVersion = BuildConfig.VERSION_NAME,
                latestVersion = null,
                hasUpdate = false,
                releasePageUrl = fallbackUrl,
                releaseNotes = null,
                error = "Dépôt GitHub officiel invalide.",
            )
        }

        try {
            val url = URL("https://api.github.com/repos/$repo/releases/latest")
            val conn = (url.openConnection() as HttpsURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "ZakievPlayerAndroid/${BuildConfig.VERSION_NAME}")
            }
            try {
                if (conn.responseCode == 404) {
                    return@withContext AppUpdateInfo(
                        currentVersion = BuildConfig.VERSION_NAME,
                        latestVersion = null,
                        hasUpdate = false,
                        releasePageUrl = fallbackUrl,
                        releaseNotes = null,
                        error = null,
                    )
                }
                if (conn.responseCode !in 200..299) {
                    return@withContext AppUpdateInfo(
                        currentVersion = BuildConfig.VERSION_NAME,
                        latestVersion = null,
                        hasUpdate = false,
                        releasePageUrl = fallbackUrl,
                        releaseNotes = null,
                        error = "GitHub a répondu HTTP ${conn.responseCode}.",
                    )
                }
                val body = conn.inputStream.use { NetBounds.readTextBounded(it, MAX_API_JSON_BYTES) }
                val json = JSONObject(body)
                val tag = json.optString("tag_name").trim()
                val htmlUrl = json.optString("html_url").takeIf { NetBounds.isAllowedGitHubDownloadUrl(it) }
                val notes = json.optString("body").takeIf { it.isNotBlank() }
                val hasUpdate = SemverComparator.isNewer(tag, BuildConfig.VERSION_NAME)

                AppUpdateInfo(
                    currentVersion = BuildConfig.VERSION_NAME,
                    latestVersion = tag.ifBlank { null },
                    hasUpdate = hasUpdate,
                    releasePageUrl = htmlUrl ?: fallbackUrl,
                    releaseNotes = notes,
                )
            } finally {
                conn.disconnect()
            }
        } catch (_: Throwable) {
            AppUpdateInfo(
                currentVersion = BuildConfig.VERSION_NAME,
                latestVersion = null,
                hasUpdate = false,
                releasePageUrl = fallbackUrl,
                releaseNotes = null,
                error = "Impossible de vérifier les mises à jour sur GitHub.",
            )
        }
    }

    companion object {
        private const val DEFAULT_OFFICIAL_REPO = "exandersfr/zakiev-player"
        private const val MAX_API_JSON_BYTES = 1L * 1024L * 1024L
    }
}

package fr.zakiev.player.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import fr.zakiev.player.BuildConfig
import fr.zakiev.player.util.NetBounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

data class AppUpdateInfo(
    val currentVersion: String,
    val latestVersion: String?,
    val hasUpdate: Boolean,
    val apkAssetName: String?,
    val apkDownloadUrl: String?,
    val checksumsUrl: String?,
    val releasePageUrl: String?,
    val releaseNotes: String?,
    val error: String? = null,
)

sealed class UpdateDownloadResult {
    data class Ready(val apkFile: File) : UpdateDownloadResult()
    data class Failed(val reason: String) : UpdateDownloadResult()
}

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
 * Hardened GitHub Releases auto-updater:
 * - Locked to compile-time official repository (zero token required)
 * - Manual HTTPS redirect validation against strict GitHub host allowlist
 * - Mandatory SHA256SUMS.txt cryptographic integrity check
 * - Mandatory APK packageName, versionCode anti-downgrade, and signing certificate fingerprint check
 */
class GitHubUpdateChecker(private val context: Context) {

    fun getOfficialRepo(): String = BuildConfig.GITHUB_REPO.trim().ifBlank { DEFAULT_OFFICIAL_REPO }

    fun getReleasesPageUrl(): String = "https://github.com/${getOfficialRepo()}/releases/latest"

    suspend fun checkForUpdate(): AppUpdateInfo = withContext(Dispatchers.IO) {
        val repo = getOfficialRepo()
        if (!NetBounds.isValidGitHubRepoSlug(repo)) {
            return@withContext AppUpdateInfo(
                currentVersion = BuildConfig.VERSION_NAME,
                latestVersion = null,
                hasUpdate = false,
                apkAssetName = null,
                apkDownloadUrl = null,
                checksumsUrl = null,
                releasePageUrl = null,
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
                        apkAssetName = null,
                        apkDownloadUrl = null,
                        checksumsUrl = null,
                        releasePageUrl = getReleasesPageUrl(),
                        releaseNotes = null,
                        error = null,
                    )
                }
                if (conn.responseCode !in 200..299) {
                    return@withContext AppUpdateInfo(
                        currentVersion = BuildConfig.VERSION_NAME,
                        latestVersion = null,
                        hasUpdate = false,
                        apkAssetName = null,
                        apkDownloadUrl = null,
                        checksumsUrl = null,
                        releasePageUrl = getReleasesPageUrl(),
                        releaseNotes = null,
                        error = "GitHub a répondu HTTP ${conn.responseCode}.",
                    )
                }
                val body = conn.inputStream.use { NetBounds.readTextBounded(it, MAX_API_JSON_BYTES) }
                val json = JSONObject(body)
                val tag = json.optString("tag_name").trim()
                val htmlUrl = json.optString("html_url").takeIf { NetBounds.isAllowedGitHubDownloadUrl(it) }
                val notes = json.optString("body").takeIf { it.isNotBlank() }
                val bestApk = pickBestApkAsset(json)
                val checksumsUrl = findChecksumsAssetUrl(json)
                val hasUpdate = SemverComparator.isNewer(tag, BuildConfig.VERSION_NAME)

                AppUpdateInfo(
                    currentVersion = BuildConfig.VERSION_NAME,
                    latestVersion = tag.ifBlank { null },
                    hasUpdate = hasUpdate,
                    apkAssetName = bestApk?.first,
                    apkDownloadUrl = bestApk?.second,
                    checksumsUrl = checksumsUrl,
                    releasePageUrl = htmlUrl ?: getReleasesPageUrl(),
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
                apkAssetName = null,
                apkDownloadUrl = null,
                checksumsUrl = null,
                releasePageUrl = getReleasesPageUrl(),
                releaseNotes = null,
                error = "Impossible de vérifier les mises à jour sur GitHub.",
            )
        }
    }

    private fun pickBestApkAsset(releaseJson: JSONObject): Pair<String, String>? {
        val assets = releaseJson.optJSONArray("assets") ?: return null
        val preferredAbi = Build.SUPPORTED_ABIS.firstOrNull()?.lowercase(Locale.ROOT).orEmpty()
        val apks = buildList {
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val name = a.optString("name").trim()
                val lower = name.lowercase(Locale.ROOT)
                val downloadUrl = a.optString("browser_download_url").trim()
                if (lower.endsWith(".apk") && NetBounds.isAllowedGitHubDownloadUrl(downloadUrl)) {
                    add(name to downloadUrl)
                }
            }
        }
        if (apks.isEmpty()) return null
        if (preferredAbi.isNotBlank()) {
            apks.firstOrNull { it.first.lowercase(Locale.ROOT).contains(preferredAbi) }?.let { return it }
        }
        apks.firstOrNull { it.first.lowercase(Locale.ROOT).contains("universal") }?.let { return it }
        return apks.first()
    }

    private fun findChecksumsAssetUrl(releaseJson: JSONObject): String? {
        val assets = releaseJson.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name").trim().lowercase(Locale.ROOT)
            val downloadUrl = a.optString("browser_download_url").trim()
            if ((name == "sha256sums.txt" || name == "checksums.txt") &&
                NetBounds.isAllowedGitHubDownloadUrl(downloadUrl)
            ) {
                return downloadUrl
            }
        }
        return null
    }

    suspend fun downloadAndVerifyApk(
        info: AppUpdateInfo,
        onProgress: (Float) -> Unit,
    ): UpdateDownloadResult = withContext(Dispatchers.IO) {
        val downloadUrl = info.apkDownloadUrl
            ?: return@withContext UpdateDownloadResult.Failed("Lien de téléchargement APK introuvable.")
        val assetName = info.apkAssetName
            ?: return@withContext UpdateDownloadResult.Failed("Nom du fichier APK manquant.")
        val checksumsUrl = info.checksumsUrl
            ?: return@withContext UpdateDownloadResult.Failed("Fichier SHA256SUMS.txt absent de la release GitHub.")

        if (!NetBounds.isAllowedGitHubDownloadUrl(downloadUrl) || !NetBounds.isAllowedGitHubDownloadUrl(checksumsUrl)) {
            return@withContext UpdateDownloadResult.Failed("URL de téléchargement GitHub non autorisée.")
        }

        // 1. Fetch and parse SHA256SUMS.txt over validated HTTPS GitHub redirects
        val expectedHash = runCatching {
            val sumsText = openValidatedGitHubConnection(checksumsUrl) { conn ->
                conn.inputStream.use { NetBounds.readTextBounded(it, MAX_CHECKSUMS_BYTES) }
            } ?: return@runCatching null
            NetBounds.parseSha256Sums(sumsText)[assetName.lowercase(Locale.ROOT)]
        }.getOrNull() ?: return@withContext UpdateDownloadResult.Failed(
            "Empreinte SHA-256 introuvable pour $assetName."
        )

        // 2. Download APK to isolated temp file with strict byte cap
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val tmpFile = File(updatesDir, "zakiev-update-${System.currentTimeMillis()}.apk.tmp")
        val finalFile = File(updatesDir, "zakiev-update.apk")

        try {
            val downloadedOk = openValidatedGitHubConnection(downloadUrl) { conn ->
                val contentLen = conn.contentLengthLong
                if (contentLen > MAX_APK_BYTES) {
                    throw IllegalStateException("APK dépasse la limite autorisée.")
                }
                conn.inputStream.use { input ->
                    tmpFile.outputStream().use { output ->
                        NetBounds.copyToBounded(input, output, MAX_APK_BYTES) { copied ->
                            if (contentLen > 0L) {
                                onProgress((copied.toFloat() / contentLen.toFloat()).coerceIn(0f, 0.96f))
                            }
                        }
                    }
                }
                true
            } ?: false

            if (!downloadedOk || !tmpFile.exists()) {
                tmpFile.delete()
                return@withContext UpdateDownloadResult.Failed("Échec du téléchargement de la mise à jour.")
            }

            // 3. Verify SHA-256 digest
            val actualHash = NetBounds.sha256Hex(tmpFile)
            if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                tmpFile.delete()
                return@withContext UpdateDownloadResult.Failed("Vérification SHA-256 échouée : fichier rejeté.")
            }

            // 4. Verify Android packageName, versionCode anti-downgrade & exact signing certificate match
            val certError = verifyApkPackageAndSignature(tmpFile)
            if (certError != null) {
                tmpFile.delete()
                return@withContext UpdateDownloadResult.Failed(certError)
            }

            // 5. Clean old APKs and atomically publish verified APK
            updatesDir.listFiles()?.forEach { existing ->
                if (existing != tmpFile) existing.delete()
            }
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.copyTo(finalFile, overwrite = true)
                tmpFile.delete()
            }
            onProgress(1f)
            UpdateDownloadResult.Ready(finalFile)
        } catch (_: Throwable) {
            tmpFile.delete()
            UpdateDownloadResult.Failed("Erreur pendant le téléchargement sécurisé de la mise à jour.")
        }
    }

    private fun <T> openValidatedGitHubConnection(
        initialUrl: String,
        block: (HttpsURLConnection) -> T,
    ): T? {
        var currentUrl = initialUrl
        for (hop in 0..MAX_REDIRECT_HOPS) {
            if (!NetBounds.isAllowedGitHubDownloadUrl(currentUrl)) return null
            val conn = (URL(currentUrl).openConnection() as HttpsURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "ZakievPlayerAndroid/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")?.trim()
                conn.disconnect()
                if (location.isNullOrBlank()) return null
                val resolved = runCatching { URI(currentUrl).resolve(location).toString() }.getOrNull() ?: return null
                currentUrl = resolved
                continue
            }
            try {
                if (code !in 200..299) return null
                return block(conn)
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun verifyApkPackageAndSignature(apkFile: File): String? {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: return "Archive APK invalide ou corrompue."

        if (archiveInfo.packageName != context.packageName) {
            return "L'APK téléchargé ne correspond pas à Zakiev Player."
        }

        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            archiveInfo.versionCode.toLong()
        }
        val installedInfo = pm.getPackageInfo(context.packageName, flags)
        val installedVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            installedInfo.longVersionCode
        } else {
            installedInfo.versionCode.toLong()
        }

        if (archiveVersionCode <= installedVersionCode) {
            return "Mise à jour refusée : version inférieure ou identique."
        }

        val installedCerts = extractSignerDigests(installedInfo)
        val archiveCerts = extractSignerDigests(archiveInfo)
        if (installedCerts.isEmpty() || archiveCerts.isEmpty() || installedCerts != archiveCerts) {
            return "Signature cryptographique APK non reconnue : installation bloquée."
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun extractSignerDigests(info: android.content.pm.PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
        } else {
            info.signatures
        } ?: return emptySet()
        return sigs.map { NetBounds.sha256Hex(it.toByteArray()) }.toSet()
    }

    fun launchApkInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    companion object {
        private const val DEFAULT_OFFICIAL_REPO = "exandersfr/zakiev-player"
        private const val MAX_REDIRECT_HOPS = 5
        private const val MAX_API_JSON_BYTES = 1L * 1024L * 1024L
        private const val MAX_CHECKSUMS_BYTES = 64L * 1024L
        private const val MAX_APK_BYTES = 200L * 1024L * 1024L
    }
}

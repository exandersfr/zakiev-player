package fr.zakiev.player.player

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import java.io.File
import java.util.Locale

/**
 * Strictly filtered public entry point for "Open with Zakiev Player" from file managers.
 * Ignores all untrusted extras, blocks HTTP/HTTPS SSRF, blocks access to the app's own private
 * storage / FileProvider, and forwards only sanitized local media URIs to internal PlayerActivity.
 */
class ExternalPlayerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val incoming = intent
            if (incoming?.action == Intent.ACTION_VIEW) {
                val uri = incoming.data
                if (uri != null && isAllowedExternalUri(incoming, uri)) {
                    val forward = PlayerActivity.createSanitizedExternalIntent(this, uri).apply {
                        if (uri.scheme.equals("content", ignoreCase = true)) {
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            clipData = ClipData.newRawUri("video", uri)
                        }
                    }
                    startActivity(forward)
                }
            }
        } finally {
            finish()
        }
    }

    private fun isAllowedExternalUri(incoming: Intent, uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        return when (scheme) {
            "content" -> {
                val authority = uri.authority?.lowercase(Locale.ROOT).orEmpty()
                if (authority.isBlank()) return false
                // Never allow external callers to read our own FileProvider or internal providers
                val lowerPkg = packageName.lowercase(Locale.ROOT)
                if (authority == "$lowerPkg.fileprovider") return false
                if (authority.startsWith(lowerPkg)) return false
                // Require explicit temporary read grant from the caller (prevents confused-deputy MediaStore abuse)
                val hasGrant = (incoming.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
                if (!hasGrant) return false
                true
            }
            "file" -> {
                val rawPath = uri.path ?: return false
                if (rawPath.isBlank() || rawPath.contains('\u0000')) return false
                !isInsidePrivateAppStorage(rawPath)
            }
            else -> false
        }
    }

    private fun isInsidePrivateAppStorage(rawPath: String): Boolean {
        val canonical = runCatching { File(rawPath).canonicalPath }.getOrNull() ?: return true
        val blockedDirs = buildList {
            applicationInfo?.dataDir?.let { add(it) }
            filesDir?.let { add(it.path) }
            cacheDir?.let { add(it.path) }
            codeCacheDir?.let { add(it.path) }
            noBackupFilesDir?.let { add(it.path) }
        }.mapNotNull { runCatching { File(it).canonicalPath }.getOrNull() }

        return blockedDirs.any { dir ->
            canonical == dir || canonical.startsWith("$dir${File.separator}")
        }
    }
}

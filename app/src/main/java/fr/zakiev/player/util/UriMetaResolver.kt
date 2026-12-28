package fr.zakiev.player.util

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import fr.zakiev.player.R
import java.io.File

data class ResolvedMediaMeta(
    val uri: Uri,
    val title: String,
    val filePath: String?,
    val mediaKey: String,
)

object UriMetaResolver {
    fun resolve(
        context: Context,
        uri: Uri,
        explicitTitle: String? = null,
        explicitPath: String? = null,
        allowContentDataPath: Boolean = true,
    ): ResolvedMediaMeta {
        val resolvedPath = explicitPath?.takeIf { it.isNotBlank() }
            ?: if (allowContentDataPath || uri.scheme == "file") resolveFilePath(context, uri) else null
        val rawName = (explicitTitle?.takeIf { it.isNotBlank() }
            ?: queryDisplayName(context, uri)
            ?: resolvedPath?.let { File(it).name }
            ?: uri.lastPathSegment
            ?: context.getString(R.string.local_video_fallback))
            .take(200)
        val cleanTitle = stripExtension(rawName).take(200)
        val key = resolvedPath?.takeIf { it.isNotBlank() }
            ?: NetBounds.stripQueryAndFragmentIfHttp(uri.toString())
        return ResolvedMediaMeta(
            uri = uri,
            title = cleanTitle,
            filePath = resolvedPath,
            mediaKey = key,
        )
    }

    fun stripExtension(name: String): String {
        val trimmed = name.substringAfterLast('/').substringAfterLast('\\')
        val dotIndex = trimmed.lastIndexOf('.')
        return if (dotIndex > 0 && trimmed.length - dotIndex <= 6) {
            trimmed.substring(0, dotIndex)
        } else {
            trimmed
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).name }
        }
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun resolveFilePath(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.path
        }
        // Only trust _data from Android's system MediaStore provider (blocks third-party ContentProvider _data spoofing)
        if (uri.scheme != "content" || !uri.authority.equals(MediaStore.AUTHORITY, ignoreCase = true)) {
            return null
        }
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }
}

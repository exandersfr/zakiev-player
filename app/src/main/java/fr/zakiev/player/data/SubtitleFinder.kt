package fr.zakiev.player.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import fr.zakiev.player.util.NetBounds
import java.io.File
import java.util.Locale

data class DiscoveredSubtitle(
    val file: File,
    val displayName: String,
    val score: Int,
)

object SubtitleFinder {
    val SUPPORTED_EXTENSIONS = setOf("srt", "ass", "ssa", "vtt", "sub")

    private val FRENCH_TAGS = setOf("fr", "fre", "fra", "vf", "french", "francais", "français")
    private const val MAX_SUBTITLE_FILE_BYTES = 10L * 1024L * 1024L
    private const val MAX_CACHED_SUBTITLE_FILES = 30

    /**
     * Pure-Kotlin matcher that scores and orders candidate subtitle filenames belonging to a video.
     */
    fun matchCandidateNames(videoFileName: String, candidateFileNames: List<String>): List<Pair<String, Int>> {
        val videoStem = videoFileName.substringBeforeLast('.', videoFileName).lowercase(Locale.ROOT)
        if (videoStem.isBlank()) return emptyList()

        return candidateFileNames.mapNotNull { candidate ->
            val ext = candidate.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (ext !in SUPPORTED_EXTENSIONS) return@mapNotNull null
            val subStem = candidate.substringBeforeLast('.', "").lowercase(Locale.ROOT)
            val score = scoreMatch(videoStem, subStem, ext)
            if (score > 0) candidate to score else null
        }.sortedByDescending { it.second }
    }

    private fun scoreMatch(videoStem: String, subStem: String, ext: String): Int {
        val formatBonus = when (ext) {
            "ass", "ssa" -> 5
            "srt" -> 4
            "vtt" -> 3
            else -> 1
        }
        if (subStem == videoStem) {
            return 100 + formatBonus
        }
        if (subStem.startsWith(videoStem)) {
            val remainder = subStem.removePrefix(videoStem)
            val sep = remainder.firstOrNull()
            if (sep == '.' || sep == '_' || sep == '-' || sep == ' ') {
                val tokens = remainder.substring(1)
                    .split('.', '_', '-', ' ', '(', ')', '[', ']')
                    .filter { it.isNotBlank() }
                val hasFrench = tokens.any { it in FRENCH_TAGS }
                return (if (hasFrench) 90 else 75) + formatBonus
            }
        }
        return 0
    }

    /**
     * Scans the video's parent directory (plus optional Subs/Subtitles folder) for external subtitles.
     */
    fun findSiblingSubtitles(videoFilePath: String?): List<DiscoveredSubtitle> {
        if (videoFilePath.isNullOrBlank()) return emptyList()
        val videoFile = File(videoFilePath)
        val parentDir = videoFile.parentFile ?: return emptyList()
        if (!parentDir.exists() || !parentDir.isDirectory) return emptyList()

        val videoName = videoFile.name
        val candidateFiles = mutableListOf<File>()

        parentDir.listFiles()?.forEach { child ->
            if (child.isFile && child.canRead() && child.length() <= MAX_SUBTITLE_FILE_BYTES) {
                candidateFiles += child
            }
        }

        listOf("Subs", "subs", "Subtitles", "subtitles").forEach { subDirName ->
            val subDir = File(parentDir, subDirName)
            if (subDir.exists() && subDir.isDirectory) {
                subDir.listFiles()?.forEach { child ->
                    if (child.isFile && child.canRead() && child.length() <= MAX_SUBTITLE_FILE_BYTES) {
                        candidateFiles += child
                    }
                }
            }
        }

        if (candidateFiles.isEmpty()) return emptyList()

        val byName = candidateFiles.associateBy { it.name }
        val ranked = matchCandidateNames(videoName, byName.keys.toList())
        return ranked.mapNotNull { (name, score) ->
            val file = byName[name] ?: return@mapNotNull null
            DiscoveredSubtitle(
                file = file,
                displayName = file.name,
                score = score,
            )
        }
    }

    /**
     * Copies a SAF content:// subtitle URI to app cache with hash suffix and strict 10 MiB cap.
     */
    fun copySubtitleUriToCache(context: Context, uri: Uri): File? {
        return runCatching {
            val rawName = queryDisplayName(context, uri) ?: "subtitle_${System.currentTimeMillis()}.srt"
            val ext = rawName.substringAfterLast('.', "srt").lowercase(Locale.ROOT)
                .takeIf { it in SUPPORTED_EXTENSIONS } ?: "srt"
            val safeBase = rawName.substringBeforeLast('.', rawName)
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .take(60)
                .ifBlank { "subtitle" }
            val hash = NetBounds.sha256Hex(uri.toString().toByteArray(Charsets.UTF_8)).take(10)
            val subDir = File(context.cacheDir, "subtitles").apply { mkdirs() }
            pruneSubtitleCache(subDir)
            val tmpFile = File(subDir, "${safeBase}_${hash}.$ext.tmp")
            val outFile = File(subDir, "${safeBase}_${hash}.$ext")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tmpFile.outputStream().use { output ->
                        NetBounds.copyToBounded(input, output, MAX_SUBTITLE_FILE_BYTES)
                    }
                } ?: return null
                if (!tmpFile.renameTo(outFile)) {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }
                outFile
            } finally {
                if (tmpFile.exists()) tmpFile.delete()
            }
        }.getOrNull()
    }

    fun pruneSubtitleCache(subDir: File) {
        runCatching {
            val files = subDir.listFiles()?.filter { it.isFile } ?: return
            if (files.size <= MAX_CACHED_SUBTITLE_FILES) return
            files.sortedBy { it.lastModified() }
                .take(files.size - MAX_CACHED_SUBTITLE_FILES)
                .forEach { it.delete() }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") return uri.path?.let { File(it).name }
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
}

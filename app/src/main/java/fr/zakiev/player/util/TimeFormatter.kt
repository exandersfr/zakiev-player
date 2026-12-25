package fr.zakiev.player.util

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object TimeFormatter {
    fun formatDuration(ms: Long): String {
        val safeMs = ms.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatDelta(deltaMs: Long): String {
        val sign = if (deltaMs >= 0L) "+" else "-"
        val absMs = if (deltaMs == Long.MIN_VALUE) Long.MAX_VALUE else abs(deltaMs)
        return "$sign${formatDuration(absMs)}"
    }

    fun formatFileSize(bytes: Long): String {
        val lang = AppLanguageManager.effectiveFormatLanguageCode()
        val isFr = lang == "fr"
        if (bytes <= 0L) return if (isFr) "0 Mo" else "0 MB"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        val locale = when (lang) {
            "fr" -> Locale.FRANCE
            "de" -> Locale.GERMANY
            "it" -> Locale.ITALY
            "es" -> Locale.forLanguageTag("es-ES")
            "pt" -> Locale.forLanguageTag("pt-BR")
            else -> Locale.US
        }
        return when {
            bytes >= gb -> String.format(locale, if (isFr) "%.2f Go" else "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(locale, if (isFr) "%.0f Mo" else "%.0f MB", bytes / mb)
            else -> String.format(locale, if (isFr) "%.0f Ko" else "%.0f KB", bytes / kb)
        }
    }

    /**
     * Computes a safe width/height pair within Android's PiP aspect ratio bounds [0.42, 2.38].
     */
    fun clampPipAspectRatio(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 16 to 9
        val ratio = width.toDouble() / height.toDouble()
        val minRatio = 0.42
        val maxRatio = 2.38
        val clamped = ratio.coerceIn(minRatio, maxRatio)
        val normalizedHeight = 1000
        val normalizedWidth = (clamped * normalizedHeight).roundToInt().coerceAtLeast(420)
        return normalizedWidth to normalizedHeight
    }
}

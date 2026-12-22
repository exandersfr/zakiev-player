package fr.zakiev.player.util

import java.text.Normalizer

data class MediaChapter(
    val index: Int,
    val name: String,
    val startMs: Long,
    val endMs: Long,
)

data class ChapterWindow(
    val startMs: Long,
    val endMs: Long,
    val label: String,
)

data class DetectedPlaybackMarkers(
    val introWindow: ChapterWindow? = null,
    val outroStartMs: Long? = null,
    val hasExactOutroChapter: Boolean = false,
)

/**
 * Pure, deterministic detector for intro/opening and credits/outro chapters in MKV/MP4 files,
 * plus safe fallback timing for the manual "Next Episode" button when no chapters exist.
 */
object ChapterMarkerDetector {

    private const val MIN_INTRO_DURATION_MS = 15_000L
    private const val MAX_INTRO_DURATION_MS = 210_000L
    private const val MIN_OUTRO_REMAINING_MS = 5_000L
    private const val MAX_OUTRO_DURATION_MS = 600_000L

    private val outroPhrases = listOf(
        "end credits",
        "closing credits",
        "closing theme",
        "generique de fin",
        "creditos finales",
        "titoli di coda",
        "next episode",
        "prochain episode",
        "next time",
        "credits",
        "creditos",
        "ending",
        "outro",
        "abspann",
        "encerramento",
        "epilogue",
        "preview",
    )

    private val outroExactTokens = setOf(
        "ed",
        "ed1",
        "ed2",
        "outro",
        "ending",
        "credits",
        "abspann",
        "fin",
    )

    private val introPhrases = listOf(
        "opening credits",
        "opening theme",
        "title sequence",
        "main title",
        "generique de debut",
        "generique debut",
        "opening",
        "intro",
        "introduccion",
        "introducao",
        "vorspann",
        "abertura",
        "sigla",
        "generique",
    )

    private val introExactTokens = setOf(
        "op",
        "op1",
        "op2",
        "intro",
        "opening",
        "vorspann",
        "abertura",
    )

    fun detect(chapters: List<MediaChapter>, durationMs: Long): DetectedPlaybackMarkers {
        if (chapters.isEmpty() || durationMs <= 0L) {
            return DetectedPlaybackMarkers()
        }

        val sorted = chapters
            .filter { it.startMs >= 0L && it.startMs < durationMs }
            .sortedBy { it.startMs }

        var introWindow: ChapterWindow? = null
        var outroStartMs: Long? = null

        val maxIntroStartMs = maxOf((durationMs * 0.40).toLong(), 720_000L)
        val minOutroStartMs = (durationMs * 0.65).toLong()

        for (i in sorted.indices) {
            val ch = sorted[i]
            val inferredEnd = when {
                ch.endMs > ch.startMs -> ch.endMs.coerceAtMost(durationMs)
                i + 1 < sorted.size -> sorted[i + 1].startMs.coerceAtMost(durationMs)
                else -> durationMs
            }
            val chDuration = inferredEnd - ch.startMs
            val norm = normalize(ch.name)
            if (norm.isBlank()) continue
            val tokens = tokenize(norm)

            val isOutro = isOutroLabel(norm, tokens)
            if (isOutro) {
                val remaining = durationMs - ch.startMs
                if (ch.startMs >= minOutroStartMs &&
                    remaining in MIN_OUTRO_REMAINING_MS..MAX_OUTRO_DURATION_MS
                ) {
                    if (outroStartMs == null || ch.startMs < outroStartMs) {
                        outroStartMs = ch.startMs
                    }
                }
                continue
            }

            if (introWindow == null && isIntroLabel(norm, tokens)) {
                if (ch.startMs <= maxIntroStartMs &&
                    chDuration in MIN_INTRO_DURATION_MS..MAX_INTRO_DURATION_MS &&
                    inferredEnd < durationMs - 10_000L
                ) {
                    introWindow = ChapterWindow(
                        startMs = ch.startMs,
                        endMs = inferredEnd,
                        label = ch.name.trim(),
                    )
                }
            }
        }

        return DetectedPlaybackMarkers(
            introWindow = introWindow,
            outroStartMs = outroStartMs,
            hasExactOutroChapter = outroStartMs != null,
        )
    }

    /**
     * Position (ms) at which the subtle "Next Episode" action button may appear.
     * Uses exact outro chapter when available, otherwise a prudent fallback window
     * (~30 s before end for episodes >= 3 min; ~15 s for 1..3 min) that NEVER auto-cuts playback.
     */
    fun nextEpisodePromptStartMs(
        durationMs: Long,
        markers: DetectedPlaybackMarkers,
    ): Long? {
        if (durationMs <= 0L) return null
        markers.outroStartMs?.let { exact ->
            if (exact in 1L until durationMs) return exact
        }
        return when {
            durationMs >= 180_000L -> (durationMs - 30_000L).coerceAtLeast(1L)
            durationMs >= 60_000L -> (durationMs - 15_000L).coerceAtLeast(1L)
            else -> null
        }
    }

    private fun isOutroLabel(norm: String, tokens: Set<String>): Boolean {
        if (outroPhrases.any { norm.contains(it) }) return true
        return outroExactTokens.any { it in tokens }
    }

    private fun isIntroLabel(norm: String, tokens: Set<String>): Boolean {
        if (introPhrases.any { norm.contains(it) }) return true
        return introExactTokens.any { it in tokens }
    }

    private fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (c in decomposed) {
            if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) {
                sb.append(c.lowercaseChar())
            }
        }
        return sb.toString()
    }

    private fun tokenize(norm: String): Set<String> {
        val out = HashSet<String>()
        val cur = StringBuilder()
        for (ch in norm) {
            if (ch.isLetterOrDigit()) {
                cur.append(ch)
            } else if (cur.isNotEmpty()) {
                out.add(cur.toString())
                cur.clear()
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }
}

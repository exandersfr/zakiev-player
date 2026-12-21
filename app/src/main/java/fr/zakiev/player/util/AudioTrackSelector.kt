package fr.zakiev.player.util

import java.text.Normalizer
import java.util.Locale

enum class AudioLanguagePreference(val code: String) {
    AUTO("auto"),
    FRENCH_VFF("fr_vff"),
    FRENCH_VFQ("fr_vfq"),
    ENGLISH("en"),
    FILE_DEFAULT("default");

    companion object {
        fun fromCode(raw: String?): AudioLanguagePreference {
            val clean = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
            return entries.firstOrNull { it.code == clean } ?: AUTO
        }
    }
}

data class AudioTrackCandidate(
    val id: Int,
    val name: String,
    val lang: String = "",
    val isDefault: Boolean = false,
)

/**
 * Pure, deterministic, sub-millisecond audio track selector supporting VFF vs VFQ priority.
 */
object AudioTrackSelector {

    private val vffTokens = setOf(
        "vff",
        "truefrench",
        "france",
        "parisian",
        "metropolitain",
        "metropolitaine",
        "fr-fr",
        "fr_fr",
    )

    private val vfqTokens = setOf(
        "vfq",
        "quebec",
        "quebecois",
        "quebecoise",
        "canada",
        "canadian",
        "fr-ca",
        "fr_ca",
    )

    private val vfiTokens = setOf(
        "vfi",
        "vf2",
    )

    private val frenchLangCodes = setOf(
        "fr",
        "fre",
        "fra",
        "fr-fr",
        "fr_fr",
        "fr-ca",
        "fr_ca",
        "fr-be",
        "fr_be",
        "fr-ch",
        "fr_ch",
    )

    private val frenchTextTokens = setOf(
        "fr",
        "fre",
        "fra",
        "french",
        "francais",
        "francaise",
        "vf",
        "vff",
        "vfq",
        "vfi",
        "vf2",
        "truefrench",
        "subfrench",
        "fr-fr",
        "fr_fr",
        "fr-ca",
        "fr_ca",
        "quebec",
        "quebecois",
        "quebecoise",
        "france",
        "parisian",
        "metropolitain",
        "metropolitaine",
    )

    private val englishLangCodes = setOf(
        "en",
        "eng",
        "en-us",
        "en_us",
        "en-gb",
        "en_gb",
        "en-au",
        "en_au",
        "en-ca",
        "en_ca",
    )

    private val englishTextTokens = setOf(
        "en",
        "eng",
        "english",
        "anglais",
        "anglaise",
        "en-us",
        "en_us",
        "en-gb",
        "en_gb",
        "vo",
        "voa",
    )

    private val commentaryPhrases = listOf(
        "commentary",
        "commentaire",
        "audio description",
        "audiodescription",
        "visually impaired",
        "descriptive",
        "director",
        "realisateur",
    )

    fun resolveEffectivePreference(
        preference: AudioLanguagePreference,
        systemLanguage: String = Locale.getDefault().language,
    ): AudioLanguagePreference = when (preference) {
        AudioLanguagePreference.AUTO -> {
            if (systemLanguage.lowercase(Locale.ROOT).startsWith("fr")) {
                AudioLanguagePreference.FRENCH_VFF
            } else {
                AudioLanguagePreference.ENGLISH
            }
        }
        else -> preference
    }

    /**
     * Returns the best matching audio track ID, or null if the file's default track should be kept.
     */
    fun selectPreferredTrackId(
        tracks: List<AudioTrackCandidate>,
        preference: AudioLanguagePreference,
        systemLanguage: String = Locale.getDefault().language,
    ): Int? {
        if (tracks.size <= 1) return null
        val effective = resolveEffectivePreference(preference, systemLanguage)
        if (effective == AudioLanguagePreference.FILE_DEFAULT) return null

        var bestId: Int? = null
        var bestScore = 0
        for (track in tracks) {
            val score = scoreTrack(track, effective)
            if (score > bestScore) {
                bestScore = score
                bestId = track.id
            }
        }
        return if (bestScore > 0) bestId else null
    }

    internal fun scoreTrack(
        track: AudioTrackCandidate,
        effectivePreference: AudioLanguagePreference,
    ): Int {
        val normLang = normalizeText(track.lang)
        val normName = normalizeText(track.name)
        val combined = "$normLang $normName".trim()
        val tokens = tokenize(combined)

        val isVff = hasAnyToken(tokens, vffTokens) ||
            combined.contains("true french") ||
            combined.contains("french (france)") ||
            combined.contains("francais (france)")
        val isVfq = hasAnyToken(tokens, vfqTokens) ||
            combined.contains("canadian french") ||
            combined.contains("french (canada)") ||
            combined.contains("francais (canada)")
        val isVfi = hasAnyToken(tokens, vfiTokens) ||
            (combined.contains("international") && (normLang in frenchLangCodes || hasAnyToken(tokens, frenchTextTokens)))

        val isFrench = normLang in frenchLangCodes ||
            isVff ||
            isVfq ||
            isVfi ||
            hasAnyToken(tokens, frenchTextTokens)

        val isEnglish = (normLang in englishLangCodes || hasAnyToken(tokens, englishTextTokens)) &&
            !isFrench

        val baseScore = when (effectivePreference) {
            AudioLanguagePreference.FRENCH_VFF -> when {
                isVff && !isVfq -> 120
                isFrench && !isVfq && !isVfi -> 95
                isVfi -> 85
                isVfq -> 60
                else -> 0
            }
            AudioLanguagePreference.FRENCH_VFQ -> when {
                isVfq && !isVff -> 120
                isVfi -> 90
                isFrench && !isVff -> 85
                isVff -> 60
                else -> 0
            }
            AudioLanguagePreference.ENGLISH -> if (isEnglish) 100 else 0
            AudioLanguagePreference.AUTO,
            AudioLanguagePreference.FILE_DEFAULT -> 0
        }

        if (baseScore <= 0) return 0

        val isCommentary = commentaryPhrases.any { combined.contains(it) } ||
            (tokens.contains("ad") && combined.contains("audio"))
        val penalty = if (isCommentary) 40 else 0
        val defaultBonus = if (track.isDefault) 2 else 0

        return (baseScore - penalty + defaultBonus).coerceAtLeast(1)
    }

    private fun hasAnyToken(tokens: Set<String>, targets: Set<String>): Boolean =
        targets.any { it in tokens }

    private fun normalizeText(input: String): String {
        if (input.isBlank()) return ""
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (c in decomposed) {
            if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) {
                sb.append(c.lowercaseChar())
            }
        }
        return sb.toString()
    }

    private fun tokenize(normalized: String): Set<String> {
        if (normalized.isBlank()) return emptySet()
        val out = HashSet<String>()
        val cur = StringBuilder()
        fun flush() {
            if (cur.isNotEmpty()) {
                val tok = cur.toString()
                out.add(tok)
                // Also split hyphen/underscore tokens into parts (e.g. "fr-ca" -> "fr-ca", "fr", "ca")
                if ('-' in tok || '_' in tok) {
                    tok.split('-', '_').forEach { part ->
                        if (part.isNotEmpty()) out.add(part)
                    }
                }
                cur.clear()
            }
        }
        for (ch in normalized) {
            if (ch.isLetterOrDigit() || ch == '-' || ch == '_') {
                cur.append(ch)
            } else {
                flush()
            }
        }
        flush()
        return out
    }
}

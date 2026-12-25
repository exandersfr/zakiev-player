package fr.zakiev.player.util

import java.text.Normalizer
import java.util.Locale

enum class AudioLanguagePreference(val code: String) {
    AUTO("auto"),
    FRENCH_VFF("fr_vff"),
    FRENCH_VFQ("fr_vfq"),
    ENGLISH("en"),
    SPANISH("es"),
    PORTUGUESE("pt"),
    GERMAN("de"),
    ITALIAN("it"),
    JAPANESE("ja"),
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
 * Pure, deterministic, sub-millisecond audio track selector supporting 6 UI languages,
 * Japanese/VO, and VFF vs VFQ priority.
 */
object AudioTrackSelector {

    private val vffStrictTokens = setOf(
        "vff",
        "truefrench",
        "metropolitain",
        "metropolitaine",
        "fr-fr",
        "fr_fr",
    )

    private val vffGeoTokens = setOf(
        "france",
        "parisian",
    )

    private val vfqStrictTokens = setOf(
        "vfq",
        "quebec",
        "quebecois",
        "quebecoise",
        "fr-ca",
        "fr_ca",
    )

    private val vfqGeoTokens = setOf(
        "canada",
        "canadian",
    )

    private val vfiTokens = setOf(
        "vfi",
        "vf2",
    )

    private val frenchLangCodes = setOf(
        "fr", "fre", "fra", "fr-fr", "fr_fr", "fr-ca", "fr_ca", "fr-be", "fr_be", "fr-ch", "fr_ch",
    )

    private val frenchTextTokens = setOf(
        "fr", "fre", "fra", "french", "francais", "francaise", "vf", "vff", "vfq", "vfi", "vf2",
        "truefrench", "fr-fr", "fr_fr", "fr-ca", "fr_ca", "quebec", "quebecois",
        "quebecoise", "metropolitain", "metropolitaine",
    )

    private val englishLangCodes = setOf(
        "en", "eng", "en-us", "en_us", "en-gb", "en_gb", "en-au", "en_au", "en-ca", "en_ca",
    )

    private val englishTextTokens = setOf(
        "eng", "english", "anglais", "anglaise", "en-us", "en_us", "en-gb", "en_gb", "voa",
    )

    private val spanishLangCodes = setOf(
        "es", "spa", "es-es", "es_es", "es-la", "es_la", "es-mx", "es_mx", "es-419", "es_419",
    )

    private val spanishTextTokens = setOf(
        "spa", "spanish", "espanol", "espagnol", "espagnole", "castellano", "castilian",
        "latino", "es-es", "es_es", "es-la", "es_la", "es-mx", "es_mx", "es-419", "es_419",
    )

    private val portugueseLangCodes = setOf(
        "pt", "por", "pt-br", "pt_br", "pt-pt", "pt_pt",
    )

    private val portugueseTextTokens = setOf(
        "por", "portuguese", "portugues", "portugais", "portugaise", "brasileiro", "brasil",
        "brazilian", "pt-br", "pt_br", "pt-pt", "pt_pt",
    )

    private val germanLangCodes = setOf(
        "de", "deu", "ger", "de-de", "de_de", "de-at", "de_at", "de-ch", "de_ch",
    )

    private val germanTextTokens = setOf(
        "deu", "ger", "german", "deutsch", "allemand", "allemande", "aleman", "alemao", "tedesco",
        "de-de", "de_de", "de-at", "de_at", "de-ch", "de_ch",
    )

    private val italianLangCodes = setOf(
        "it", "ita", "it-it", "it_it", "it-ch", "it_ch",
    )

    private val italianTextTokens = setOf(
        "ita", "italian", "italiano", "italien", "italienne", "italienisch", "it-it", "it_it",
    )

    private val japaneseLangCodes = setOf(
        "ja", "jpn", "jp", "ja-jp", "ja_jp",
    )

    private val japaneseTextTokens = setOf(
        "jpn", "japanese", "japonais", "japonaise", "japones", "japanisch", "giapponese",
        "nihongo", "ja-jp", "ja_jp",
    )

    private val commentaryPhrases = listOf(
        "commentary",
        "commentaire",
        "audio description",
        "audiodescription",
        "visually impaired",
        "descriptive",
        "director commentary",
        "directors commentary",
        "director's commentary",
        "realisateur",
        "kommentar",
        "comentarios",
        "commento",
    )

    fun resolveEffectivePreference(
        preference: AudioLanguagePreference,
        systemLanguage: String = Locale.getDefault().language,
    ): AudioLanguagePreference = when (preference) {
        AudioLanguagePreference.AUTO -> {
            val base = systemLanguage.trim().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
            when (base) {
                "fr" -> AudioLanguagePreference.FRENCH_VFF
                "es" -> AudioLanguagePreference.SPANISH
                "pt" -> AudioLanguagePreference.PORTUGUESE
                "de" -> AudioLanguagePreference.GERMAN
                "it" -> AudioLanguagePreference.ITALIAN
                "ja" -> AudioLanguagePreference.JAPANESE
                else -> AudioLanguagePreference.ENGLISH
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

        val isLangUnknownOrFrench = normLang.isEmpty() || normLang == "und" || normLang in frenchLangCodes
        val hasExplicitOtherLang = normLang in englishLangCodes ||
            normLang in spanishLangCodes ||
            normLang in portugueseLangCodes ||
            normLang in germanLangCodes ||
            normLang in italianLangCodes ||
            normLang in japaneseLangCodes ||
            hasAnyToken(tokens, englishTextTokens) ||
            hasAnyToken(tokens, spanishTextTokens) ||
            hasAnyToken(tokens, portugueseTextTokens) ||
            hasAnyToken(tokens, germanTextTokens) ||
            hasAnyToken(tokens, italianTextTokens) ||
            hasAnyToken(tokens, japaneseTextTokens)
        val allowGeoFrench = isLangUnknownOrFrench && !hasExplicitOtherLang

        val isVff = hasAnyToken(tokens, vffStrictTokens) ||
            (allowGeoFrench && hasAnyToken(tokens, vffGeoTokens)) ||
            combined.contains("true french") ||
            combined.contains("french (france)") ||
            combined.contains("francais (france)")
        val isVfq = hasAnyToken(tokens, vfqStrictTokens) ||
            (allowGeoFrench && hasAnyToken(tokens, vfqGeoTokens)) ||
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

        val isSpanish = (normLang in spanishLangCodes ||
            hasBracketedCode(normName, "es") ||
            hasAnyToken(tokens, spanishTextTokens)) && !isFrench

        val isPortuguese = (normLang in portugueseLangCodes ||
            hasBracketedCode(normName, "pt") ||
            hasAnyToken(tokens, portugueseTextTokens)) && !isFrench

        val isGerman = (normLang in germanLangCodes ||
            hasBracketedCode(normName, "de") ||
            hasAnyToken(tokens, germanTextTokens)) && !isFrench && !isSpanish && !isPortuguese

        val isItalian = (normLang in italianLangCodes ||
            hasBracketedCode(normName, "it") ||
            hasAnyToken(tokens, italianTextTokens)) && !isFrench

        val isJapanese = (normLang in japaneseLangCodes ||
            hasBracketedCode(normName, "ja") ||
            hasBracketedCode(normName, "jp") ||
            hasAnyToken(tokens, japaneseTextTokens)) && !isFrench

        val isVoFallback = "vo" in tokens &&
            (normLang.isEmpty() || normLang == "und") &&
            !isFrench && !isSpanish && !isGerman && !isItalian && !isPortuguese && !isJapanese

        val isEnglish = (normLang in englishLangCodes ||
            hasBracketedCode(normName, "en") ||
            hasAnyToken(tokens, englishTextTokens) ||
            ("en" in tokens && !isFrench && !isSpanish && !isGerman)) &&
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
            AudioLanguagePreference.ENGLISH -> when {
                isEnglish -> 100
                isVoFallback -> 70
                else -> 0
            }
            AudioLanguagePreference.SPANISH -> if (isSpanish) 100 else 0
            AudioLanguagePreference.PORTUGUESE -> if (isPortuguese) 100 else 0
            AudioLanguagePreference.GERMAN -> if (isGerman) 100 else 0
            AudioLanguagePreference.ITALIAN -> if (isItalian) 100 else 0
            AudioLanguagePreference.JAPANESE -> when {
                isJapanese -> 100
                isVoFallback -> 65
                else -> 0
            }
            AudioLanguagePreference.AUTO,
            AudioLanguagePreference.FILE_DEFAULT -> 0
        }

        if (baseScore <= 0) return 0

        val isCommentary = commentaryPhrases.any { combined.contains(it) } ||
            hasBracketedCode(normName, "ad") ||
            (tokens.contains("ad") && combined.contains("audio"))
        val penalty = if (isCommentary) 80 else 0
        val defaultBonus = if (track.isDefault) 2 else 0

        return (baseScore - penalty + defaultBonus).coerceAtLeast(1)
    }

    private fun hasBracketedCode(normName: String, code: String): Boolean =
        normName.contains("[$code]") || normName.contains("($code)")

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

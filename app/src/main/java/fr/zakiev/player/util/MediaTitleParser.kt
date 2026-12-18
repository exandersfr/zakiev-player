package fr.zakiev.player.util

import java.text.Normalizer
import java.util.Locale

data class ParsedMediaQuery(
    val cleanTitle: String,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
) {
    val isEpisode: Boolean
        get() = season != null && episode != null

    val episodeCode: String?
        get() = if (season != null && episode != null) {
            "S%02dE%02d".format(Locale.US, season, episode)
        } else {
            null
        }
}

object MediaTitleParser {

    // Standard S01E05 / S1E5 / S01.E05 / S01_E05
    private val REGEX_SE = Regex("""(?i)(?:^|[\s._\-\[\(])S(\d{1,2})[\s._\-]*E(\d{1,3})(?:$|[\s._\-\]\)])""")

    // Alternate 1x05 / 01x05
    private val REGEX_X = Regex("""(?i)(?:^|[\s._\-\[\(])(\d{1,2})x(\d{1,3})(?:$|[\s._\-\]\)])""")

    // French/English "Episode 05" / "Ep 5" / "Ep.05" / "E05"
    private val REGEX_EP_ONLY = Regex("""(?i)(?:^|[\s._\-\[\(])(?:[ée]pisode|ep\.?|e)[\s._\-]*(\d{1,3})(?:$|[\s._\-\]\)])""")

    // Leading episode number like "03 - Lord Snow" or "01. Rose"
    private val REGEX_LEADING_NUM = Regex("""^\s*(\d{1,3})\s*[-._]\s+.+""")

    // Season marker in folder name like "Saison 2", "Season 01", "S02", "S1"
    private val REGEX_FOLDER_SEASON = Regex("""(?i)(?:^|[\s._\-\[\(])(?:saison|season|s)[\s._\-]*(\d{1,2})(?:$|[\s._\-\]\)])""")

    // Release year 1920..2035
    private val REGEX_YEAR = Regex("""(?<!\d)(19[2-9]\d|20[0-3]\d)(?!\d)""")

    // Noise tags where movie/show titles end
    private val REGEX_RELEASE_CUTOFF = Regex(
        """(?i)(?:^|[\s._\-\(\[])(multi|vf2|vff|vfq|vfi|vf|vostfr|vost|truefrench|french|subfrench|fansub|2160p|1080p|720p|576p|480p|4k|uhd|hdr10\+?|hdr|dovi|dv|10bit|8bit|bluray|blu-ray|bdrip|brrip|web-dl|webdl|webrip|web|hdtv|dvdrip|remux|proper|repack|extended|unrated|directors?\.?cut|imax|x264|x265|h\.?264|h\.?265|hevc|av1|xvid|aac|ac3|eac3|ddp\d?\.?\d?|dd5\.?1|dts(?:-hd)?|truehd|atmos|flac|5\.1|7\.1)(?:$|[\s._\-\)\]])"""
    )

    private val REGEX_PAREN_YEAR = Regex("""\(\s*(19[2-9]\d|20[0-3]\d)\s*\)""")
    private val REGEX_PUNCT = Regex("""[\(\)\[\]]""")
    private val REGEX_TRAILING_SEP = Regex("""\s+[-–—:]\s*$""")
    private val REGEX_MULTI_SPACE = Regex("""\s{2,}""")
    private val REGEX_COMBINING_MARKS = Regex("""\p{Mn}+""")

    private val GENERIC_FOLDERS = setOf(
        "movies", "films", "film", "video", "videos", "vidéos", "download", "downloads",
        "téléchargements", "dcim", "camera", "series", "séries", "serie", "série", "tv",
        "tv shows", "anime", "animes", "internal storage", "stockage interne", "0", "emulated", "pc",
    )

    fun extractParentFolderName(folderPath: String?): String? {
        if (folderPath.isNullOrBlank()) return null
        val trimmed = folderPath.trimEnd('/', '\\')
        val lastSep = trimmed.lastIndexOfAny(charArrayOf('/', '\\'))
        if (lastSep <= 0) return null
        val parentPath = trimmed.substring(0, lastSep)
        val parentName = parentPath.substringAfterLast('/').substringAfterLast('\\').trim()
        return parentName.takeIf { it.isNotBlank() && it.lowercase(Locale.ROOT) !in GENERIC_FOLDERS }
    }

    fun parse(
        fileNameOrTitle: String,
        folderName: String? = null,
        parentFolderName: String? = null,
    ): ParsedMediaQuery {
        val raw = stripPairedDelimiters(
            stripPairedDelimiters(UriMetaResolver.stripExtension(fileNameOrTitle), '[', ']'),
            '{',
            '}',
        )

        // 1. Check explicit SxxExx or 1x05
        val seMatch = REGEX_SE.find(raw)
        if (seMatch != null) {
            val season = seMatch.groupValues[1].toIntOrNull()
            val episode = seMatch.groupValues[2].toIntOrNull()
            val titlePart = raw.substring(0, seMatch.range.first)
            val (title, year) = extractCleanTitleAndYear(titlePart, folderName, parentFolderName)
            return ParsedMediaQuery(
                cleanTitle = title,
                year = year,
                season = season,
                episode = episode,
            )
        }

        val xMatch = REGEX_X.find(raw)
        if (xMatch != null) {
            val season = xMatch.groupValues[1].toIntOrNull()
            val episode = xMatch.groupValues[2].toIntOrNull()
            val titlePart = raw.substring(0, xMatch.range.first)
            val (title, year) = extractCleanTitleAndYear(titlePart, folderName, parentFolderName)
            return ParsedMediaQuery(
                cleanTitle = title,
                year = year,
                season = season,
                episode = episode,
            )
        }

        // 2. Check Episode-only patterns ("Episode 04", "Ep 12", or leading "04 - Title")
        val epOnlyMatch = REGEX_EP_ONLY.find(raw)
        if (epOnlyMatch != null) {
            val episode = epOnlyMatch.groupValues[1].toIntOrNull()
            val folderSeason = findFolderSeason(folderName) ?: findFolderSeason(parentFolderName) ?: 1
            val titlePart = raw.substring(0, epOnlyMatch.range.first)
            val (title, year) = extractCleanTitleAndYear(titlePart, folderName, parentFolderName)
            return ParsedMediaQuery(
                cleanTitle = title,
                year = year,
                season = folderSeason,
                episode = episode,
            )
        }

        val leadingNumMatch = REGEX_LEADING_NUM.find(raw)
        if (leadingNumMatch != null) {
            val folderSeason = findFolderSeason(folderName)
            val (title, year) = recoverShowFromFolders(folderName, parentFolderName)
            if (title.isNotBlank() && (folderSeason != null || (!folderName.isNullOrBlank() && folderName.lowercase(Locale.ROOT) !in GENERIC_FOLDERS))) {
                val episode = leadingNumMatch.groupValues[1].toIntOrNull()
                return ParsedMediaQuery(
                    cleanTitle = title,
                    year = year,
                    season = folderSeason ?: 1,
                    episode = episode,
                )
            }
        }

        // 3. Otherwise treat as movie
        val (title, rawYear) = cleanNoise(raw)
        val year = rawYear ?: recoverYearFromFolders(title, folderName, parentFolderName)
        return ParsedMediaQuery(
            cleanTitle = title.ifBlank { UriMetaResolver.stripExtension(fileNameOrTitle) },
            year = year,
        )
    }

    fun findFolderSeason(folderName: String?): Int? {
        if (folderName.isNullOrBlank()) return null
        return REGEX_FOLDER_SEASON.find(folderName)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    fun normalizeForMatch(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val noAccents = REGEX_COMBINING_MARKS.replace(decomposed, "")
        val sb = StringBuilder(noAccents.length)
        var prevSpace = true
        for (ch in noAccents) {
            when {
                ch == '&' -> {
                    if (!prevSpace) sb.append(' ')
                    sb.append("and")
                    prevSpace = false
                }
                ch.isLetterOrDigit() -> {
                    sb.append(ch.lowercaseChar())
                    prevSpace = false
                }
                else -> {
                    if (!prevSpace) {
                        sb.append(' ')
                        prevSpace = true
                    }
                }
            }
        }
        return sb.toString().trim()
    }

    fun expandCommonAbbreviations(norm: String): String {
        val tokens = norm.split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return ""
        return tokens.mapIndexed { idx, tok ->
            if (idx == 0) {
                when (tok) {
                    "dr" -> "doctor"
                    "mr" -> "mister"
                    "st" -> "saint"
                    else -> tok
                }
            } else {
                tok
            }
        }.joinToString(" ")
    }

    fun expandedSearchQueryIfAbbreviated(cleanTitle: String): String? {
        val trimmed = cleanTitle.trim()
        val low = trimmed.lowercase(Locale.ROOT)
        return when {
            low.startsWith("dr ") && trimmed.length > 3 -> "Doctor ${trimmed.substring(3).trim()}"
            low.startsWith("dr.") && trimmed.length > 3 -> "Doctor ${trimmed.substring(3).trim()}"
            else -> null
        }
    }

    private fun extractCleanTitleAndYear(
        primaryRaw: String,
        folderName: String?,
        parentFolderName: String?,
    ): Pair<String, Int?> {
        val primaryClean = cleanNoise(primaryRaw.trim())
        if (primaryClean.first.length >= 2) {
            val year = primaryClean.second
                ?: recoverYearFromFolders(primaryClean.first, folderName, parentFolderName)
            return primaryClean.first to year
        }
        val fromFolders = recoverShowFromFolders(folderName, parentFolderName)
        if (fromFolders.first.length >= 2) {
            return fromFolders
        }
        return primaryClean
    }

    private fun recoverShowFromFolders(
        folderName: String?,
        parentFolderName: String?,
    ): Pair<String, Int?> {
        for (cand in listOfNotNull(folderName, parentFolderName)) {
            if (cand.trim().lowercase(Locale.ROOT) in GENERIC_FOLDERS) continue
            val stripped = cand.replace(REGEX_FOLDER_SEASON, " ").trim()
            val cleaned = cleanNoise(stripped)
            if (cleaned.first.length >= 2) {
                return cleaned
            }
        }
        return "" to null
    }

    private fun recoverYearFromFolders(
        cleanTitle: String,
        folderName: String?,
        parentFolderName: String?,
    ): Int? {
        if (cleanTitle.isBlank()) return null
        val targetNorm = expandCommonAbbreviations(normalizeForMatch(cleanTitle))
        for (cand in listOfNotNull(folderName, parentFolderName)) {
            if (cand.trim().lowercase(Locale.ROOT) in GENERIC_FOLDERS) continue
            val stripped = cand.replace(REGEX_FOLDER_SEASON, " ").trim()
            val (ft, fy) = cleanNoise(stripped)
            if (fy != null) {
                val fNorm = expandCommonAbbreviations(normalizeForMatch(ft))
                if (fNorm.isNotBlank() && (fNorm == targetNorm || fNorm.contains(targetNorm) || targetNorm.contains(fNorm))) {
                    return fy
                }
            }
        }
        return null
    }

    private fun cleanNoise(input: String): Pair<String, Int?> {
        var working = input
        var detectedYear: Int? = null
        val parenYear = REGEX_PAREN_YEAR.find(working)
        if (parenYear != null) {
            detectedYear = parenYear.groupValues[1].toIntOrNull()
            working = working.substring(0, parenYear.range.first)
        } else {
            val cutoffMatch = REGEX_RELEASE_CUTOFF.find(working)
            if (cutoffMatch != null) {
                working = working.substring(0, cutoffMatch.range.first)
            }
            val yearMatches = REGEX_YEAR.findAll(working).toList()
            val trailingYear = yearMatches.lastOrNull()
            if (trailingYear != null && trailingYear.range.first >= 3) {
                detectedYear = trailingYear.groupValues[1].toIntOrNull()
                working = working.substring(0, trailingYear.range.first)
            }
        }

        val cutoffAfter = REGEX_RELEASE_CUTOFF.find(working)
        if (cutoffAfter != null && cutoffAfter.range.first >= 2) {
            working = working.substring(0, cutoffAfter.range.first)
        }

        val cleaned = working
            .replace('.', ' ')
            .replace('_', ' ')
            .replace(REGEX_PUNCT, " ")
            .replace(REGEX_TRAILING_SEP, "")
            .replace(REGEX_MULTI_SPACE, " ")
            .trim(' ', '-', '_', '.', ':')

        return cleaned to detectedYear
    }

    /**
     * Strips bracketed segments like [1080p] or {HDR} without regex so it is
     * immune to Android ICU regex syntax differences.
     */
    private fun stripPairedDelimiters(input: String, open: Char, close: Char): String {
        if (open !in input) return input
        val sb = StringBuilder(input.length)
        var depth = 0
        for (ch in input) {
            when {
                ch == open -> {
                    if (depth == 0) sb.append(' ')
                    depth++
                }
                ch == close && depth > 0 -> {
                    depth--
                }
                depth == 0 -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}

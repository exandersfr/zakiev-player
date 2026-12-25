package fr.zakiev.player.util

import java.text.Normalizer
import java.util.Locale

/**
 * Natural alphanumeric comparator so "Episode 2" sorts before "Episode 10",
 * "S01E02" sorts before "S01E10", and accented titles like "Été 85" sort with "E" (not after "Z").
 */
object NaturalOrderComparator : Comparator<String> {

    private fun isAsciiDigit(ch: Char): Boolean = ch in '0'..'9'

    private fun foldForSort(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) {
                sb.append(ch.lowercaseChar())
            }
        }
        return sb.toString()
    }

    override fun compare(a: String?, b: String?): Int {
        if (a === b) return 0
        if (a == null) return -1
        if (b == null) return 1

        val primary = compareNatural(foldForSort(a), foldForSort(b))
        if (primary != 0) return primary
        return compareNatural(a.lowercase(Locale.ROOT), b.lowercase(Locale.ROOT))
    }

    private fun compareNatural(s1: String, s2: String): Int {
        var i1 = 0
        var i2 = 0
        val len1 = s1.length
        val len2 = s2.length

        while (i1 < len1 && i2 < len2) {
            val c1 = s1[i1]
            val c2 = s2[i2]

            if (isAsciiDigit(c1) && isAsciiDigit(c2)) {
                val start1 = i1
                while (i1 < len1 && isAsciiDigit(s1[i1])) i1++
                val start2 = i2
                while (i2 < len2 && isAsciiDigit(s2[i2])) i2++

                val num1 = s1.substring(start1, i1).trimStart('0').ifEmpty { "0" }
                val num2 = s2.substring(start2, i2).trimStart('0').ifEmpty { "0" }

                if (num1.length != num2.length) {
                    return num1.length.compareTo(num2.length)
                }
                val cmp = num1.compareTo(num2)
                if (cmp != 0) return cmp

                // Tie-break on leading zero count so order is deterministic
                val rawLen1 = i1 - start1
                val rawLen2 = i2 - start2
                if (rawLen1 != rawLen2) return rawLen1.compareTo(rawLen2)
            } else {
                if (c1 != c2) return c1.compareTo(c2)
                i1++
                i2++
            }
        }
        return (len1 - i1).compareTo(len2 - i2)
    }
}

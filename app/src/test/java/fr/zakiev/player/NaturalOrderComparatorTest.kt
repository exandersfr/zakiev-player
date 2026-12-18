package fr.zakiev.player

import fr.zakiev.player.util.NaturalOrderComparator
import org.junit.Assert.assertEquals
import org.junit.Test

class NaturalOrderComparatorTest {

    @Test
    fun sortsEpisodesNaturally() {
        val unsorted = listOf(
            "Episode 10.mkv",
            "Episode 2.mkv",
            "Episode 1.mkv",
            "Episode 11.mkv",
            "Episode 3.mkv",
        )
        val sorted = unsorted.sortedWith(NaturalOrderComparator)
        assertEquals(
            listOf(
                "Episode 1.mkv",
                "Episode 2.mkv",
                "Episode 3.mkv",
                "Episode 10.mkv",
                "Episode 11.mkv",
            ),
            sorted,
        )
    }

    @Test
    fun sortsSeasonEpisodeCodesNaturally() {
        val unsorted = listOf("Show.S01E10.mkv", "Show.S01E02.mkv", "Show.S02E01.mkv", "Show.S01E01.mkv")
        val sorted = unsorted.sortedWith(NaturalOrderComparator)
        assertEquals(
            listOf("Show.S01E01.mkv", "Show.S01E02.mkv", "Show.S01E10.mkv", "Show.S02E01.mkv"),
            sorted,
        )
    }
}

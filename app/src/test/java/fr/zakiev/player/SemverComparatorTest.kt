package fr.zakiev.player

import fr.zakiev.player.data.SemverComparator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SemverComparatorTest {

    @Test
    fun detectsNewerGitHubReleases() {
        assertTrue(SemverComparator.isNewer("v1.3.0", "1.2.0"))
        assertTrue(SemverComparator.isNewer("1.2.1", "1.2.0"))
        assertTrue(SemverComparator.isNewer("v2.0.0", "1.9.9"))
        assertFalse(SemverComparator.isNewer("v1.2.0", "1.2.0"))
        assertFalse(SemverComparator.isNewer("v1.1.9", "1.2.0"))
        assertFalse(SemverComparator.isNewer("invalid", "1.2.0"))
    }
}

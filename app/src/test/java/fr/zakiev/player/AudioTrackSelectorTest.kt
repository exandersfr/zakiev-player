package fr.zakiev.player

import fr.zakiev.player.util.AudioLanguagePreference
import fr.zakiev.player.util.AudioTrackCandidate
import fr.zakiev.player.util.AudioTrackSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioTrackSelectorTest {

    @Test
    fun harryPotterVfqFirst_frenchVffPriorityPicksVff() {
        val tracks = listOf(
            AudioTrackCandidate(id = 1, name = "VFQ AC3 5.1 - [French]", isDefault = true),
            AudioTrackCandidate(id = 2, name = "VFF TrueHD 7.1 - [French]", isDefault = false),
            AudioTrackCandidate(id = 3, name = "VO DTS-HD MA - [English]", isDefault = false),
        )
        val chosen = AudioTrackSelector.selectPreferredTrackId(
            tracks = tracks,
            preference = AudioLanguagePreference.FRENCH_VFF,
        )
        assertEquals(2, chosen)
    }

    @Test
    fun vfqDefaultWithGenericFrenchSecond_frenchVffPriorityPrefersGenericFrenchOverVfq() {
        val tracks = listOf(
            AudioTrackCandidate(id = 10, name = "Français (Québec) AC3 - [French]", isDefault = true),
            AudioTrackCandidate(id = 11, name = "Français DTS 5.1 - [French]", isDefault = false),
            AudioTrackCandidate(id = 12, name = "English DTS 5.1 - [English]", isDefault = false),
        )
        val chosen = AudioTrackSelector.selectPreferredTrackId(
            tracks = tracks,
            preference = AudioLanguagePreference.FRENCH_VFF,
        )
        assertEquals(11, chosen)
    }

    @Test
    fun vfqPriorityPicksQuebecOverVff() {
        val tracks = listOf(
            AudioTrackCandidate(id = 1, name = "TrueFrench 5.1 - [French]", isDefault = true),
            AudioTrackCandidate(id = 2, name = "FR-CA VFQ 5.1 - [French]", isDefault = false),
            AudioTrackCandidate(id = 3, name = "English - [English]", isDefault = false),
        )
        val chosen = AudioTrackSelector.selectPreferredTrackId(
            tracks = tracks,
            preference = AudioLanguagePreference.FRENCH_VFQ,
        )
        assertEquals(2, chosen)
    }

    @Test
    fun autoUsesVffOnFrenchDeviceAndEnglishOnOtherDevices() {
        val tracks = listOf(
            AudioTrackCandidate(id = 1, name = "VFQ - [French]", isDefault = true),
            AudioTrackCandidate(id = 2, name = "VFF - [French]", isDefault = false),
            AudioTrackCandidate(id = 3, name = "English Atmos - [English]", isDefault = false),
        )
        assertEquals(
            2,
            AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.AUTO, systemLanguage = "fr"),
        )
        assertEquals(
            3,
            AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.AUTO, systemLanguage = "en"),
        )
        assertEquals(
            3,
            AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.AUTO, systemLanguage = "es"),
        )
    }

    @Test
    fun fileDefaultNeverOverrides() {
        val tracks = listOf(
            AudioTrackCandidate(id = 1, name = "VFQ - [French]", isDefault = true),
            AudioTrackCandidate(id = 2, name = "VFF - [French]", isDefault = false),
        )
        assertNull(
            AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.FILE_DEFAULT, systemLanguage = "fr")
        )
    }

    @Test
    fun commentaryTrackIsDeprioritizedBelowMainTrack() {
        val tracks = listOf(
            AudioTrackCandidate(id = 1, name = "VFF Commentaire réalisateur - [French]", isDefault = false),
            AudioTrackCandidate(id = 2, name = "Français 5.1 - [French]", isDefault = false),
        )
        assertEquals(
            2,
            AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.FRENCH_VFF),
        )
    }

    @Test
    fun unmatchedLanguageReturnsNullToPreserveContainerDefault() {
        val tracks = listOf(
            AudioTrackCandidate(id = 1, name = "Japanese 5.1 - [Japanese]", isDefault = true),
            AudioTrackCandidate(id = 2, name = "German 5.1 - [German]", isDefault = false),
        )
        assertNull(
            AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.FRENCH_VFF)
        )
    }
}

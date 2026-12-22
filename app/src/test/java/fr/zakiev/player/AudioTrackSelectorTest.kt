package fr.zakiev.player

import fr.zakiev.player.util.AppLanguage
import fr.zakiev.player.util.AppLanguageManager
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
    fun autoFollowsAllSupportedSystemLanguages() {
        val tracks = listOf(
            AudioTrackCandidate(id = 1, name = "VFQ - [French]", isDefault = true),
            AudioTrackCandidate(id = 2, name = "VFF - [French]"),
            AudioTrackCandidate(id = 3, name = "English Atmos - [English]"),
            AudioTrackCandidate(id = 4, name = "Castellano 5.1 - [Spanish]"),
            AudioTrackCandidate(id = 5, name = "Português (Brasil) - [Portuguese]"),
            AudioTrackCandidate(id = 6, name = "Deutsch 5.1 - [German]"),
            AudioTrackCandidate(id = 7, name = "Italiano 5.1 - [Italian]"),
            AudioTrackCandidate(id = 8, name = "Japanese 5.1 - [Japanese]"),
        )
        assertEquals(2, AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.AUTO, "fr"))
        assertEquals(3, AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.AUTO, "en"))
        assertEquals(4, AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.AUTO, "es"))
        assertEquals(5, AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.AUTO, "pt"))
        assertEquals(6, AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.AUTO, "de"))
        assertEquals(7, AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.AUTO, "it"))
        assertEquals(8, AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.AUTO, "ja"))
        // Unsupported system language falls back to English
        assertEquals(3, AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.AUTO, "nl"))
    }

    @Test
    fun explicitJapaneseAndEuropeanLanguagesSelectCorrectTrack() {
        val tracks = listOf(
            AudioTrackCandidate(id = 1, name = "English 5.1 - [English]", isDefault = true),
            AudioTrackCandidate(id = 2, name = "Audio de France - [French]"),
            AudioTrackCandidate(id = 3, name = "Deutsch 5.1", lang = "de"),
            AudioTrackCandidate(id = 4, name = "Japanese 2.0", lang = "jpn"),
        )
        // French preposition "de" must NOT falsely match German
        assertEquals(3, AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.GERMAN))
        assertEquals(4, AudioTrackSelector.selectPreferredTrackId(tracks, AudioLanguagePreference.JAPANESE))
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

    @Test
    fun appLanguageManagerResolvesTmdbAndFallbackCorrectly() {
        assertEquals("fr-FR", AppLanguageManager.resolveTmdbLanguage(AppLanguage.FRENCH, "en"))
        assertEquals("pt-BR", AppLanguageManager.resolveTmdbLanguage(AppLanguage.PORTUGUESE, "fr"))
        assertEquals("es-ES", AppLanguageManager.resolveTmdbLanguage(AppLanguage.AUTO, "es-MX"))
        assertEquals("en-US", AppLanguageManager.resolveTmdbLanguage(AppLanguage.AUTO, "nl"))
    }
}

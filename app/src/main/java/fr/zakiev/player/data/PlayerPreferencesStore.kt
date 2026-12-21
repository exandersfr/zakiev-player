package fr.zakiev.player.data

import android.content.Context
import fr.zakiev.player.util.AudioLanguagePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlayerPreferences(
    /**
     * false (default): two-finger pinch toggles automatically between Fit and 4-edge Fill (proportional zoom).
     * true: two-finger pinch zooms continuously and manually (100%..400%).
     */
    val manualZoomEnabled: Boolean = false,
    /**
     * Preferred audio track language when opening multi-audio videos (with VFF vs VFQ priority).
     */
    val preferredAudioLanguage: AudioLanguagePreference = AudioLanguagePreference.AUTO,
)

class PlayerPreferencesStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(load())
    val preferences: StateFlow<PlayerPreferences> = _preferences.asStateFlow()

    private fun load(): PlayerPreferences = PlayerPreferences(
        manualZoomEnabled = prefs.getBoolean(KEY_MANUAL_ZOOM_ENABLED, false),
        preferredAudioLanguage = AudioLanguagePreference.fromCode(
            prefs.getString(KEY_PREFERRED_AUDIO_LANG, AudioLanguagePreference.AUTO.code)
        ),
    )

    fun setManualZoomEnabled(enabled: Boolean) {
        if (_preferences.value.manualZoomEnabled == enabled) return
        prefs.edit().putBoolean(KEY_MANUAL_ZOOM_ENABLED, enabled).apply()
        _preferences.value = _preferences.value.copy(manualZoomEnabled = enabled)
    }

    fun setPreferredAudioLanguage(language: AudioLanguagePreference) {
        if (_preferences.value.preferredAudioLanguage == language) return
        prefs.edit().putString(KEY_PREFERRED_AUDIO_LANG, language.code).apply()
        _preferences.value = _preferences.value.copy(preferredAudioLanguage = language)
    }

    companion object {
        private const val PREFS_NAME = "zakiev_player_prefs"
        private const val KEY_MANUAL_ZOOM_ENABLED = "manual_zoom_enabled"
        private const val KEY_PREFERRED_AUDIO_LANG = "preferred_audio_lang"
    }
}

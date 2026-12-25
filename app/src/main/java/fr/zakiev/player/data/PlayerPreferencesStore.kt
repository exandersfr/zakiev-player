package fr.zakiev.player.data

import android.content.Context
import fr.zakiev.player.util.AppLanguage
import fr.zakiev.player.util.AppLanguageManager
import fr.zakiev.player.util.AudioLanguagePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class LibrarySortOrder(val code: String) {
    TITLE("title"),
    RECENT("recent"),
    RATING("rating"),
    YEAR("year");

    companion object {
        fun fromCode(raw: String?): LibrarySortOrder {
            val clean = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
            return entries.firstOrNull { it.code == clean } ?: TITLE
        }
    }
}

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
    /**
     * Manual UI language override (AUTO follows system locale).
     */
    val appLanguage: AppLanguage = AppLanguage.AUTO,
    /**
     * Automatically chain to the next episode when watching TV series.
     */
    val autoPlayNextEpisode: Boolean = true,
    /**
     * Automatically enter Picture-in-Picture when pressing Home during active playback.
     */
    val autoPipEnabled: Boolean = true,
    /**
     * Active sort order for local and remote catalogs.
     */
    val librarySortOrder: LibrarySortOrder = LibrarySortOrder.TITLE,
)

class PlayerPreferencesStore(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(load())
    val preferences: StateFlow<PlayerPreferences> = _preferences.asStateFlow()

    private fun load(): PlayerPreferences = PlayerPreferences(
        manualZoomEnabled = prefs.getBoolean(KEY_MANUAL_ZOOM_ENABLED, false),
        preferredAudioLanguage = AudioLanguagePreference.fromCode(
            prefs.getString(KEY_PREFERRED_AUDIO_LANG, AudioLanguagePreference.AUTO.code)
        ),
        appLanguage = AppLanguageManager.getSelectedLanguage(context),
        autoPlayNextEpisode = prefs.getBoolean(KEY_AUTO_PLAY_NEXT_EPISODE, true),
        autoPipEnabled = prefs.getBoolean(KEY_AUTO_PIP_ENABLED, true),
        librarySortOrder = LibrarySortOrder.fromCode(
            prefs.getString(KEY_LIBRARY_SORT_ORDER, LibrarySortOrder.TITLE.code)
        ),
    )

    fun refreshAppLanguageFromSystem() {
        val current = AppLanguageManager.getSelectedLanguage(context)
        if (_preferences.value.appLanguage != current) {
            _preferences.value = _preferences.value.copy(appLanguage = current)
        }
    }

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

    fun setAppLanguage(language: AppLanguage): Boolean {
        val changed = _preferences.value.appLanguage != language
        AppLanguageManager.applyLanguage(context, language)
        if (changed) {
            _preferences.value = _preferences.value.copy(appLanguage = language)
        }
        return changed
    }

    fun setAutoPlayNextEpisode(enabled: Boolean) {
        if (_preferences.value.autoPlayNextEpisode == enabled) return
        prefs.edit().putBoolean(KEY_AUTO_PLAY_NEXT_EPISODE, enabled).apply()
        _preferences.value = _preferences.value.copy(autoPlayNextEpisode = enabled)
    }

    fun setAutoPipEnabled(enabled: Boolean) {
        if (_preferences.value.autoPipEnabled == enabled) return
        prefs.edit().putBoolean(KEY_AUTO_PIP_ENABLED, enabled).apply()
        _preferences.value = _preferences.value.copy(autoPipEnabled = enabled)
    }

    fun setLibrarySortOrder(order: LibrarySortOrder) {
        if (_preferences.value.librarySortOrder == order) return
        prefs.edit().putString(KEY_LIBRARY_SORT_ORDER, order.code).apply()
        _preferences.value = _preferences.value.copy(librarySortOrder = order)
    }

    companion object {
        private const val PREFS_NAME = "zakiev_player_prefs"
        private const val KEY_MANUAL_ZOOM_ENABLED = "manual_zoom_enabled"
        private const val KEY_PREFERRED_AUDIO_LANG = "preferred_audio_lang"
        private const val KEY_AUTO_PLAY_NEXT_EPISODE = "auto_play_next_episode"
        private const val KEY_AUTO_PIP_ENABLED = "auto_pip_enabled"
        private const val KEY_LIBRARY_SORT_ORDER = "library_sort_order"
    }
}

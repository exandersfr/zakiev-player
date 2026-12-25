package fr.zakiev.player.data

import android.content.Context
import fr.zakiev.player.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Human-friendly discrete stops for the duration RangeSlider so users can accurately select
 * both short cutoffs (30 s, 1 min, 5 min, 15 min) and long upper bounds (2h, 4h, Illimité).
 */
data class DurationSliderStop(
    val durationMs: Long?, // null means "unlimited" (no upper bound)
    val label: String,
)

object DurationFilterSteps {
    val stops: List<DurationSliderStop> = listOf(
        DurationSliderStop(0L, "0 min"),
        DurationSliderStop(30_000L, "30 s"),
        DurationSliderStop(1L * 60_000L, "1 min"),
        DurationSliderStop(2L * 60_000L, "2 min"),
        DurationSliderStop(5L * 60_000L, "5 min"),
        DurationSliderStop(10L * 60_000L, "10 min"),
        DurationSliderStop(15L * 60_000L, "15 min"),
        DurationSliderStop(20L * 60_000L, "20 min"),
        DurationSliderStop(30L * 60_000L, "30 min"),
        DurationSliderStop(45L * 60_000L, "45 min"),
        DurationSliderStop(60L * 60_000L, "1 h"),
        DurationSliderStop(90L * 60_000L, "1 h 30"),
        DurationSliderStop(120L * 60_000L, "2 h"),
        DurationSliderStop(180L * 60_000L, "3 h"),
        DurationSliderStop(240L * 60_000L, "4 h"),
        DurationSliderStop(300L * 60_000L, "5 h"),
        DurationSliderStop(null, "Illimité"),
    )

    val lastIndex: Int get() = stops.lastIndex
    const val DEFAULT_MIN_INDEX: Int = 4 // 5 min
    val DEFAULT_MAX_INDEX: Int get() = stops.lastIndex // Illimité

    fun clampRange(minIndex: Int, maxIndex: Int): Pair<Int, Int> {
        val safeMin = minIndex.coerceIn(0, lastIndex - 1)
        val safeMax = maxIndex.coerceIn(safeMin + 1, lastIndex)
        return safeMin to safeMax
    }
}

data class DurationFilterConfig(
    val enabled: Boolean = true,
    val minStepIndex: Int = DurationFilterSteps.DEFAULT_MIN_INDEX,
    val maxStepIndex: Int = DurationFilterSteps.DEFAULT_MAX_INDEX,
    val onboardingCompleted: Boolean = false,
) {
    val minDurationMs: Long
        get() = DurationFilterSteps.stops.getOrNull(minStepIndex)?.durationMs ?: 0L

    val maxDurationMs: Long?
        get() = DurationFilterSteps.stops.getOrNull(maxStepIndex)?.durationMs

    val minLabel: String
        get() = DurationFilterSteps.stops.getOrNull(minStepIndex)?.label ?: "0 min"

    val maxLabel: String
        get() = DurationFilterSteps.stops.getOrNull(maxStepIndex)?.label ?: "Illimité"

    fun minLabel(context: Context): String {
        val stop = DurationFilterSteps.stops.getOrNull(minStepIndex) ?: return "0 min"
        return if (stop.durationMs == null) context.getString(R.string.duration_unlimited) else stop.label
    }

    fun maxLabel(context: Context): String {
        val stop = DurationFilterSteps.stops.getOrNull(maxStepIndex)
        return if (stop == null || stop.durationMs == null) context.getString(R.string.duration_unlimited) else stop.label
    }

    /**
     * Returns true if a local video with [durationMs] should be displayed.
     * Videos with unknown duration (`<= 0L`, e.g. some MKVs not indexed by Android MediaStore)
     * are always kept so full-length movies are never accidentally hidden.
     */
    fun matches(durationMs: Long): Boolean {
        if (!enabled) return true
        if (durationMs <= 0L) return true
        val minMs = minDurationMs
        if (minMs > 0L && durationMs < minMs) return false
        val maxMs = maxDurationMs
        if (maxMs != null && durationMs > maxMs) return false
        return true
    }

    fun summaryText(): String {
        if (!enabled) return "Filtre désactivé — toutes les vidéos du téléphone sont affichées."
        val hasMin = minDurationMs > 0L
        val hasMax = maxDurationMs != null
        return when {
            hasMin && hasMax -> "Affiche uniquement les vidéos entre $minLabel et $maxLabel."
            hasMin -> "Exclut les vidéos de moins de $minLabel (clips courts, TikToks, captures...)."
            hasMax -> "Exclut les vidéos de plus de $maxLabel."
            else -> "Aucune limite définie — toutes les durées sont affichées."
        }
    }

    fun summaryText(context: Context): String {
        if (!enabled) return context.getString(R.string.duration_summary_disabled)
        val hasMin = minDurationMs > 0L
        val hasMax = maxDurationMs != null
        val minTxt = minLabel(context)
        val maxTxt = maxLabel(context)
        return when {
            hasMin && hasMax -> context.getString(R.string.duration_summary_range, minTxt, maxTxt)
            hasMin -> context.getString(R.string.duration_summary_min, minTxt)
            hasMax -> context.getString(R.string.duration_summary_max, maxTxt)
            else -> context.getString(R.string.duration_summary_none)
        }
    }
}

class DurationFilterStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(load())
    val config: StateFlow<DurationFilterConfig> = _config.asStateFlow()

    private fun load(): DurationFilterConfig {
        val enabled = prefs.getBoolean(KEY_ENABLED, true)
        val rawMin = prefs.getInt(KEY_MIN_INDEX, DurationFilterSteps.DEFAULT_MIN_INDEX)
        val rawMax = prefs.getInt(KEY_MAX_INDEX, DurationFilterSteps.DEFAULT_MAX_INDEX)
        val (clampedMin, clampedMax) = DurationFilterSteps.clampRange(rawMin, rawMax)
        val done = prefs.getBoolean(KEY_ONBOARDING_DONE, false) || prefs.contains(KEY_ENABLED)
        return DurationFilterConfig(
            enabled = enabled,
            minStepIndex = clampedMin,
            maxStepIndex = clampedMax,
            onboardingCompleted = done,
        )
    }

    fun save(enabled: Boolean, minStepIndex: Int, maxStepIndex: Int, markOnboardingDone: Boolean = true) {
        val (safeMin, safeMax) = DurationFilterSteps.clampRange(minStepIndex, maxStepIndex)
        val done = markOnboardingDone || _config.value.onboardingCompleted
        prefs.edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putInt(KEY_MIN_INDEX, safeMin)
            .putInt(KEY_MAX_INDEX, safeMax)
            .putBoolean(KEY_ONBOARDING_DONE, done)
            .apply()
        _config.value = DurationFilterConfig(
            enabled = enabled,
            minStepIndex = safeMin,
            maxStepIndex = safeMax,
            onboardingCompleted = done,
        )
    }

    companion object {
        private const val PREFS_NAME = "zakiev_duration_filter_prefs"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_MIN_INDEX = "min_step_index"
        private const val KEY_MAX_INDEX = "max_step_index"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
    }
}

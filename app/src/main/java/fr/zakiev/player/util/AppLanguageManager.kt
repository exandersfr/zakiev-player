package fr.zakiev.player.util

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

enum class AppLanguage(
    val code: String,
    val nativeLabel: String,
    val tmdbLanguage: String,
) {
    AUTO("auto", "", ""),
    FRENCH("fr", "Français", "fr-FR"),
    ENGLISH("en", "English", "en-US"),
    SPANISH("es", "Español", "es-ES"),
    PORTUGUESE("pt", "Português", "pt-BR"),
    GERMAN("de", "Deutsch", "de-DE"),
    ITALIAN("it", "Italiano", "it-IT");

    companion object {
        fun fromCode(raw: String?): AppLanguage {
            val clean = raw?.trim()?.lowercase(Locale.ROOT)?.substringBefore('-')?.substringBefore('_').orEmpty()
            return entries.firstOrNull { it.code == clean } ?: AUTO
        }
    }
}

object AppLanguageManager {
    private const val PREFS_NAME = "zakiev_player_prefs"
    private const val KEY_APP_LANGUAGE = "app_language"
    private val initialSystemLocale: Locale = Locale.getDefault()

    @Volatile
    var activeLanguageCodeOverride: String? = null
        private set

    fun effectiveFormatLanguageCode(): String =
        activeLanguageCodeOverride ?: Locale.getDefault().language.lowercase(Locale.ROOT)

    fun resolveEffectiveCode(
        selected: AppLanguage,
        systemLanguage: String = Locale.getDefault().language,
    ): String {
        if (selected != AppLanguage.AUTO) return selected.code
        val cleanSys = systemLanguage.trim().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        return when (cleanSys) {
            "fr", "es", "pt", "de", "it" -> cleanSys
            else -> "en"
        }
    }

    fun resolveTmdbLanguage(
        selected: AppLanguage,
        systemLanguage: String = Locale.getDefault().language,
    ): String = when (resolveEffectiveCode(selected, systemLanguage)) {
        "fr" -> "fr-FR"
        "es" -> "es-ES"
        "pt" -> "pt-BR"
        "de" -> "de-DE"
        "it" -> "it-IT"
        else -> "en-US"
    }

    fun getSelectedLanguage(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sysLocales = runCatching {
                context.getSystemService(LocaleManager::class.java)?.applicationLocales
            }.getOrNull()
            if (sysLocales != null && !sysLocales.isEmpty) {
                val tag = sysLocales[0]?.language
                val matched = AppLanguage.fromCode(tag)
                if (matched != AppLanguage.AUTO) {
                    activeLanguageCodeOverride = matched.code
                    return matched
                }
            } else if (sysLocales != null && sysLocales.isEmpty) {
                // System per-app locale is explicitly set to default/auto.
                activeLanguageCodeOverride = null
                return AppLanguage.AUTO
            }
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val selected = AppLanguage.fromCode(prefs.getString(KEY_APP_LANGUAGE, AppLanguage.AUTO.code))
        activeLanguageCodeOverride = if (selected == AppLanguage.AUTO) null else selected.code
        return selected
    }

    fun applyLanguage(context: Context, language: AppLanguage) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_APP_LANGUAGE, language.code).apply()
        activeLanguageCodeOverride = if (language == AppLanguage.AUTO) null else language.code

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val lm = context.getSystemService(LocaleManager::class.java)
                lm?.applicationLocales = if (language == AppLanguage.AUTO) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(language.code)
                }
            }
        } else if (language == AppLanguage.AUTO) {
            Locale.setDefault(initialSystemLocale)
        }
    }

    fun wrapContext(base: Context): Context {
        // Android 13+ applies per-app locales automatically via LocaleManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return base
        }
        val prefs = base.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val selected = AppLanguage.fromCode(prefs.getString(KEY_APP_LANGUAGE, AppLanguage.AUTO.code))
        if (selected == AppLanguage.AUTO) {
            activeLanguageCodeOverride = null
            Locale.setDefault(initialSystemLocale)
            return base
        }
        activeLanguageCodeOverride = selected.code
        val locale = Locale.forLanguageTag(selected.code)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }

    fun effectiveLanguageCode(context: Context): String {
        val selected = getSelectedLanguage(context)
        val systemLang = context.resources.configuration.locales.let { list ->
            if (!list.isEmpty) list[0].language else Locale.getDefault().language
        }
        return resolveEffectiveCode(selected, systemLang)
    }

    fun effectiveTmdbLanguage(context: Context): String {
        val selected = getSelectedLanguage(context)
        val systemLang = context.resources.configuration.locales.let { list ->
            if (!list.isEmpty) list[0].language else Locale.getDefault().language
        }
        return resolveTmdbLanguage(selected, systemLang)
    }
}

package com.andreabozzali.scrollbreak

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import java.util.Locale

/**
 * The languages selectable inside the app.
 *
 * TO ADD A LANGUAGE takes three steps and nothing else:
 *  1. create `res/values-<tag>/strings.xml` with the translations;
 *  2. add an entry to this enum (write the label in the language itself, and
 *     keep it identical across every translation file: language names are
 *     not translated);
 *  3. add the tag to `res/xml/locales_config.xml`, so the language also
 *     shows up in Android's own per-app language picker.
 *
 * Everything else — the menu picker, saving, applying — follows on its own.
 */
enum class AppLanguage(val tag: String, @StringRes val labelRes: Int) {
    SYSTEM("system", R.string.language_system),
    ITALIAN("it", R.string.language_italian),
    ENGLISH("en", R.string.language_english),
    FRENCH("fr", R.string.language_french),
    SPANISH("es", R.string.language_spanish),
    GERMAN("de", R.string.language_german),
    ;

    companion object {
        fun fromTag(tag: String?): AppLanguage = entries.firstOrNull { it.tag == tag } ?: SYSTEM
    }
}

object LocaleHelper {

    /**
     * Applies the chosen language to the activity's context. With
     * [AppLanguage.SYSTEM] nothing is touched, so the system language keeps
     * applying — including Android's own per-app language picker.
     */
    fun wrap(context: Context, language: AppLanguage): Context {
        if (language == AppLanguage.SYSTEM) return context
        val locale = Locale.forLanguageTag(language.tag)
        Locale.setDefault(locale)
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(locale)
        return context.createConfigurationContext(configuration)
    }
}

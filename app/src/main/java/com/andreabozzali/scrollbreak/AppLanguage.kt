package com.andreabozzali.scrollbreak

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import java.util.Locale

/**
 * Lingue selezionabili dentro l'app.
 *
 * PER AGGIUNGERE UNA LINGUA servono tre passi, nessun altro:
 *  1. creare `res/values-<tag>/strings.xml` con le traduzioni;
 *  2. aggiungere qui una voce all'enum (l'etichetta va scritta nella lingua
 *     stessa, e va lasciata identica in tutti i file di traduzione: i nomi
 *     delle lingue non si traducono);
 *  3. aggiungere il tag in `res/xml/locales_config.xml`, così la lingua
 *     compare anche nel selettore di sistema di Android.
 *
 * Il resto — selettore nel menu, salvataggio, applicazione — funziona da sé.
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
     * Applica la lingua scelta al contesto dell'activity. Con [AppLanguage.SYSTEM] ("Sistema")
     * non si tocca nulla: così continua a valere la lingua di sistema, incluso
     * il selettore "Lingua dell'app" delle impostazioni Android.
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

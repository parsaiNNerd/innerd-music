package io.github.parsainnerd.musicplayer

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

enum class AppLanguage { SYSTEM, ENGLISH, PERSIAN }

/** The language shown for [choice] on a phone set to [systemLanguage]. Pure function. */
fun languageFor(choice: AppLanguage, systemLanguage: String): String = when (choice) {
    AppLanguage.ENGLISH -> "en"
    AppLanguage.PERSIAN -> "fa"
    AppLanguage.SYSTEM -> if (systemLanguage == "fa") "fa" else "en"
}

/** This context with the app's language and layout direction. */
fun Context.localized(): Context {
    val system = Resources.getSystem().configuration.locales[0]
    val language = languageFor(Settings(this).language, system.language)
    // The phone's own variant (such as en-GB) is kept when it is the same language.
    val locale = if (system.language == language) system else Locale.forLanguageTag(language)
    // Numbers and durations are formatted in the same language.
    Locale.setDefault(locale)
    val configuration = Configuration(resources.configuration)
    configuration.setLocale(locale)
    configuration.setLayoutDirection(locale)
    return createConfigurationContext(configuration)
}

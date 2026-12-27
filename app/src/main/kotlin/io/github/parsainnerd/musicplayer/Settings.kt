package io.github.parsainnerd.musicplayer

import android.content.Context
import io.github.parsainnerd.musicplayer.core.SortOrder

enum class AppTheme { SYSTEM, LIGHT, DARK }

/** Whether [theme] is dark while the phone itself is or is not. Pure function. */
fun isDark(theme: AppTheme, systemDark: Boolean): Boolean = when (theme) {
    AppTheme.SYSTEM -> systemDark
    AppTheme.LIGHT -> false
    AppTheme.DARK -> true
}

/** The settings, in a small preferences file. */
class Settings(context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // Earlier versions remembered the last sort of the list; it becomes the default.
    private val earlierSort = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    var theme: AppTheme
        get() = preferences.getString("theme", null)
            .let { name -> AppTheme.entries.firstOrNull { it.name == name } } ?: AppTheme.SYSTEM
        set(value) = preferences.edit().putString("theme", value.name).apply()

    var language: AppLanguage
        get() = preferences.getString("language", null)
            .let { name -> AppLanguage.entries.firstOrNull { it.name == name } } ?: AppLanguage.SYSTEM
        set(value) = preferences.edit().putString("language", value.name).apply()

    /** Names of the tabs turned off; a copy, as the stored set must not be changed. */
    var hiddenTabs: Set<String>
        get() = preferences.getStringSet("hidden_tabs", null)?.toSet() ?: emptySet()
        set(value) = preferences.edit().putStringSet("hidden_tabs", value).apply()

    var defaultSort: SortOrder
        get() = (preferences.getString("default_sort", null) ?: earlierSort.getString("sort", null))
            .let { name -> SortOrder.entries.firstOrNull { it.name == name } } ?: SortOrder.TITLE
        set(value) = preferences.edit().putString("default_sort", value.name).apply()
}

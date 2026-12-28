package io.github.parsainnerd.musicplayer

import android.content.Context
import android.content.SharedPreferences
import io.github.parsainnerd.musicplayer.playback.DEFAULT_REPLAY_SECONDS
import io.github.parsainnerd.musicplayer.playback.MAX_PITCH
import io.github.parsainnerd.musicplayer.playback.MAX_REPLAY_SECONDS
import io.github.parsainnerd.musicplayer.playback.MAX_SPEED
import io.github.parsainnerd.musicplayer.playback.MIN_SPEED
import io.github.parsainnerd.musicplayer.playback.NORMAL_PITCH
import io.github.parsainnerd.musicplayer.playback.NORMAL_SPEED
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

    /** Previous restarts the song from this many seconds on. */
    var replaySeconds: Int
        get() = preferences.getInt("replay_seconds", DEFAULT_REPLAY_SECONDS).coerceIn(0, MAX_REPLAY_SECONDS)
        set(value) = preferences.edit().putInt("replay_seconds", value).apply()

    var speedPercent: Int
        get() = preferences.getInt("speed_percent", NORMAL_SPEED).coerceIn(MIN_SPEED, MAX_SPEED)
        set(value) = preferences.edit().putInt("speed_percent", value).apply()

    var pitchSemitones: Int
        get() = preferences.getInt("pitch_semitones", NORMAL_PITCH).coerceIn(-MAX_PITCH, MAX_PITCH)
        set(value) = preferences.edit().putInt("pitch_semitones", value).apply()

    /** Calls [changed] after any setting changes, until the returned function is called. */
    fun watch(changed: () -> Unit): () -> Unit {
        // The preferences keep only a weak reference; the returned function holds it.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> changed() }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        return { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}

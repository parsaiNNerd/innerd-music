package io.github.parsainnerd.musicplayer

import android.content.Context
import android.content.SharedPreferences
import io.github.parsainnerd.musicplayer.core.SortOrder
import io.github.parsainnerd.musicplayer.playback.BuiltInPreset
import io.github.parsainnerd.musicplayer.playback.DEFAULT_REPLAY_SECONDS
import io.github.parsainnerd.musicplayer.playback.DEFAULT_STRENGTH
import io.github.parsainnerd.musicplayer.playback.MAX_CROSSFADE_SECONDS
import io.github.parsainnerd.musicplayer.playback.EffectSetting
import io.github.parsainnerd.musicplayer.playback.MAX_PITCH
import io.github.parsainnerd.musicplayer.playback.MAX_REPLAY_SECONDS
import io.github.parsainnerd.musicplayer.playback.MAX_SPEED
import io.github.parsainnerd.musicplayer.playback.MIN_SPEED
import io.github.parsainnerd.musicplayer.playback.NORMAL_PITCH
import io.github.parsainnerd.musicplayer.playback.NORMAL_SPEED
import io.github.parsainnerd.musicplayer.playback.SoundState
import io.github.parsainnerd.musicplayer.playback.SoundValues
import io.github.parsainnerd.musicplayer.playback.UserPreset
import io.github.parsainnerd.musicplayer.playback.decodeBands
import io.github.parsainnerd.musicplayer.playback.decodePresets
import io.github.parsainnerd.musicplayer.playback.encodeBands
import io.github.parsainnerd.musicplayer.playback.encodePresets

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

    /** 0 is off: songs follow each other without a gap. */
    var crossfadeSeconds: Int
        get() = preferences.getInt("crossfade_seconds", 0).coerceIn(0, MAX_CROSSFADE_SECONDS)
        set(value) = preferences.edit().putInt("crossfade_seconds", value).apply()

    /** Saved in one step, so a watcher never sees half a preset. */
    var sound: SoundState
        get() {
            fun effect(name: String) = EffectSetting(
                preferences.getBoolean("${name}_on", false),
                preferences.getInt("${name}_strength", DEFAULT_STRENGTH).coerceIn(0, 100),
            )
            return SoundState(
                enabled = preferences.getBoolean("eq_on", true),
                values = SoundValues(
                    bands = decodeBands(preferences.getString("eq_bands", null)),
                    bass = effect("bass"),
                    virtualizer = effect("virtualizer"),
                    loudness = effect("loudness"),
                    speedPercent = preferences.getInt("speed_percent", NORMAL_SPEED).coerceIn(MIN_SPEED, MAX_SPEED),
                    pitchSemitones = preferences.getInt("pitch_semitones", NORMAL_PITCH)
                        .coerceIn(-MAX_PITCH, MAX_PITCH),
                    clearVoice = preferences.getBoolean("clear_voice", false),
                ),
                selection = preferences.getString("eq_selection", null)
                    ?: BuiltInPreset.FLAT.name,
                customBands = decodeBands(preferences.getString("eq_custom", null)),
            )
        }
        set(value) {
            val editor = preferences.edit()
            fun effect(name: String, setting: EffectSetting) {
                editor.putBoolean("${name}_on", setting.on).putInt("${name}_strength", setting.strength)
            }
            effect("bass", value.values.bass)
            effect("virtualizer", value.values.virtualizer)
            effect("loudness", value.values.loudness)
            editor.putBoolean("eq_on", value.enabled)
                .putBoolean("clear_voice", value.values.clearVoice)
                .putString("eq_bands", encodeBands(value.values.bands))
                .putInt("speed_percent", value.values.speedPercent)
                .putInt("pitch_semitones", value.values.pitchSemitones)
                .putString("eq_selection", value.selection)
                .putString("eq_custom", encodeBands(value.customBands))
                .apply()
        }

    var soundPresets: List<UserPreset>
        get() = decodePresets(preferences.getString("eq_presets", null))
        set(value) = preferences.edit().putString("eq_presets", encodePresets(value)).apply()

    /** Calls [changed] after any setting changes, until the returned function is called. */
    fun watch(changed: () -> Unit): () -> Unit {
        // The preferences keep only a weak reference; the returned function holds it.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> changed() }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        return { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}

package io.github.parsainnerd.musicplayer.playback

/** Length of the fade before the timer pauses. */
const val SLEEP_FADE_MS = 4_000L
private const val FADE_STEP_MS = 200L

/** Timer choices besides a number of minutes. */
const val SLEEP_OFF = 0
const val SLEEP_END_OF_SONG = -1

/** [choice] is minutes, [SLEEP_OFF] or [SLEEP_END_OF_SONG]. [deadline] is set for minutes only. */
data class SleepState(val choice: Int = SLEEP_OFF, val deadline: Long = 0L) {
    val active get() = choice != SLEEP_OFF
    val endOfSong get() = choice == SLEEP_END_OF_SONG

    /** Minutes left, rounded up. */
    fun minutesLeft(now: Long): Long = ((deadline - now).coerceAtLeast(0L) + 59_999L) / 60_000L
}

/** What the player should do now. [delayMs] is when to ask again; null for never. */
data class SleepStep(val pause: Boolean, val volume: Float, val delayMs: Long?)

/**
 * The sleep timer's decisions, without Android. Times are milliseconds of a clock
 * that keeps running while the phone sleeps.
 */
class SleepTimer {
    var state = SleepState()
        private set

    fun choose(choice: Int, now: Long) {
        state = when {
            choice > 0 -> SleepState(choice, now + choice * 60_000L)
            choice == SLEEP_END_OF_SONG -> SleepState(SLEEP_END_OF_SONG)
            else -> SleepState()
        }
    }

    fun step(now: Long, playing: Boolean): SleepStep {
        if (state.choice <= 0) return SleepStep(pause = false, volume = 1f, delayMs = null)
        val left = state.deadline - now
        return when {
            left <= 0 -> {
                state = SleepState()
                SleepStep(pause = true, volume = 1f, delayMs = null)
            }
            left > SLEEP_FADE_MS -> SleepStep(false, 1f, left - SLEEP_FADE_MS)
            playing -> SleepStep(false, left.toFloat() / SLEEP_FADE_MS, minOf(FADE_STEP_MS, left))
            else -> SleepStep(false, 1f, left)
        }
    }

    /**
     * Someone pressed play. A time that ran out while paused is dropped, so it does
     * not stop the music just started. Returns true when the state changed.
     */
    fun onPlayPressed(now: Long): Boolean = clearIf(state.choice > 0 && now >= state.deadline)

    /** The awaited song ended, with any repeat mode. Returns true when the state changed. */
    fun onSongEnded(): Boolean = clearIf(state.endOfSong)

    private fun clearIf(condition: Boolean): Boolean {
        if (condition) state = SleepState()
        return condition
    }
}

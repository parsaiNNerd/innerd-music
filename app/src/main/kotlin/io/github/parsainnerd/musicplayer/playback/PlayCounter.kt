package io.github.parsainnerd.musicplayer.playback

private const val COUNT_AFTER_MS = 10_000L

/** [count] means record a play now; [delayMs] is when to ask again. */
data class CountStep(val count: Boolean, val delayMs: Long?)

/**
 * A song counts as played after 10 seconds of actual playback, or half of a song
 * shorter than 20 seconds. Pauses do not add up; skipped songs never get there.
 */
class PlayCounter {
    private var played = 0L
    private var since: Long? = null
    private var counted = false

    fun newSong() {
        played = 0L
        since = null
        counted = false
    }

    fun update(now: Long, playing: Boolean, durationMs: Long): CountStep {
        since?.let { played += now - it }
        since = if (playing) now else null
        if (counted) return CountStep(false, null)
        val needed = if (durationMs > 0) (durationMs / 2).coerceIn(1L, COUNT_AFTER_MS) else COUNT_AFTER_MS
        if (played >= needed) {
            counted = true
            return CountStep(true, null)
        }
        return CountStep(false, if (playing) needed - played else null)
    }
}

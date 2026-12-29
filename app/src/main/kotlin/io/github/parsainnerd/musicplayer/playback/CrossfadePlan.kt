package io.github.parsainnerd.musicplayer.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

const val MAX_CROSSFADE_SECONDS = 12

/** How long before the fade the outgoing song's second player is made ready. */
private const val PREPARE_AHEAD_MS = 4_000L

/** Later than this past its start, a fade is left out: the listener seeked there. */
private const val LATE_MS = 500L
private const val SHORTEST_FADE_MS = 500L

/**
 * The fade's length as time in the song. The chosen seconds are listening time, so they
 * cover more of the song at higher speed. At most half of either song; 0 means no fade.
 * [nextDurationMs] is 0 or less when unknown.
 */
fun fadeWindowMs(seconds: Int, speed: Float, durationMs: Long, nextDurationMs: Long): Long {
    if (seconds <= 0 || durationMs <= 0) return 0
    var window = minOf((seconds * 1000 * speed).toLong(), durationMs / 2)
    if (nextDurationMs > 0) window = minOf(window, nextDurationMs / 2)
    return if (window < SHORTEST_FADE_MS) 0 else window
}

/** [hasOtherNext] is false for the last song, and for a queue of one with repeat all. */
fun mayCrossfade(repeatOne: Boolean, hasOtherNext: Boolean, stopsAtEndOfSong: Boolean): Boolean =
    !repeatOne && hasOtherNext && !stopsAtEndOfSong

sealed interface FadeStep {
    /** Nothing to do for this song. */
    data object None : FadeStep

    /** Look again after [delayMs] of real time; [prepare] the second player first. */
    data class Wait(val delayMs: Long, val prepare: Boolean) : FadeStep

    data object Start : FadeStep
}

/** What to do at [positionMs] of a song whose last [windowMs] fade into the next one. */
fun fadeStep(positionMs: Long, durationMs: Long, windowMs: Long, speed: Float): FadeStep {
    if (windowMs <= 0 || speed <= 0f) return FadeStep.None
    val start = durationMs - windowMs
    fun real(songMs: Long) = (songMs / speed).toLong().coerceAtLeast(10L)
    val ahead = start - (PREPARE_AHEAD_MS * speed).toLong()
    return when {
        positionMs < ahead -> FadeStep.Wait(real(ahead - positionMs), prepare = false)
        positionMs < start -> FadeStep.Wait(real(start - positionMs), prepare = true)
        positionMs <= start + (LATE_MS * speed).toLong() && positionMs < durationMs -> FadeStep.Start
        else -> FadeStep.None
    }
}

/** Equal power, so the loudness holds steady across the fade. [progress] is 0 to 1. */
fun fadeInGain(progress: Float): Float = sin(progress.coerceIn(0f, 1f) * PI / 2).toFloat()

fun fadeOutGain(progress: Float): Float = cos(progress.coerceIn(0f, 1f) * PI / 2).toFloat().coerceAtLeast(0f)

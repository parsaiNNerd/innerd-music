package io.github.parsainnerd.musicplayer.playback

const val DEFAULT_REPLAY_SECONDS = 5
const val MAX_REPLAY_SECONDS = 30

enum class PreviousAction { PREVIOUS_SONG, RESTART_SONG }

/**
 * What the previous button does. Before the threshold it goes to the previous song; at or
 * after it, the current song starts again. With nothing before the current song it can
 * only start again. A threshold of 0 always starts again. Pure function.
 */
fun previousAction(positionMs: Long, thresholdSeconds: Int, hasPrevious: Boolean): PreviousAction =
    if (hasPrevious && positionMs.coerceAtLeast(0L) < thresholdSeconds * 1000L) {
        PreviousAction.PREVIOUS_SONG
    } else {
        PreviousAction.RESTART_SONG
    }

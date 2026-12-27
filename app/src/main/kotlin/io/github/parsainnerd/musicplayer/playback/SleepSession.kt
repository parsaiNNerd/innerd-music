package io.github.parsainnerd.musicplayer.playback

import android.os.Bundle

/** How the screen and [PlaybackService] talk about the sleep timer. */
internal const val SLEEP_COMMAND = "io.github.parsainnerd.musicplayer.SLEEP_TIMER"
internal const val SLEEP_CHOICE = "sleepChoice"
private const val SLEEP_DEADLINE = "sleepDeadline"

internal fun SleepState.toBundle() = Bundle().also {
    it.putInt(SLEEP_CHOICE, choice)
    it.putLong(SLEEP_DEADLINE, deadline)
}

internal fun Bundle.toSleepState() = SleepState(getInt(SLEEP_CHOICE, SLEEP_OFF), getLong(SLEEP_DEADLINE))

/** Adds one song to the queue; the service keeps its place when shuffling. */
internal const val QUEUE_COMMAND = "io.github.parsainnerd.musicplayer.QUEUE"
internal const val QUEUE_NEXT = "next"

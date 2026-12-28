package io.github.parsainnerd.musicplayer.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviousRuleTest {
    private fun press(positionMs: Long, seconds: Int = 5, hasPrevious: Boolean = true) =
        previousAction(positionMs, seconds, hasPrevious)

    @Test
    fun beforeTheThresholdGoesToThePreviousSong() {
        assertEquals(PreviousAction.PREVIOUS_SONG, press(0))
        assertEquals(PreviousAction.PREVIOUS_SONG, press(4_999))
    }

    @Test
    fun atAndAfterTheThresholdRestarts() {
        assertEquals(PreviousAction.RESTART_SONG, press(5_000))
        assertEquals(PreviousAction.RESTART_SONG, press(5_001))
        assertEquals(PreviousAction.RESTART_SONG, press(200_000))
    }

    @Test
    fun zeroSecondsAlwaysRestarts() {
        assertEquals(PreviousAction.RESTART_SONG, press(0, seconds = 0))
        assertEquals(PreviousAction.RESTART_SONG, press(1, seconds = 0))
    }

    @Test
    fun theLongestThreshold() {
        assertEquals(PreviousAction.PREVIOUS_SONG, press(29_999, MAX_REPLAY_SECONDS))
        assertEquals(PreviousAction.RESTART_SONG, press(30_000, MAX_REPLAY_SECONDS))
    }

    @Test
    fun withoutAPreviousSongItRestarts() {
        assertEquals(PreviousAction.RESTART_SONG, press(1_000, hasPrevious = false))
    }

    @Test
    fun seekingBackUnderTheThresholdGoesBackAgain() {
        assertEquals(PreviousAction.RESTART_SONG, press(60_000))
        assertEquals(PreviousAction.PREVIOUS_SONG, press(2_000))
    }
}

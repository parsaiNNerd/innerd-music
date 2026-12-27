package io.github.parsainnerd.musicplayer.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {
    private val timer = SleepTimer()
    private val idle = SleepStep(pause = false, volume = 1f, delayMs = null)

    @Test
    fun setSchedulesTheFadeOnce() {
        timer.choose(5, now = 1_000)
        assertEquals(SleepState(5, 301_000), timer.state)
        assertEquals(SleepStep(false, 1f, 300_000 - SLEEP_FADE_MS), timer.step(1_000, playing = true))
    }

    @Test
    fun cancelStopsTheTimerAndRestoresVolume() {
        timer.choose(5, 0)
        timer.step(299_000, playing = true)
        timer.choose(SLEEP_OFF, 299_000)
        assertFalse(timer.state.active)
        assertEquals(idle, timer.step(400_000, playing = true))
    }

    @Test
    fun changeReplacesTheDeadline() {
        timer.choose(5, 0)
        timer.choose(30, 60_000)
        assertEquals(SleepState(30, 1_860_000), timer.state)
        assertFalse(timer.step(300_000, playing = true).pause)
    }

    @Test
    fun fadesThenPausesOnce() {
        timer.choose(5, 0)
        assertEquals(SleepStep(false, 0.5f, 200), timer.step(298_000, playing = true))
        assertEquals(SleepStep(true, 1f, null), timer.step(300_000, playing = true))
        assertEquals(idle, timer.step(300_001, playing = false))
    }

    @Test
    fun expiresWhilePausedWithoutFading() {
        timer.choose(5, 0)
        assertEquals(SleepStep(false, 1f, 2_000), timer.step(298_000, playing = false))
        assertTrue(timer.step(300_000, playing = false).pause)
        assertFalse(timer.state.active)
    }

    @Test
    fun latePlayPressIsNotStopped() {
        timer.choose(5, 0)
        assertFalse(timer.onPlayPressed(100_000))
        assertTrue(timer.onPlayPressed(900_000))
        assertEquals(idle, timer.step(900_000, playing = true))
    }

    @Test
    fun endOfSongWaitsForTheSongNotTheClock() {
        timer.choose(SLEEP_END_OF_SONG, 0)
        assertTrue(timer.state.endOfSong)
        assertEquals(idle, timer.step(10_000_000, playing = true))
        assertFalse(timer.onPlayPressed(10_000_000))
        // Repeat modes do not matter: the first song end finishes the timer.
        assertTrue(timer.onSongEnded())
        assertFalse(timer.state.endOfSong)
        assertFalse(timer.onSongEnded())
    }

    @Test
    fun songEndsLeaveMinuteTimersRunning() {
        timer.choose(10, 0)
        assertFalse(timer.onSongEnded())
        assertEquals(10, timer.state.choice)
        assertNull(timer.step(600_000, playing = true).delayMs)
    }

    @Test
    fun minutesLeftRoundsUp() {
        timer.choose(5, 0)
        assertEquals(5, timer.state.minutesLeft(1))
        assertEquals(1, timer.state.minutesLeft(299_999))
        assertEquals(0, timer.state.minutesLeft(300_000))
    }
}

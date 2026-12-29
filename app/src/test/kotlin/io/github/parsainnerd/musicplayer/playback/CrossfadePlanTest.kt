package io.github.parsainnerd.musicplayer.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossfadePlanTest {
    @Test
    fun windowFollowsSecondsSpeedAndSongLengths() {
        assertEquals(0L, fadeWindowMs(0, 1f, 200_000, 200_000))
        assertEquals(6_000L, fadeWindowMs(6, 1f, 200_000, 200_000))
        assertEquals(12_000L, fadeWindowMs(6, 2f, 200_000, 200_000))
        assertEquals(5_000L, fadeWindowMs(12, 1f, 10_000, 200_000))
        assertEquals(2_000L, fadeWindowMs(12, 1f, 200_000, 4_000))
        assertEquals(12_000L, fadeWindowMs(12, 1f, 200_000, 0))
        assertEquals(0L, fadeWindowMs(5, 1f, 800, 200_000))
    }

    @Test
    fun notIntoItselfNotWithRepeatOneNotBeforeASleepStop() {
        assertTrue(mayCrossfade(repeatOne = false, hasOtherNext = true, stopsAtEndOfSong = false))
        assertFalse(mayCrossfade(repeatOne = true, hasOtherNext = true, stopsAtEndOfSong = false))
        assertFalse(mayCrossfade(repeatOne = false, hasOtherNext = false, stopsAtEndOfSong = false))
        assertFalse(mayCrossfade(repeatOne = false, hasOtherNext = true, stopsAtEndOfSong = true))
    }

    @Test
    fun waitsPreparesThenStarts() {
        // A 100 s song with a 5 s fade: it starts at 95 s, made ready from 91 s.
        assertEquals(FadeStep.Wait(91_000, false), fadeStep(0, 100_000, 5_000, 1f))
        assertEquals(FadeStep.Wait(3_000, true), fadeStep(92_000, 100_000, 5_000, 1f))
        assertEquals(FadeStep.Start, fadeStep(95_000, 100_000, 5_000, 1f))
        assertEquals(FadeStep.Start, fadeStep(95_500, 100_000, 5_000, 1f))
    }

    @Test
    fun seekingIntoTheEndLeavesTheFadeOut() {
        assertEquals(FadeStep.None, fadeStep(97_000, 100_000, 5_000, 1f))
        assertEquals(FadeStep.None, fadeStep(0, 100_000, 0, 1f))
    }

    @Test
    fun waitsAreRealTimeAtOtherSpeeds() {
        assertEquals(FadeStep.Wait(41_000, false), fadeStep(0, 100_000, 10_000, 2f))
    }

    @Test
    fun gainsKeepThePowerSteady() {
        assertEquals(0f, fadeInGain(0f), 0.001f)
        assertEquals(1f, fadeOutGain(0f), 0.001f)
        assertEquals(1f, fadeInGain(1f), 0.001f)
        assertEquals(0f, fadeOutGain(1f), 0.001f)
        for (step in 0..10) {
            val into = fadeInGain(step / 10f)
            val out = fadeOutGain(step / 10f)
            assertEquals(1f, into * into + out * out, 0.001f)
        }
    }
}

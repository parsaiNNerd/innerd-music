package io.github.parsainnerd.musicplayer.playback

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayCounterTest {
    private val counter = PlayCounter()

    @Test
    fun countsOnceAfterTenSecondsOfPlaying() {
        assertEquals(CountStep(false, 10_000), counter.update(0, true, 200_000))
        assertEquals(CountStep(false, null), counter.update(4_000, false, 200_000))
        assertEquals(CountStep(false, 6_000), counter.update(60_000, true, 200_000))
        assertEquals(CountStep(true, null), counter.update(66_000, true, 200_000))
        assertEquals(CountStep(false, null), counter.update(90_000, true, 200_000))
    }

    @Test
    fun aSkippedSongDoesNotCountAndShortOnesNeedHalf() {
        counter.update(0, true, 200_000)
        counter.newSong()
        assertEquals(CountStep(false, 3_000), counter.update(3_000, true, 6_000))
        assertEquals(CountStep(true, null), counter.update(6_000, true, 6_000))
    }

    @Test
    fun playNextKeepsItsPlaceInTheShuffledOrder() {
        assertArrayEquals(intArrayOf(3, 1, 2, 0), insertIntoOrder(listOf(2, 1, 0), 1, 2, true))
        assertArrayEquals(intArrayOf(2, 0, 1, 3), insertIntoOrder(listOf(2, 0, 1), 0, 3, false))
    }
}

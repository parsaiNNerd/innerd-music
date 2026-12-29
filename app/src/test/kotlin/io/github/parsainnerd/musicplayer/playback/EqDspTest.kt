package io.github.parsainnerd.musicplayer.playback

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EqDspTest {
    private val rate = 44_100

    private fun sine(hertz: Int, amplitude: Double): ShortArray =
        ShortArray(rate) { (amplitude * sin(2 * PI * hertz * it / rate)).toInt().toShort() }

    private fun run(
        input: ShortArray,
        gains: List<Int>,
        start: List<Int> = gains,
        voice: Boolean = false,
    ): ShortArray {
        fun buffer() = ByteBuffer.allocate(input.size * 2).order(ByteOrder.nativeOrder())
        val from = buffer()
        input.forEach { from.putShort(it) }
        from.flip()
        val to = buffer()
        EqDsp(rate, 1, start, voice).process(from, to, gains, voice)
        to.flip()
        return ShortArray(input.size) { to.short }
    }

    private fun level(samples: ShortArray): Double {
        val settled = samples.drop(samples.size / 2)
        return sqrt(settled.sumOf { it.toDouble() * it } / settled.size)
    }

    private fun change(hertz: Int, gains: List<Int>): Double {
        val input = sine(hertz, 3000.0)
        return 20 * log10(level(run(input, gains)) / level(input))
    }

    @Test
    fun flatLeavesTheSoundAlone() {
        val input = sine(1000, 32000.0)
        assertArrayEquals(input, run(input, FLAT_BANDS))
    }

    @Test
    fun eachBandBoostsAndCutsItsOwnFrequency() {
        BAND_FREQUENCIES.forEachIndexed { band, hertz ->
            val up = FLAT_BANDS.toMutableList().also { it[band] = 12 }
            assertEquals(12.0, change(hertz, up), 0.5)
            assertEquals(-12.0, change(hertz, up.map { -it }), 0.5)
        }
    }

    @Test
    fun aBoostOfFullScaleSoundDoesNotWrapAround() {
        val output = run(sine(60, 32767.0), listOf(12, 12, 12, 12, 12))
        val jumps = (1 until output.size).maxOf { abs(output[it] - output[it - 1]) }
        assertTrue(jumps < 2000)
    }

    @Test
    fun aChangedGainGlidesToItsTarget() {
        val input = sine(910, 3000.0)
        val output = run(input, listOf(0, 0, 6, 0, 0), start = FLAT_BANDS)
        assertEquals(6.0, 20 * log10(level(output) / level(input)), 0.5)
    }

    @Test
    fun clearVoiceLiftsVoicesAndLowersBoomAndHarshness() {
        fun voiced(hertz: Int): Double {
            val input = sine(hertz, 3000.0)
            return 20 * log10(level(run(input, FLAT_BANDS, voice = true)) / level(input))
        }
        assertTrue(voiced(1500) > 3.0)
        assertTrue(voiced(3000) > 2.0)
        assertTrue(voiced(100) < -1.5)
        assertTrue(voiced(9000) < -1.0)
    }

    @Test
    fun clearVoiceWithFullBoostDoesNotWrapAround() {
        val output = run(sine(1500, 32767.0), listOf(12, 12, 12, 12, 12), voice = true)
        val jumps = (1 until output.size).maxOf { abs(output[it] - output[it - 1]) }
        // A wrapped sample would jump by about the whole range (65000).
        assertTrue(jumps < 30000)
    }
}

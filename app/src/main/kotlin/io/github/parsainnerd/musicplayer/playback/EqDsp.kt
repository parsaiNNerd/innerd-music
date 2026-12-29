package io.github.parsainnerd.musicplayer.playback

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private const val BLOCK_FRAMES = 256
// Per block, so a moved slider glides instead of clicking.
private const val GAIN_STEP = 0.5
private const val Q = 0.9
private const val CEILING = 32767.0

/**
 * The five bands and the clear voice filters, all peaking, on 16-bit PCM, followed by a limiter so that boosts never clip.
 * One instance per audio format; used by the playback thread only.
 */
class EqDsp(
    private val sampleRate: Int,
    private val channels: Int,
    gains: List<Int>,
    clearVoice: Boolean = false,
) {
    private val own = BAND_FREQUENCIES.size
    private val bands = own + CLEAR_VOICE_FILTERS.size
    private val current = DoubleArray(bands) { wanted(it, gains, clearVoice) }
    // b0, b1, b2, a1, a2 of each band.
    private val coefficients = Array(bands) { DoubleArray(5) }
    private val state1 = Array(bands) { DoubleArray(channels) }
    private val state2 = Array(bands) { DoubleArray(channels) }
    private val frame = DoubleArray(channels)
    private val release = 1.0 - exp(-1.0 / (0.2 * sampleRate))
    private var limit = 1.0

    init {
        for (band in 0 until bands) design(band)
    }

    private fun wanted(filter: Int, gains: List<Int>, clearVoice: Boolean): Double = when {
        filter < own -> gains[filter].toDouble()
        clearVoice -> CLEAR_VOICE_FILTERS[filter - own].gainDb.toDouble()
        else -> 0.0
    }

    /** RBJ peaking filter. A band too close to half the sample rate is left out. */
    private fun design(band: Int) {
        val c = coefficients[band]
        val frequency = if (band < own) BAND_FREQUENCIES[band] else CLEAR_VOICE_FILTERS[band - own].hertz
        val q = if (band < own) Q else CLEAR_VOICE_FILTERS[band - own].q
        if (current[band] == 0.0 || frequency >= sampleRate * 0.45) {
            c[0] = 1.0
            for (i in 1..4) c[i] = 0.0
            state1[band].fill(0.0)
            state2[band].fill(0.0)
            return
        }
        val a = 10.0.pow(current[band] / 40)
        val w = 2 * PI * frequency / sampleRate
        val alpha = sin(w) / (2 * q)
        val a0 = 1 + alpha / a
        c[0] = (1 + alpha * a) / a0
        c[1] = -2 * cos(w) / a0
        c[2] = (1 - alpha * a) / a0
        c[3] = c[1]
        c[4] = (1 - alpha / a) / a0
    }

    /** Reads all whole frames of [input] and writes as many to [output]. */
    fun process(input: ByteBuffer, output: ByteBuffer, target: List<Int>, clearVoice: Boolean = false) {
        var frames = input.remaining() / (2 * channels)
        while (frames > 0) {
            val count = minOf(frames, BLOCK_FRAMES)
            var flat = limit > 0.9999
            for (band in 0 until bands) {
                val wanted = wanted(band, target, clearVoice)
                if (current[band] != wanted) {
                    current[band] += (wanted - current[band]).coerceIn(-GAIN_STEP, GAIN_STEP)
                    design(band)
                }
                if (current[band] != 0.0) flat = false
            }
            if (flat) {
                // Untouched, bit for bit.
                repeat(count * channels) { output.putShort(input.short) }
            } else {
                repeat(count) { processFrame(input, output) }
            }
            frames -= count
        }
    }

    private fun processFrame(input: ByteBuffer, output: ByteBuffer) {
        var peak = 0.0
        for (channel in 0 until channels) {
            var x = input.short.toDouble()
            for (band in 0 until bands) {
                if (current[band] == 0.0) continue
                val c = coefficients[band]
                val y = c[0] * x + state1[band][channel]
                state1[band][channel] = c[1] * x - c[3] * y + state2[band][channel]
                state2[band][channel] = c[2] * x - c[4] * y
                x = y
            }
            frame[channel] = x
            peak = maxOf(peak, abs(x))
        }
        // All channels together, so the stereo image does not move.
        limit = if (peak * limit > CEILING) CEILING / peak else limit + (1.0 - limit) * release
        for (channel in 0 until channels) {
            output.putShort((frame[channel] * limit).roundToInt().coerceIn(-32768, 32767).toShort())
        }
    }
}

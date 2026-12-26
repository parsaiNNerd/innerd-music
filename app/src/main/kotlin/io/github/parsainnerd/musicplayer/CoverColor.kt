package io.github.parsainnerd.musicplayer

import kotlin.math.roundToInt

private const val HUES = 12

/**
 * The main colour of a cover, as opaque ARGB, from a handful of its pixels.
 * Vivid pixels win over grey ones; a grey cover gives its average. Pure function.
 */
fun coverColor(pixels: IntArray): Int {
    val weight = FloatArray(HUES)
    val red = FloatArray(HUES)
    val green = FloatArray(HUES)
    val blue = FloatArray(HUES)
    var allRed = 0L
    var allGreen = 0L
    var allBlue = 0L
    for (pixel in pixels) {
        val r = pixel shr 16 and 0xFF
        val g = pixel shr 8 and 0xFF
        val b = pixel and 0xFF
        allRed += r
        allGreen += g
        allBlue += b
        val high = maxOf(r, g, b)
        val range = high - minOf(r, g, b)
        // Near-black and near-grey pixels have no useful hue.
        if (high < 40 || range < 30) continue
        val hue = when (high) {
            r -> (g - b).toFloat() / range
            g -> (b - r).toFloat() / range + 2f
            else -> (r - g).toFloat() / range + 4f
        }
        val bin = (((hue + 6f) % 6f) * (HUES / 6)).toInt().coerceIn(0, HUES - 1)
        val vivid = range / 255f
        weight[bin] += vivid
        red[bin] += r * vivid
        green[bin] += g * vivid
        blue[bin] += b * vivid
    }
    var best = 0
    for (bin in 1 until HUES) if (weight[bin] > weight[best]) best = bin
    val count = pixels.size.coerceAtLeast(1)
    // A few coloured specks should not decide the tint of a grey cover.
    return if (weight[best] > count * 0.02f) {
        opaque(red[best] / weight[best], green[best] / weight[best], blue[best] / weight[best])
    } else {
        opaque((allRed / count).toFloat(), (allGreen / count).toFloat(), (allBlue / count).toFloat())
    }
}

private fun opaque(red: Float, green: Float, blue: Float): Int =
    (0xFF shl 24) or (red.roundToInt() shl 16) or (green.roundToInt() shl 8) or blue.roundToInt()

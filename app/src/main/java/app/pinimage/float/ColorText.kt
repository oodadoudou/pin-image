package app.pinimage.float

import kotlin.math.roundToInt

fun hexOf(color: Int): String = "#%06X".format(color and 0xFFFFFF)

/** Hue in degrees, saturation and brightness in percent, the way drawing apps show them. */
fun hsvOf(color: Int): Triple<Int, Int, Int> {
    val r = (color shr 16 and 255) / 255f
    val g = (color shr 8 and 255) / 255f
    val b = (color and 255) / 255f
    val high = maxOf(r, g, b)
    val span = high - minOf(r, g, b)
    val hue = when {
        span == 0f -> 0f
        high == r -> 60 * ((g - b) / span)
        high == g -> 60 * ((b - r) / span + 2)
        else -> 60 * ((r - g) / span + 4)
    }
    return Triple(((hue.roundToInt() % 360) + 360) % 360, if (high == 0f) 0 else (span / high * 100).roundToInt(), (high * 100).roundToInt())
}

/** The mean of a few neighbouring pixels: one alone is often only noise. Clear pixels do not count. */
fun meanColor(pixels: IntArray): Int? {
    val solid = pixels.filter { it ushr 24 > 127 }
    if (solid.isEmpty()) return null
    fun mean(shift: Int) = solid.sumOf { it shr shift and 255 }.toFloat().div(solid.size).roundToInt()
    return (0xFF shl 24) or (mean(16) shl 16) or (mean(8) shl 8) or mean(0)
}

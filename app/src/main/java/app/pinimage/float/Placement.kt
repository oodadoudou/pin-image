package app.pinimage.float

import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Box(val x: Int, val y: Int, val width: Int, val height: Int)

/** Below the pin when there is room, else above it, else over its lower edge; never off the screen. */
fun placeToolbar(pin: Box, barWidth: Int, barHeight: Int, screenWidth: Int, screenHeight: Int): Pair<Int, Int> {
    val x = (pin.x + (pin.width - barWidth) / 2).coerceIn(0, (screenWidth - barWidth).coerceAtLeast(0))
    val below = pin.y + pin.height
    val above = pin.y - barHeight
    val y = when {
        below + barHeight <= screenHeight -> below
        above >= 0 -> above
        else -> below - barHeight
    }
    return x to y.coerceIn(0, (screenHeight - barHeight).coerceAtLeast(0))
}

/**
 * Where a toolbar at [y] grows when a panel opens: its icons stay under the finger, so the panel goes
 * below them, or above when the toolbar itself sits above the pin or there is no room below.
 * Gives the new top and whether the panel is under the icons.
 */
fun growToolbar(y: Int, barHeight: Int, panelHeight: Int, pinTop: Int, screenHeight: Int): Pair<Int, Boolean> {
    val under = y >= pinTop && y + barHeight + panelHeight <= screenHeight
    return (if (under) y else (y - panelHeight).coerceAtLeast(0)) to under
}

/** A frame with the picture's own proportions and about [area] pixels, kept inside the given limits. */
fun frameFor(ratio: Float, area: Float, maxWidth: Int, maxHeight: Int): Pair<Int, Int> {
    val safeRatio = ratio.coerceIn(0.05f, 20f)
    val width = sqrt(area * safeRatio)
    val height = width / safeRatio
    val shrink = minOf(1f, maxWidth / width, maxHeight / height)
    return (width * shrink).roundToInt().coerceAtLeast(MIN_FRAME) to (height * shrink).roundToInt().coerceAtLeast(MIN_FRAME)
}

const val MIN_FRAME = 80

/** Turns a movement on the screen into the same movement inside content drawn at [degrees]. */
fun unrotate(dx: Float, dy: Float, degrees: Float): Pair<Float, Float> {
    val angle = Math.toRadians(-degrees.toDouble())
    val cos = kotlin.math.cos(angle).toFloat()
    val sin = kotlin.math.sin(angle).toFloat()
    return (dx * cos - dy * sin) to (dx * sin + dy * cos)
}

/**
 * How much of a pin may be seen while touches go through it. Android adds up all windows of an app under a finger
 * and stops the touch when together they hide more than [limit].
 */
internal fun throughOpacity(wanted: Float, limit: Float, layers: Int): Float =
    minOf(wanted, 1f - Math.pow(1.0 - limit, 1.0 / layers.coerceAtLeast(1)).toFloat())

internal fun Box.inside(screenWidth: Int, screenHeight: Int): Box = copy(
    x = x.coerceIn(0, (screenWidth - width).coerceAtLeast(0)),
    y = y.coerceIn(0, (screenHeight - height).coerceAtLeast(0)),
)

internal fun Box.overlaps(other: Box): Boolean =
    x < other.x + other.width && other.x < x + width && y < other.y + other.height && other.y < y + height

/** The part of a shadow reaching [margin] beyond [pin] that is on the screen. */
internal fun shadowBox(pin: Box, margin: Int, screenWidth: Int, screenHeight: Int): Box {
    val left = (pin.x - margin).coerceAtLeast(0)
    val top = (pin.y - margin).coerceAtLeast(0)
    val right = (pin.x + pin.width + margin).coerceAtMost(screenWidth)
    val bottom = (pin.y + pin.height + margin).coerceAtMost(screenHeight)
    return Box(left, top, (right - left).coerceAtLeast(1), (bottom - top).coerceAtLeast(1))
}

/**
 * How many shadows lie over one another at [own], itself included. None may be there at all where a pin lets
 * touches through: together they could hide so much that Android stops the pen.
 */
internal fun shadowLayers(own: Box, shadows: List<Box>, through: List<Box>): Int =
    if (through.any(own::overlaps)) 0 else shadows.count(own::overlaps)

/** Lays several pins side by side from the right, in rows, as large as all of them fit. */
internal fun spread(sizes: List<Pair<Int, Int>>, screenWidth: Int, screenHeight: Int, top: Int, gap: Int): List<Box> {
    val scales = generateSequence(1f) { it * 0.9f }.takeWhile { it >= 0.25f }.toList()
    val attempts = scales.asSequence().map { scale -> rows(sizes.map { (w, h) -> (w * scale).toInt() to (h * scale).toInt() }, screenWidth, top, gap) }
    // Too many even when small: the last ones lie over each other at the bottom.
    return attempts.firstOrNull { boxes -> boxes.all { it.y + it.height + gap <= screenHeight } }
        ?: attempts.last().map { it.inside(screenWidth, screenHeight) }
}

private fun rows(sizes: List<Pair<Int, Int>>, screenWidth: Int, top: Int, gap: Int): List<Box> {
    var right = screenWidth - gap
    var y = top
    var tallest = 0
    return sizes.map { (width, height) ->
        if (right - width < gap && tallest > 0) {
            right = screenWidth - gap
            y += tallest + gap
            tallest = 0
        }
        tallest = maxOf(tallest, height)
        Box((right - width).coerceAtLeast(0), y, width, height).also { right -= width + gap }
    }
}

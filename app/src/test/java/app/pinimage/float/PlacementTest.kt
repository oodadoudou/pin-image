package app.pinimage.float

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class PlacementTest {
    @Test
    fun `toolbar goes below the pin, or above it at the bottom of the screen`() {
        assertEquals(350 to 600, placeToolbar(Box(300, 200, 500, 400), 400, 100, 1000, 1600))
        assertEquals(350 to 1000, placeToolbar(Box(300, 1100, 500, 450), 400, 100, 1000, 1600))
    }

    @Test
    fun `toolbar of a tiny or full-screen pin stays on the screen`() {
        assertEquals(0 to 80, placeToolbar(Box(0, 0, 80, 80), 900, 100, 1000, 1600))
        assertEquals(100 to 80, placeToolbar(Box(920, 0, 80, 80), 900, 100, 1000, 1600))
        assertEquals(300 to 1500, placeToolbar(Box(0, 0, 1000, 1600), 400, 100, 1000, 1600))
        assertEquals(0 to 0, placeToolbar(Box(-50, -60, 40, 40), 1200, 200, 1000, 100))
    }

    @Test
    fun `an opening panel leaves the icons where they are`() {
        assertEquals(600 to true, growToolbar(600, 100, 80, pinTop = 200, screenHeight = 1600))
        assertEquals("no room below", 1420 to false, growToolbar(1500, 100, 80, pinTop = 200, screenHeight = 1600))
        assertEquals("toolbar above the pin", 920 to false, growToolbar(1000, 100, 80, pinTop = 1100, screenHeight = 1600))
    }

    @Test
    fun `frame keeps the picture's proportions inside the limits`() {
        val (width, height) = frameFor(0.5f, 200_000f, 1000, 1000)
        assertEquals(0.5f, width.toFloat() / height, 0.01f)
        val (tallWidth, tallHeight) = frameFor(0.2f, 1_000_000f, 1000, 1000)
        assertEquals(200 to 1000, tallWidth to tallHeight)
        assertTrue(frameFor(1f, 1f, 1000, 1000).first >= MIN_FRAME)
    }

    @Test
    fun `dragging a rotated picture follows the finger`() {
        val (x, y) = unrotate(10f, 0f, 90f)
        assertEquals(0f, x, 0.001f)
        assertEquals(-10f, y, 0.001f)
        assertEquals(10f to 5f, unrotate(10f, 5f, 0f))
    }

    @Test fun `several pins do not lie over each other`() {
        for (count in listOf(1, 3, 8, 14)) {
            val boxes = spread(List(count) { if (it % 2 == 0) 683 to 911 else 911 to 683 }, 2880, 1800, 200, 40)
            for (i in boxes.indices) for (j in 0 until i) assertFalse(boxes[i].overlaps(boxes[j]))
            assertTrue(boxes.all { it.x >= 0 && it.x + it.width <= 2880 && it.y + it.height <= 1800 })
        }
        assertEquals(60, spread(List(60) { 900 to 900 }, 1200, 800, 200, 40).size)
    }

    @Test fun `a window over the edge is pushed back`() {
        assertEquals(Box(0, 700, 300, 100), Box(-250, 790, 300, 100).inside(1000, 800))
        assertEquals(Box(0, 0, 1300, 100), Box(50, 0, 1300, 100).inside(1000, 800))
    }

    @Test
    fun `a shadow is cut at the edge of the screen`() {
        assertEquals(Box(170, 270, 560, 760), shadowBox(Box(200, 300, 500, 700), 30, 1000, 1600))
        assertEquals(Box(0, 0, 130, 130), shadowBox(Box(0, 0, 100, 100), 30, 1000, 1600))
        assertEquals(Box(870, 1470, 130, 130), shadowBox(Box(900, 1500, 100, 100), 30, 1000, 1600))
    }

    @Test
    fun `shadows over each other are counted, and none lies over a pin that lets touches through`() {
        val own = Box(0, 0, 100, 100)
        val near = Box(50, 50, 100, 100)
        val far = Box(300, 300, 50, 50)
        assertEquals(2, shadowLayers(own, listOf(own, near, far), emptyList()))
        assertEquals(1, shadowLayers(own, listOf(own, far), listOf(far)))
        assertEquals(0, shadowLayers(own, listOf(own), listOf(near)))
    }
}

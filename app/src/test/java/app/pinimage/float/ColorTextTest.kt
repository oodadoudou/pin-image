package app.pinimage.float

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorTextTest {
    @Test fun `numbers of a colour`() {
        assertEquals("#E08D69", hexOf(0xFFE08D69.toInt()))
        assertEquals(Triple(18, 53, 88), hsvOf(0xFFE08D69.toInt()))
        assertEquals(Triple(0, 0, 0), hsvOf(0xFF000000.toInt()))
        assertEquals(Triple(240, 100, 100), hsvOf(0xFF0000FF.toInt()))
        assertEquals(Triple(0, 100, 100), hsvOf(0xFFFF0001.toInt()))
    }

    @Test fun `mean leaves out clear pixels`() {
        assertEquals(0xFF804000.toInt(), meanColor(intArrayOf(0xFFFF8000.toInt(), 0xFF010000.toInt(), 0x00FFFFFF)))
        assertNull(meanColor(intArrayOf(0)))
    }

    @Test fun `pins over each other stay clear enough together`() {
        assertEquals(0.5f, throughOpacity(0.5f, 0.8f, 1), 0.001f)
        assertEquals(0.8f, throughOpacity(1f, 0.8f, 1), 0.001f)
        for (layers in 2..5) {
            val each = throughOpacity(1f, 0.8f, layers)
            assertTrue(1 - Math.pow(1.0 - each, layers.toDouble()) <= 0.8 + 1e-6)
        }
        assertEquals(1f, throughOpacity(1f, 1f, 3), 0.001f)
    }
}

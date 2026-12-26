package app.pinimage.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private val hash = "ab".repeat(32)

    private fun answer(tag: String, size: Long = 10, digest: String? = "\"sha256:$hash\"") =
        """{"tag_name":"$tag","body":"x","assets":[{"name":"a.apk.sha256","browser_download_url":"https://x/s","size":1},
           {"name":"a.apk","browser_download_url":"https://x/a","size":$size,"digest":$digest}]}"""

    @Test
    fun `versions compare as numbers`() {
        assertTrue(isNewer("1.10.0", "1.9.3"))
        assertTrue(isNewer("1.1.1", "1.1"))
        assertFalse(isNewer("1.1", "1.1.0"))
        assertFalse(isNewer("1.0.9", "1.1.0"))
        assertFalse(isNewer("latest", "1.1.0"))
        assertFalse(isNewer("", "1.1.0"))
    }

    @Test
    fun `reads a newer release`() {
        assertEquals(Release("1.2.0", "https://x/a", hash, "https://x/s", 10), newerRelease(answer("v1.2.0"), "1.1.0"))
        assertNull(newerRelease(answer("v1.2.0", digest = null), "1.1.0")!!.sha256)
    }

    @Test
    fun `ignores the same version, a missing APK and an absurd size`() {
        assertNull(newerRelease(answer("v1.1.0"), "1.1.0"))
        assertNull(newerRelease("""{"tag_name":"v2.0.0","assets":[]}""", "1.1.0"))
        assertNull(newerRelease(answer("v1.2.0", size = Long.MAX_VALUE), "1.1.0"))
        assertNull(newerRelease(answer("v1.2.0", size = 0), "1.1.0"))
    }

    @Test
    fun `reads a checksum file`() {
        assertEquals(hash, checksumIn("${hash.uppercase()}  a.apk\n"))
        assertNull(checksumIn("Not found"))
    }
}

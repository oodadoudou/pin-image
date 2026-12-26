package app.pinimage.update

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class DownloaderTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val apk = ByteArray(300_000) { (it * 31).toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private val server = PageServer(
        mapOf(
            "/a.apk" to PageServer.Page(apk),
            "/a.apk.sha256" to PageServer.Page("$hash  a.apk\n".toByteArray()),
            "/page" to PageServer.Page("<html>Sign in to this Wi-Fi</html>".toByteArray()),
            "/cut.apk" to PageServer.Page(apk, sent = apk.size / 2),
        ),
    )
    private val folder get() = File(temporary.root, "update")
    private val base = server.base
    private val downloader = Downloader("$base/latest", allowPlainHttp = true)

    @After
    fun stop() = server.close()

    private fun release(path: String = "/a.apk", sha256: String? = hash, checksum: String? = null, size: Long = apk.size.toLong()) =
        Release("9.0.0", base + path, sha256, checksum?.let { base + it }, size)

    private fun problemOf(release: Release): UpdateProblem {
        val error = assertThrows(UpdateException::class.java) { downloader.download(release, folder) {} }
        assertFalse("a refused file must not stay behind", folder.exists())
        return error.problem
    }

    @Test
    fun `hands over a file that matches`() {
        var progress = 0f
        assertArrayEquals(apk, downloader.download(release(), folder) { progress = it }.readBytes())
        assertEquals(1f, progress, 0f)
        assertArrayEquals(apk, downloader.download(release(sha256 = null, checksum = "/a.apk.sha256"), folder) {}.readBytes())
    }

    @Test
    fun `refuses a changed, short, long or unverifiable file`() {
        assertEquals(UpdateProblem.Damaged, problemOf(release(sha256 = "0".repeat(64))))
        assertEquals(UpdateProblem.Damaged, problemOf(release(size = apk.size + 1L)))
        assertEquals(UpdateProblem.Damaged, problemOf(release(size = apk.size - 1L)))
        assertEquals(UpdateProblem.Damaged, assertThrows(UpdateException::class.java) { downloader.download(release(sha256 = null), folder) {} }.problem)
    }

    @Test
    fun `a broken connection or missing file is a network problem`() {
        assertEquals(UpdateProblem.Offline, problemOf(release("/cut.apk")))
        assertEquals(UpdateProblem.Offline, problemOf(release("/missing.apk")))
        assertEquals(UpdateProblem.Offline, assertThrows(UpdateException::class.java) { downloader.newer("1.0.0") }.problem)
        assertEquals(UpdateProblem.Offline, assertThrows(UpdateException::class.java) { Downloader("$base/page", true).newer("1.0.0") }.problem)
    }

    @Test
    fun `plain http is refused in a release build`() {
        assertEquals(UpdateProblem.Offline, assertThrows(UpdateException::class.java) { Downloader("$base/latest").newer("1.0.0") }.problem)
    }
}

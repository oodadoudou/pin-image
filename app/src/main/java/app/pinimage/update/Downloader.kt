package app.pinimage.update

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class UpdateProblem { Offline, Damaged, WrongApp, NoSpace, NotInstalled }

class UpdateException(val problem: UpdateProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/** Fetches the release page and the APK. The file is handed over only when its size and checksum are the published ones. */
class Downloader(private val feed: String, private val allowPlainHttp: Boolean = false) {

    fun newer(installed: String): Release? {
        val answer = offlineOnError { text(feed) }
        return try {
            newerRelease(answer, installed)
        } catch (error: IllegalArgumentException) {
            throw UpdateException(UpdateProblem.Offline, error)
        }
    }

    fun download(release: Release, folder: File, onProgress: (Float) -> Unit): File {
        val expected = release.sha256
            ?: release.checksumUrl?.let { url -> checksumIn(offlineOnError { text(url) }) }
            ?: throw UpdateException(UpdateProblem.Damaged)
        folder.deleteRecursively()
        if (!folder.mkdirs() || folder.usableSpace < release.size * 2) throw UpdateException(UpdateProblem.NoSpace)
        val target = File(folder, "update.apk")
        try {
            val actual = offlineOnError { fetch(release, target, onProgress) }
            if (target.length() != release.size || actual != expected) throw UpdateException(UpdateProblem.Damaged)
            return target
        } catch (error: Exception) {
            folder.deleteRecursively()
            throw error
        }
    }

    private fun fetch(release: Release, target: File, onProgress: (Float) -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = open(release.url)
        try {
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        done += count
                        if (done > release.size) throw UpdateException(UpdateProblem.Damaged)
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        onProgress(done.toFloat() / release.size)
                    }
                    if (done < connection.contentLengthLong) throw IOException("The connection ended early")
                }
            }
        } finally {
            connection.disconnect()
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun text(url: String): String {
        val connection = open(url)
        return try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val address = URL(url)
        if (address.protocol != "https" && !allowPlainHttp) throw IOException("Not a secure address")
        val connection = address.openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.setRequestProperty("User-Agent", "PinImage")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            connection.disconnect()
            throw IOException("HTTP ${connection.responseCode}")
        }
        return connection
    }

    private inline fun <T> offlineOnError(block: () -> T): T = try {
        block()
    } catch (error: IOException) {
        throw UpdateException(UpdateProblem.Offline, error)
    }

    private companion object {
        const val TIMEOUT_MS = 15_000
    }
}

package app.pinimage.update

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Answers `GET` with the given bodies; a [Page] may stop before its announced end. */
class PageServer(private val pages: Map<String, Page>) : Closeable {
    class Page(val body: ByteArray, val sent: Int = body.size)

    private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val base = "http://127.0.0.1:${socket.localPort}"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) runCatching { socket.accept().use(::answer) }
        }
    }

    private fun answer(client: java.net.Socket) {
        val lines = client.getInputStream().bufferedReader()
        val path = lines.readLine().split(' ')[1]
        while (lines.readLine().isNotEmpty()) Unit
        val page = pages[path]
        val output = client.getOutputStream()
        if (page == null) {
            output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        } else {
            output.write("HTTP/1.1 200 OK\r\nContent-Length: ${page.body.size}\r\nConnection: close\r\n\r\n".toByteArray())
            output.write(page.body, 0, page.sent)
        }
        output.flush()
    }

    override fun close() = socket.close()
}

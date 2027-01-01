package toolkit.shell

import kotlin.concurrent.AtomicInt
import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker

/** What [LocalWeb] answers a path with: its status, its body, and where a redirect points. */
internal class Page(val status: Int, val body: String = "", val location: String? = null)

/**
 * An HTTP server in the test's own process, on 127.0.0.1 at a port the system picks, answering each GET with its path's
 * [Page] (404 where it has none) and closing each connection: what a test of [Web] reads instead of a site on the
 * internet, which a test must never depend on.
 */
@OptIn(ObsoleteWorkersApi::class)
internal class LocalWeb(private val pages: Map<String, Page>) : AutoCloseable {
    private val listener = Listener()
    val address = "http://127.0.0.1:${listener.port}"

    /** What it was asked, each request as it came. */
    val asked = ArrayList<String>()
    private val stopping = AtomicInt(0)
    private val worker = Worker.start(name = "local web")
    private val served = worker.execute(TransferMode.SAFE, { this }) { it.serve() }

    private fun serve() {
        while (true) {
            val connection = listener.accept() ?: break
            if (stopping.value == 1) {
                connection.close()
                break
            }
            try {
                answer(connection)
            } finally {
                connection.close()
            }
        }
        listener.close()
    }

    private fun answer(connection: Connection) {
        val request = StringBuilder()
        val buffer = ByteArray(4096)
        while ("\r\n\r\n" !in request) {
            val read = connection.read(buffer)
            if (read <= 0) return
            request.append(buffer.decodeToString(0, read))
        }
        val length = Regex("(?i)\r\nContent-Length: (\\d+)").find(request)?.groupValues?.get(1)?.toInt() ?: 0
        while (request.length < request.indexOf("\r\n\r\n") + 4 + length) {
            val read = connection.read(buffer)
            if (read <= 0) return
            request.append(buffer.decodeToString(0, read))
        }
        asked += request.toString()
        val path = request.lineSequence().first().split(' ').getOrNull(1) ?: "/"
        val page = pages[path] ?: Page(404, "not found")
        // A part of a page it has, where one is asked for.
        val part = Regex("(?i)\r\nRange: bytes=(\\d+)-(\\d+)").find(request)?.destructured?.takeIf { page.status == 200 }
        val body = page.body.encodeToByteArray().let { whole -> part?.let { (from, to) -> whole.copyOfRange(from.toInt(), minOf(to.toInt() + 1, whole.size)) } ?: whole }
        val status = if (part != null) 206 else page.status
        val head = buildString {
            append("HTTP/1.1 $status ${if (page.status == 200) "OK" else "Status"}\r\n")
            append("Content-Length: ${body.size}\r\n")
            page.location?.let { append("Location: $it\r\n") }
            append("Connection: close\r\n\r\n")
        }
        connection.write(head.encodeToByteArray() + body)
    }

    override fun close() {
        stopping.value = 1
        listener.wake()
        served.result
        worker.requestTermination().result
    }
}

/** A socket listening on 127.0.0.1, at a port the system picks. */
internal expect class Listener() {
    val port: Int

    /** The next connection made to it; null once it fails. */
    fun accept(): Connection?

    /** Connects to it once, so that an [accept] waiting returns. */
    fun wake()

    fun close()
}

/** A connection [Listener.accept] took. */
internal expect class Connection {
    /** Bytes read into [buffer]: 0 at its end, below 0 where it failed. */
    fun read(buffer: ByteArray): Int

    fun write(bytes: ByteArray)

    fun close()
}

/** 127.0.0.1 as a socket address keeps it, big-endian, written on this little-endian machine. */
internal const val LOOPBACK_IN_NETWORK_ORDER: UInt = 0x0100007fu

/** A port as the system keeps it in a socket address, big-endian, read on this little-endian machine. */
internal fun fromNetworkOrder(port: Int): Int = ((port and 0xff) shl 8) or ((port shr 8) and 0xff)

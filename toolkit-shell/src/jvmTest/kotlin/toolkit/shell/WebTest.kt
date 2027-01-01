package toolkit.shell

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

/**
 * The web read through the JVM's client, from a server in the test's own process: a page read whole, a redirect followed
 * to it, a page it has not, and a port nothing listens on. A test never depends on a site on the internet.
 */
class WebTest {
    @Test
    fun aPageIsReadWholeAndOneThatIsNotThereIsNot() {
        val metadata = "<metadata><artifactId>toolkit-shell</artifactId></metadata>\n".repeat(200).encodeToByteArray()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            exchange.use {
                when (it.requestURI.path) {
                    "/maven-metadata.xml" -> { it.sendResponseHeaders(200, metadata.size.toLong()); it.responseBody.write(metadata) }
                    "/moved.xml" -> { it.responseHeaders.add("Location", "/maven-metadata.xml"); it.sendResponseHeaders(302, -1) }
                    "/part" -> {
                        val (from, to) = Regex("bytes=(\\d+)-(\\d+)").matchEntire(it.requestHeaders.getFirst("Range"))!!.destructured
                        val part = metadata.copyOfRange(from.toInt(), to.toInt() + 1)
                        it.sendResponseHeaders(206, part.size.toLong())
                        it.responseBody.write(part)
                    }
                    "/echo" -> {
                        val body = it.requestBody.readBytes()
                        val reply = "${it.requestMethod}:${it.requestHeaders.getFirst("Content-Type")}:${body.decodeToString()}".encodeToByteArray()
                        it.sendResponseHeaders(201, reply.size.toLong())
                        it.responseBody.write(reply)
                    }
                    else -> it.sendResponseHeaders(404, -1)
                }
            }
        }
        server.start()
        val address = "http://127.0.0.1:${server.address.port}"
        try {
            assertContentEquals(metadata, Web.get("$address/maven-metadata.xml"))
            assertContentEquals(metadata, Web.get("$address/moved.xml"))
            assertNull(Web.get("$address/no-such-file.xml"))
            assertContentEquals(metadata.copyOfRange(100, 350), Web.part("$address/part", 100, 250))
            assertNull(Web.part("$address/maven-metadata.xml", 100, 250), "a server that gives the whole for a part")
            val posted = Web.post("$address/echo", "application/json", """{"ok":true}""".encodeToByteArray())
            kotlin.test.assertEquals(201, posted?.status)
            kotlin.test.assertEquals("""POST:application/json:{"ok":true}""", posted?.body?.decodeToString())
            val patched = Web.send("PATCH", "$address/echo", mapOf("Content-Type" to "text/plain"), "new".encodeToByteArray())
            kotlin.test.assertEquals("PATCH:text/plain:new", patched?.body?.decodeToString())
            kotlin.test.assertEquals("DELETE:null:", Web.send("DELETE", "$address/echo")?.body?.decodeToString())
            kotlin.test.assertEquals(404, Web.send("GET", "$address/no-such-file.xml")?.status, "a refusal is an answer")
        } finally {
            server.stop(0)
        }
        // Stopped: nothing listens there now.
        assertNull(Web.get("$address/maven-metadata.xml", timeoutMillis = 5_000))
        assertNull(Web.send("GET", "$address/maven-metadata.xml", timeoutMillis = 5_000))
    }
}

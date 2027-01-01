package com.isycat.ditto.github

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import java.net.InetAddress
import java.net.InetSocketAddress

/** The JVM's own small server. */
internal actual class Callback actual constructor(path: String, then: String) {
    private val returned = CompletableDeferred<String>()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
    actual val port: Int = server.address.port

    init {
        server.createContext(path) { exchange ->
            exchange.use {
                it.responseHeaders["Location"] = listOf(then)
                it.responseHeaders["Cache-Control"] = listOf("no-store")
                it.sendResponseHeaders(302, -1)
            }
            returned.complete(exchange.requestURI.rawQuery.orEmpty())
        }
        server.start()
    }

    actual suspend fun returned(): String = returned.await()

    actual fun close() = server.stop(0)
}

package com.isycat.ditto.github

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.concurrent.AtomicInt

/**
 * As much of a server as one browser coming back takes. A browser opens connections it may never use, so each is waited
 * on by itself, and not for long.
 */
internal actual class Callback actual constructor(private val path: String, private val then: String) {
    private val returned = CompletableDeferred<String>()
    private val listener = Loopback()
    private val closed = AtomicInt(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    actual val port: Int = listener.port

    init {
        scope.launch { serve() }
    }

    actual suspend fun returned(): String = returned.await()

    actual fun close() {
        if (closed.compareAndSet(0, 1)) listener.wake()
    }

    private fun serve() {
        var refused = 0
        try {
            while (closed.value == 0) {
                val caller = listener.accept()
                when {
                    closed.value != 0 -> caller?.close()
                    caller != null -> {
                        refused = 0
                        scope.launch { caller.use(::answer) }
                    }
                    // One caller that hung up at once is none; a system that gives no more at all is said so.
                    ++refused > 100 -> {
                        returned.completeExceptionally(NotConnected.Unavailable())
                        return
                    }
                }
            }
        } finally {
            listener.close()
        }
    }

    private fun answer(caller: Caller) {
        val asked = askedOf(caller) ?: return
        if (asked.substringBefore('?') != path) {
            caller.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".encodeToByteArray())
            return
        }
        caller.write(
            "HTTP/1.1 302 Found\r\nLocation: $then\r\nCache-Control: no-store\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".encodeToByteArray(),
        )
        returned.complete(asked.substringAfter('?', ""))
    }

    /** What [caller] asks for, read to the end of its question; null where that never comes. */
    private fun askedOf(caller: Caller): String? {
        val buffer = ByteArray(4 * 1024)
        val asked = StringBuilder()
        while ("\r\n\r\n" !in asked) {
            val count = caller.read(buffer)
            if (count <= 0 || asked.length > LONGEST) return null
            asked.append(buffer.decodeToString(0, count))
        }
        return asked.lineSequence().first().split(' ').getOrNull(1)
    }

    private companion object {
        /** In characters: a question with more before its end is no browser's. */
        const val LONGEST = 64 * 1024
    }
}

/** How long a caller is waited on for more, in ms. */
internal const val CALLER_WAITS = 5_000

/** 127.0.0.1, at a port the system picks: this computer alone reaches it. */
internal expect class Loopback() {
    val port: Int

    /** The next caller, waited on; null where it was gone at once. */
    fun accept(): Caller?

    /** Calls it itself, so an [accept] that waits returns. */
    fun wake()

    fun close()
}

/** One connection to a [Loopback]. */
internal expect class Caller : AutoCloseable {
    /** Reads what it sent into [buffer]: how many bytes, 0 at its end, below 0 where nothing came for [CALLER_WAITS]. */
    fun read(buffer: ByteArray): Int

    fun write(bytes: ByteArray)

    override fun close()
}

/** 127.0.0.1, as the system keeps it in a socket address: big-endian, read on these little-endian machines. */
internal const val LOOPBACK_IN_NETWORK_ORDER: UInt = 0x0100007fu

/** A port as the system keeps it in a socket address, big-endian, read on these little-endian machines; and back. */
internal fun fromNetworkOrder(port: Int): Int = ((port and 0xff) shl 8) or ((port shr 8) and 0xff)

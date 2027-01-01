// A few fields are wider on one system than on the other: what is put in them is converted to each.
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.UnsafeNumber::class)

package com.isycat.ditto.github

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.AF_INET
import platform.posix.FD_CLOEXEC
import platform.posix.F_SETFD
import platform.posix.SIGPIPE
import platform.posix.SIG_IGN
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_RCVTIMEO
import platform.posix.errno
import platform.posix.memset
import platform.posix.sockaddr_in
import platform.posix.signal
import platform.posix.socklen_tVar
import platform.posix.timeval

/** Linux's and macOS's sockets. */
internal actual class Loopback actual constructor() {
    private val socket = platform.posix.socket(AF_INET, SOCK_STREAM, 0).also { check(it >= 0) { "no socket: errno $errno" } }
    actual val port: Int = memScoped {
        val address = loopback(0)
        check(platform.posix.bind(socket, address.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) == 0) { "bind: errno $errno" }
        check(platform.posix.listen(socket, 8) == 0) { "listen: errno $errno" }
        val length = alloc<socklen_tVar>().apply { value = sizeOf<sockaddr_in>().convert() }
        check(platform.posix.getsockname(socket, address.ptr.reinterpret(), length.ptr) == 0) { "getsockname: errno $errno" }
        // A caller gone before its answer raises SIGPIPE, whose default ends this program.
        signal(SIGPIPE, SIG_IGN)
        platform.posix.fcntl(socket, F_SETFD, FD_CLOEXEC)
        fromNetworkOrder(address.sin_port.toInt())
    }

    actual fun accept(): Caller? = platform.posix.accept(socket, null, null).takeIf { it >= 0 }?.let {
        memScoped {
            val longest = alloc<timeval>().apply {
                tv_sec = (CALLER_WAITS / 1000).convert()
                tv_usec = 0.convert()
            }
            platform.posix.setsockopt(it, SOL_SOCKET, SO_RCVTIMEO, longest.ptr, sizeOf<timeval>().convert())
        }
        // No program started meanwhile keeps the connection open.
        platform.posix.fcntl(it, F_SETFD, FD_CLOEXEC)
        Caller(it)
    }

    actual fun wake() {
        val client = platform.posix.socket(AF_INET, SOCK_STREAM, 0)
        if (client < 0) return
        memScoped {
            val address = loopback(fromNetworkOrder(port))
            platform.posix.connect(client, address.ptr.reinterpret(), sizeOf<sockaddr_in>().convert())
        }
        platform.posix.close(client)
    }

    actual fun close() {
        platform.posix.close(socket)
    }

    private fun kotlinx.cinterop.MemScope.loopback(portInNetworkOrder: Int): sockaddr_in = alloc<sockaddr_in>().also { address ->
        memset(address.ptr, 0, sizeOf<sockaddr_in>().convert())
        address.sin_family = AF_INET.convert()
        address.sin_port = portInNetworkOrder.convert()
        address.sin_addr.s_addr = LOOPBACK_IN_NETWORK_ORDER.convert()
    }
}

internal actual class Caller(private val socket: Int) : AutoCloseable {
    actual fun read(buffer: ByteArray): Int = buffer.usePinned { platform.posix.recv(socket, it.addressOf(0), buffer.size.convert(), 0).toInt() }

    actual fun write(bytes: ByteArray) {
        var sent = 0
        bytes.usePinned { pinned ->
            while (sent < bytes.size) {
                val wrote = platform.posix.send(socket, pinned.addressOf(sent), (bytes.size - sent).convert(), 0).toInt()
                if (wrote <= 0) return
                sent += wrote
            }
        }
    }

    actual override fun close() {
        platform.posix.close(socket)
    }
}

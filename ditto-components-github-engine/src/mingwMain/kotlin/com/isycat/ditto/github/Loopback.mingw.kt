@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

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
import platform.posix.memset
import platform.posix.AF_INET
import platform.posix.INVALID_SOCKET
import platform.posix.SOCKET
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_RCVTIMEO
import platform.posix.WSADATA
import platform.posix.WSAGetLastError
import platform.posix.WSAStartup
import platform.posix.sockaddr_in
import kotlinx.cinterop.IntVar

/** Windows' sockets (Winsock). */
internal actual class Loopback actual constructor() {
    private val socket: SOCKET
    actual val port: Int

    init {
        memScoped { check(WSAStartup(0x0202u, alloc<WSADATA>().ptr) == 0) { "WSAStartup failed" } }
        socket = platform.posix.socket(AF_INET, SOCK_STREAM, 0).also { check(it != INVALID_SOCKET) { "no socket: ${WSAGetLastError()}" } }
        port = memScoped {
            val address = loopback(0)
            check(platform.posix.bind(socket, address.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) == 0) { "bind: ${WSAGetLastError()}" }
            check(platform.posix.listen(socket, 8) == 0) { "listen: ${WSAGetLastError()}" }
            val length = alloc<IntVar>().apply { value = sizeOf<sockaddr_in>().convert() }
            check(platform.posix.getsockname(socket, address.ptr.reinterpret(), length.ptr) == 0) { "getsockname: ${WSAGetLastError()}" }
            fromNetworkOrder(address.sin_port.toInt())
        }
    }

    actual fun accept(): Caller? = platform.posix.accept(socket, null, null).takeIf { it != INVALID_SOCKET }?.let {
        memScoped {
            val longest = alloc<IntVar>().apply { value = CALLER_WAITS }
            platform.posix.setsockopt(it, SOL_SOCKET, SO_RCVTIMEO, longest.ptr.reinterpret(), sizeOf<IntVar>().convert())
        }
        Caller(it)
    }

    actual fun wake() {
        val client = platform.posix.socket(AF_INET, SOCK_STREAM, 0)
        if (client == INVALID_SOCKET) return
        memScoped {
            val address = loopback(fromNetworkOrder(port))
            platform.posix.connect(client, address.ptr.reinterpret(), sizeOf<sockaddr_in>().convert())
        }
        platform.posix.closesocket(client)
    }

    actual fun close() {
        platform.posix.closesocket(socket)
    }

    private fun kotlinx.cinterop.MemScope.loopback(portInNetworkOrder: Int): sockaddr_in = alloc<sockaddr_in>().also { address ->
        memset(address.ptr, 0, sizeOf<sockaddr_in>().convert())
        address.sin_family = AF_INET.convert()
        address.sin_port = portInNetworkOrder.convert()
        address.sin_addr.S_un.S_addr = LOOPBACK_IN_NETWORK_ORDER.convert()
    }
}

internal actual class Caller(private val socket: SOCKET) : AutoCloseable {
    actual fun read(buffer: ByteArray): Int = buffer.usePinned { platform.posix.recv(socket, it.addressOf(0), buffer.size, 0) }

    actual fun write(bytes: ByteArray) {
        var sent = 0
        bytes.usePinned { pinned ->
            while (sent < bytes.size) {
                val wrote = platform.posix.send(socket, pinned.addressOf(sent), bytes.size - sent, 0)
                if (wrote <= 0) return
                sent += wrote
            }
        }
    }

    actual override fun close() {
        platform.posix.closesocket(socket)
    }
}

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import platform.posix.AF_UNIX
import platform.posix.SOCK_STREAM
import platform.posix.close
import platform.posix.connect
import platform.linux.sockaddr_un
import platform.posix.socket
import platform.posix.write
import kotlinx.cinterop.cstr

/** The launcher's socket [named] (single_posix.c), connected to; null where it is taken or gone. */
internal actual fun connectClaim(named: String): Long? = memScoped {
    val path = named.encodeToByteArray()
    val address = alloc<sockaddr_un>()
    if (path.size >= 108) return null
    address.sun_family = AF_UNIX.convert()
    path.forEachIndexed { i, byte -> address.sun_path[i] = byte }
    address.sun_path[path.size] = 0
    val handle = socket(AF_UNIX, SOCK_STREAM, 0)
    if (handle < 0) return null
    if (connect(handle, address.ptr.reinterpret(), sizeOf<sockaddr_un>().convert()) != 0) {
        close(handle)
        return null
    }
    handle.toLong()
}

internal actual fun writeClaim(claim: Long, what: String) {
    val bytes = what.encodeToByteArray()
    memScoped { write(claim.toInt(), what.cstr.ptr, bytes.size.convert()) }
    close(claim.toInt())
}

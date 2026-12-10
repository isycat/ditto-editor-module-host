package toolkit.shell

import com.sun.jna.Library
import com.sun.jna.Native
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * [ProcessNames] on Linux: an abstract Unix socket, bound and never listened on, which the system unbinds as its last
 * descriptor closes, the process's end included; nothing is on any file system. Close-on-exec, so a program the process
 * starts does not hold it on. The JDK binds only paths, so libc binds it. Listed from /proc/net/unix (`@<name>`).
 */
internal object LinuxNames {
    private interface Libc : Library {
        fun socket(domain: Int, type: Int, protocol: Int): Int
        fun bind(fd: Int, address: ByteArray, length: Int): Int
        fun close(fd: Int): Int
    }

    private val libc: Libc by lazy { Native.load("c", Libc::class.java) }

    private const val AF_UNIX = 1
    private const val SOCK_STREAM = 1
    private const val SOCK_CLOEXEC = 0x80000

    fun publish(name: String): AutoCloseable {
        val fd = libc.socket(AF_UNIX, SOCK_STREAM or SOCK_CLOEXEC, 0)
        if (fd < 0) throw IOException("socket for $name: errno ${Native.getLastError()}")
        // sockaddr_un: sa_family_t (2 bytes, native order), then the path: a zero byte first makes it abstract.
        val bytes = name.toByteArray(Charsets.US_ASCII)
        val address = ByteArray(2 + 1 + bytes.size)
        address[0] = (AF_UNIX and 0xff).toByte()
        address[1] = (AF_UNIX shr 8).toByte()
        bytes.copyInto(address, 3)
        if (libc.bind(fd, address, address.size) != 0) {
            val errno = Native.getLastError()
            libc.close(fd)
            throw IOException("abstract socket $name: errno $errno")
        }
        return Held(fd)
    }

    fun named(prefix: String): List<String> =
        Files.readAllLines(Path.of("/proc/net/unix")).drop(1).mapNotNull { line ->
            line.trim().split(Regex("\\s+")).getOrNull(7)?.takeIf { it.startsWith("@$prefix") }?.substring(1)
        }.distinct()

    private class Held(private val fd: Int) : AutoCloseable {
        private var open = true

        @Synchronized
        override fun close() {
            if (open) libc.close(fd)
            open = false
        }
    }
}

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import platform.linux.sockaddr_un
import platform.posix.AF_UNIX
import platform.posix.SOCK_STREAM
import platform.posix.accept
import platform.posix.bind
import platform.posix.close
import platform.posix.getpid
import platform.posix.listen
import platform.posix.read
import platform.posix.setenv
import platform.posix.socket
import platform.posix.unlink

/** A program its launcher started claims the launcher's run as it starts and says once over it that its window drew. */
class LauncherSplashLinuxTest {
    @Test
    fun theProgramSaysOverTheClaimThatItsWindowTookTheSplashsPlace() = memScoped {
        val path = "/tmp/toolkit-splash-test-${getpid()}"
        unlink(path)
        val address = alloc<sockaddr_un>()
        address.sun_family = AF_UNIX.convert()
        path.encodeToByteArray().forEachIndexed { i, byte -> address.sun_path[i] = byte }
        val server = socket(AF_UNIX, SOCK_STREAM, 0)
        assertEquals(0, bind(server, address.ptr.reinterpret(), sizeOf<sockaddr_un>().convert()))
        assertEquals(0, listen(server, 1))
        try {
            setenv("TOOLKIT_LAUNCHED", "1 2 $path", 1)
            assertTrue(LauncherSplash.launched)
            LauncherSplash.handOver(42)
            LauncherSplash.close()
            val client = accept(server, null, null)
            val buffer = allocArray<ByteVar>(64)
            val read = read(client, buffer, 64u).toInt()
            close(client)
            assertEquals("close 42\n", buffer.readBytes(read).decodeToString(), "said once, the first time")
        } finally {
            close(server)
            unlink(path)
        }
    }
}

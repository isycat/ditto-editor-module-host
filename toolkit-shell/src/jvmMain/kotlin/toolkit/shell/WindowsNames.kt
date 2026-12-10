package toolkit.shell

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinNT
import java.io.File
import java.io.IOException

/**
 * [ProcessNames] on Windows: a named pipe, which the system removes as its last handle closes, the process's end
 * included. The pipe is a name alone: inbound, one instance (the first, so a name another process holds fails), remote
 * clients refused, its handle not inherited by programs the process starts. Listed as the pipe directory lists them.
 */
internal object WindowsNames {
    private const val PIPES = "\\\\.\\pipe\\"
    private const val PIPE_ACCESS_INBOUND = 0x1
    private const val FILE_FLAG_FIRST_PIPE_INSTANCE = 0x00080000
    private const val PIPE_REJECT_REMOTE_CLIENTS = 0x8

    fun publish(name: String): AutoCloseable {
        val handle = Kernel32.INSTANCE.CreateNamedPipe(
            PIPES + name, PIPE_ACCESS_INBOUND or FILE_FLAG_FIRST_PIPE_INSTANCE, PIPE_REJECT_REMOTE_CLIENTS, 1, 0, 0, 0, null,
        )
        if (handle == null || handle == WinBase.INVALID_HANDLE_VALUE) throw IOException("pipe $name: error ${Kernel32.INSTANCE.GetLastError()}")
        return Held(handle)
    }

    fun named(prefix: String): List<String> = File(PIPES).list().orEmpty().filter { it.startsWith(prefix) }

    private class Held(private val handle: WinNT.HANDLE) : AutoCloseable {
        private var open = true

        @Synchronized
        override fun close() {
            if (open) Kernel32.INSTANCE.CloseHandle(handle)
            open = false
        }
    }
}

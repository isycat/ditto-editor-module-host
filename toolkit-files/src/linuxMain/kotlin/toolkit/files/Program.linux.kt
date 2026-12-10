package toolkit.files

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import platform.posix.readlink

// Linux: /proc's link to the process's executable.
@OptIn(ExperimentalForeignApi::class)
actual fun programDirectory(): FilePath? = memScoped {
    val buffer = allocArray<ByteVar>(4096)
    val length = readlink("/proc/self/exe", buffer, 4095u)
    if (length <= 0) return null
    buffer[length.toInt()] = 0
    FilePath.of(buffer.toKString()).parent
}

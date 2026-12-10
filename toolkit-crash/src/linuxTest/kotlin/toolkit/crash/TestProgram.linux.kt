@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.crash

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import platform.posix.readlink

internal actual fun testProgram(): String = memScoped {
    val buffer = allocArray<ByteVar>(4096)
    val length = readlink("/proc/self/exe", buffer, 4095u)
    check(length > 0) { "no /proc/self/exe" }
    buffer[length.toInt()] = 0
    buffer.toKString()
}

internal actual fun environ(): CPointer<CPointerVar<ByteVar>>? = platform.posix.__environ

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.crash

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.darwin._NSGetEnviron
import platform.darwin._NSGetExecutablePath

internal actual fun testProgram(): String = memScoped {
    val size = alloc<UIntVar>().apply { value = 4096u }
    val buffer = allocArray<ByteVar>(4096)
    check(_NSGetExecutablePath(buffer, size.ptr) == 0) { "no executable path" }
    buffer.toKString()
}

internal actual fun environ(): CPointer<CPointerVar<ByteVar>>? = _NSGetEnviron()?.pointed?.value

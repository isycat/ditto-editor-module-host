package toolkit.files

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import platform.posix.readlink

actual fun programDirectory(): FilePath? = programFile()?.parent

/** The program's own file on Linux: /proc's link to the process's executable. */
@OptIn(ExperimentalForeignApi::class)
fun programFile(): FilePath? = memScoped {
    val buffer = allocArray<ByteVar>(4096)
    val length = readlink("/proc/self/exe", buffer, 4095u)
    if (length <= 0) return null
    buffer[length.toInt()] = 0
    FilePath.of(buffer.toKString())
}

/**
 * The class of the program's windows on X11 (WM_CLASS), which a Linux desktop groups them by and matches to the
 * program's desktop entry (its StartupWMClass): "company.program" in lower case, as `isycat.notes`, by the rule the JVM's
 * windows go by (toolkit.shell.AppUserModel). Null for a run that names no product ([Product.start]).
 */
fun programWindowClass(): String? {
    val company = runCatching { Product.company }.getOrNull() ?: return null
    return programFile()?.let { "$company." + it.name.removeSuffix(".kexe").lowercase() }
}

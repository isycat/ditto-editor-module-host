package toolkit.files

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import platform.windows.GetModuleFileNameW
import platform.windows.MEMORY_BASIC_INFORMATION
import platform.windows.VirtualQuery
import platform.windows.WCHARVar

// Windows: the file of the module this code is linked into (the allocation its code lies in): the program's executable,
// or the program's library where a single-file launcher runs the program in its own process (toolkit-single-native,
// program.h), which ships beside it.
@OptIn(ExperimentalForeignApi::class)
actual fun programDirectory(): FilePath? = memScoped {
    val region = alloc<MEMORY_BASIC_INFORMATION>()
    if (VirtualQuery(staticCFunction(::moduleMark), region.ptr, sizeOf<MEMORY_BASIC_INFORMATION>().toULong()) == 0uL) return null
    val module = region.AllocationBase ?: return null
    // Windows' longest path, past MAX_PATH where long paths are on.
    val buffer = allocArray<WCHARVar>(32768)
    val length = GetModuleFileNameW(module.reinterpret(), buffer, 32768u)
    if (length == 0u || length >= 32768u) return null
    FilePath.of(buffer.toKString()).parent
}

/** A function of this module, whose address names it. */
private fun moduleMark() {}

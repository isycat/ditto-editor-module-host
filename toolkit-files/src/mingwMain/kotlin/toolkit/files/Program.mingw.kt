package toolkit.files

import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.windows.GetCurrentProcess
import platform.windows.GetModuleFileNameW
import platform.windows.GetModuleHandleW
import platform.windows.GetProcAddress
import platform.windows.HANDLE
import platform.windows.HMODULE
import platform.windows.HMODULEVar
import platform.windows.WCHARVar

// Windows: the program's executable, or the program's library where a single-file launcher runs the program in its own
// process (toolkit-single-native, program.h), which ships beside it. Asked from any other library, as a plugin's that
// brings this code itself, the answer is the program's too.
@OptIn(ExperimentalForeignApi::class)
actual fun programDirectory(): FilePath? = memScoped {
    // Windows' longest path, past MAX_PATH where long paths are on.
    val buffer = allocArray<WCHARVar>(32768)
    val length = GetModuleFileNameW(programLibrary, buffer, 32768u)
    if (length == 0u || length >= 32768u) return null
    FilePath.of(buffer.toKString()).parent
}

/**
 * The library a single-file launcher runs as the program: the first loaded one with the function the launcher calls. Null
 * where the program is its executable. The launcher loads it before any of its code runs, so the answer doesn't change.
 */
@OptIn(ExperimentalForeignApi::class)
private val programLibrary: HMODULE? by lazy {
    // Windows 7's and later, which the headers Kotlin/Native reads name otherwise.
    val list = GetProcAddress(GetModuleHandleW("kernel32.dll"), "K32EnumProcessModules")
        ?.reinterpret<CFunction<(HANDLE?, CPointer<HMODULEVar>, UInt, CPointer<UIntVar>) -> Int>>() ?: return@lazy null
    memScoped {
        val most = 4096
        val modules = allocArray<HMODULEVar>(most)
        val bytes = alloc<UIntVar>()
        if (list(GetCurrentProcess(), modules, (most * sizeOf<HMODULEVar>()).toUInt(), bytes.ptr) == 0) return@memScoped null
        val count = minOf((bytes.value.toLong() / sizeOf<HMODULEVar>()).toInt(), most)
        (0 until count).firstNotNullOfOrNull { i -> modules[i]?.takeIf { GetProcAddress(it, "toolkit_program_main") != null } }
    }
}

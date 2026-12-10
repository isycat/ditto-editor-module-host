@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.libraries

import kotlinx.cinterop.COpaquePointer
import toolkit.files.FilePath

/**
 * A native library loaded into the process through the system's own loader, with no JNI: `dlopen` on Linux and macOS,
 * `LoadLibraryExW` on Windows. [function] gives the address of a C function it exports, which the caller calls through
 * its C type (`function("taplo_format")!!.reinterpret<CFunction<(...) -> ...>>()`). A library a native program loads
 * exports C functions (`extern "C"`), not JNI's.
 */
class NativeLibrary internal constructor(
    /** The library's file. */
    val file: FilePath,
    private var handle: COpaquePointer?,
) {
    /** The address of the C function [name] exports; null where it exports none of that name. */
    fun function(name: String): COpaquePointer? {
        val loaded = checkNotNull(handle) { "${file.text} was closed" }
        return librarySymbol(loaded, name)
    }

    /** Lets the library go: the system unloads it once nothing else holds it. Its functions must not be called after. */
    fun close() {
        handle?.let(::closeLibrary)
        handle = null
    }

    companion object {
        /**
         * Loads the library [file], with what it needs from its own directory and the system's; throws
         * [NativeLibraryProblem] with the system's reason where it cannot.
         */
        fun load(file: FilePath): NativeLibrary {
            if (!isFile(file.text)) throw NativeLibraryProblem("${file.text} is not there")
            val handle = openLibrary(file.text) ?: throw NativeLibraryProblem("${file.text} did not load: ${loaderError()}")
            return NativeLibrary(file, handle)
        }

        /** Loads the library called [name] from the program's directory ([NativeLibraries.file]). */
        fun load(name: String): NativeLibrary =
            load(NativeLibraries.file(name) ?: throw NativeLibraryProblem("${NativeLibraries.fileName(name)} is not in the program's directory"))
    }
}

/** A native library that could not be loaded, and why, as the system said it. */
class NativeLibraryProblem(message: String) : Exception(message)

internal expect fun openLibrary(path: String): COpaquePointer?

internal expect fun librarySymbol(handle: COpaquePointer, name: String): COpaquePointer?

internal expect fun closeLibrary(handle: COpaquePointer)

/** The system's reason the last load failed. */
internal expect fun loaderError(): String

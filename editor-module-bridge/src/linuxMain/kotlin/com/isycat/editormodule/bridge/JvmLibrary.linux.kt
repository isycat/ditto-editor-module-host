@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceFailure
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.toKString
import platform.posix.F_OK
import platform.posix.RTLD_NOW
import platform.posix.access
import platform.posix.dlerror
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.free
import platform.posix.getenv
import platform.posix.realpath

// Linux: libjvm.so in the home's lib/server; `java` on the path is a link into its home, followed to it.
internal actual object JvmLibrary {
    actual val PATH_SEPARATOR = ":"

    actual fun homeAsTerminal(): String? = getenv("JAVA_HOME")?.toKString()?.takeIf { it.isNotEmpty() }
        ?: getenv("PATH")?.toKString().orEmpty().split(':').filter { it.isNotEmpty() }.firstNotNullOfOrNull { directory ->
            realPath("$directory/java")?.removeSuffix("/bin/java")?.takeIf { exists(libraryIn(it)) }
        }

    actual fun libraryIn(home: String) = "$home/lib/server/libjvm.so"

    actual fun load(library: String, symbol: String): COpaquePointer {
        val handle = dlopen(library, RTLD_NOW) ?: throw ServiceFailure("Could not load $library", dlerror()?.toKString().orEmpty())
        return dlsym(handle, symbol) ?: throw ServiceFailure("$library has no $symbol", dlerror()?.toKString().orEmpty())
    }

    private fun exists(path: String) = access(path, F_OK) == 0

    private fun realPath(path: String): String? = realpath(path, null)?.let { resolved ->
        try { resolved.toKString() } finally { free(resolved) }
    }
}

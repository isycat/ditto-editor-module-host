@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceFailure
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.toKString
import platform.Foundation.NSFileManager
import platform.posix.F_OK
import platform.posix.RTLD_NOW
import platform.posix.access
import platform.posix.dlerror
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.free
import platform.posix.getenv
import platform.posix.realpath

// macOS: libjvm.dylib in the home's lib/server. /usr/bin/java is the system's stub, which runs the newest Java installed
// (as java_home finds it, in /Library/Java/JavaVirtualMachines): the same here, after JAVA_HOME and the path.
internal actual object JvmLibrary {
    actual val PATH_SEPARATOR = ":"

    private const val INSTALLED = "/Library/Java/JavaVirtualMachines"

    actual fun homeAsTerminal(): String? = getenv("JAVA_HOME")?.toKString()?.takeIf { it.isNotEmpty() }
        ?: getenv("PATH")?.toKString().orEmpty().split(':').filter { it.isNotEmpty() }.firstNotNullOfOrNull { directory ->
            realPath("$directory/java")?.removeSuffix("/bin/java")?.takeIf { exists(libraryIn(it)) }
        }
        ?: NSFileManager.defaultManager.contentsOfDirectoryAtPath(INSTALLED, null).orEmpty()
            .map { "$INSTALLED/$it/Contents/Home" }.filter { exists(libraryIn(it)) }.maxWithOrNull(compareBy(::featureOf))

    actual fun libraryIn(home: String) = "$home/lib/server/libjvm.dylib"

    actual fun load(library: String, symbol: String): COpaquePointer {
        val handle = dlopen(library, RTLD_NOW) ?: throw ServiceFailure("Could not load $library", dlerror()?.toKString().orEmpty())
        return dlsym(handle, symbol) ?: throw ServiceFailure("$library has no $symbol", dlerror()?.toKString().orEmpty())
    }

    /** A JDK's feature release from its directory's name (temurin-21.jdk, jdk-25.jdk), for the newest to win. */
    private fun featureOf(home: String): Int = Regex("""\d+""").find(home.removePrefix("$INSTALLED/"))?.value?.toIntOrNull() ?: 0

    private fun exists(path: String) = access(path, F_OK) == 0

    private fun realPath(path: String): String? = realpath(path, null)?.let { resolved ->
        try { resolved.toKString() } finally { free(resolved) }
    }
}

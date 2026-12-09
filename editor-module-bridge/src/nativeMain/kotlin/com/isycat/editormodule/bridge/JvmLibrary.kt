@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.bridge

import kotlinx.cinterop.COpaquePointer

/**
 * Where a Java's JVM library is and how it loads, each system's own (JvmLibrary.linux.kt, .apple.kt, .mingw.kt): the
 * Java a terminal here would run, its JVM library in that home, and the library's entry point loaded.
 */
internal expect object JvmLibrary {
    /** What separates a class path's entries. */
    val PATH_SEPARATOR: String

    /** The Java home a terminal here would run: JAVA_HOME's, else that of the first `java` on the path with a JVM library; null where none. */
    fun homeAsTerminal(): String?

    /** The JVM library in [home]. */
    fun libraryIn(home: String): String

    /** [symbol] of [library], loaded; throws ServiceFailure where it cannot be. */
    fun load(library: String, symbol: String): COpaquePointer
}

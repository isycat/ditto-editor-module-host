@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.host

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import platform.posix.fclose
import platform.posix.fgets
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.getenv
import platform.posix.remove
import platform.posix.rmdir
import kotlin.random.Random
import kotlin.test.Test
import toolkit.files.FilePath

/** Reads the first line of [path] with C's stdio, as native code of a module's own does. */
private fun readLine(path: String): String = memScoped {
    val file = fopen(path, "r") ?: error("no $path")
    try {
        val line = allocArray<ByteVar>(256)
        fgets(line, 256, file)?.toKString().orEmpty()
    } finally {
        fclose(file)
    }
}

private fun writeLine(path: String, text: String) {
    val file = fopen(path, "w") ?: error("can't write $path")
    try {
        fputs(text, file)
    } finally {
        fclose(file)
    }
}

/**
 * A module in native code alone, reading and writing its files with C's stdio, as a native host links it in: listed
 * in the program's own module list ([HostExtensions.of]), with no reflection.
 */
class NativeOnlyModule : com.isycat.editormodule.extension.EditorExtension by LineModule(
    "test.native",
    read = { _, file -> readLine(file.text) },
    write = { _, file, text -> writeLine(file.text, text) },
)

class NativeModuleTest {
    @Test
    fun aNativeModuleLoadsInANativeHost() = runTest {
        // The system's directory for temporary files: TMPDIR on Linux and macOS, TEMP on Windows.
        val temporary = (getenv("TMPDIR") ?: getenv("TEMP"))?.toKString()?.trimEnd('/', '\\') ?: "/tmp"
        val directory = "$temporary/native-module-${Random.nextLong().toULong()}"
        toolkit.files.systemFiles.makeDirectories(FilePath.of(directory))
        val file = "$directory/today.line"
        writeLine(file, "first")
        try {
            checkModuleLoads(NativeOnlyModule(), NativeHost(Dispatchers.Unconfined), FilePath.of(file)) { readLine(file) }
        } finally {
            remove(file)
            rmdir(directory)
        }
    }
}

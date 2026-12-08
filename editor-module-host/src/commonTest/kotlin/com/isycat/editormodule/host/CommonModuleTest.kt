package com.isycat.editormodule.host

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import toolkit.files.FilePath

/** A module in common code loads in a host on every target the host has: the JVM, a browser and macOS native. */
class CommonModuleTest {
    @Test
    fun aCommonModuleLoadsOnThisTarget() = runTest {
        val host = MemoryHost()
        val file = FilePath.of("/notes/today.line")
        host.files.files[file] = "first".encodeToByteArray()
        val module = LineModule(
            "test.common",
            read = { context, at -> context.files.read(at).decodeToString() },
            write = { context, at, text -> context.files.write(at, text.encodeToByteArray()) },
        )
        checkModuleLoads(module, host, file) { host.files.files.getValue(file).decodeToString() }
    }
}

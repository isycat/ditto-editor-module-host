package com.isycat.editormodule.host

import com.isycat.editormodule.extension.EditorExtension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.util.ServiceLoader
import kotlin.test.Test
import kotlin.test.assertNotNull
import toolkit.files.filePath
import toolkit.files.path

/**
 * A module in the JVM's code alone, reading and writing its files with java.nio, found as a JVM host finds its modules:
 * by ServiceLoader, from its jar's `META-INF/services` (here the tests' own).
 */
class JvmOnlyModule : EditorExtension by LineModule(
    "test.jvm",
    read = { _, file -> Files.readString(file.path) },
    write = { _, file, text -> Files.writeString(file.path, text) },
)

class JvmModuleTest {
    @Test
    fun aJvmModuleIsFoundByServiceLoaderAndLoadsOnTheJvm() = runTest {
        val module = assertNotNull(ServiceLoader.load(EditorExtension::class.java).firstOrNull { it.id == "test.jvm" }, "listed in META-INF/services")
        val directory = Files.createTempDirectory("jvm-module")
        try {
            val file = directory.resolve("today.line").also { Files.writeString(it, "first") }
            checkModuleLoads(module, DesktopHost(Dispatchers.Unconfined), file.filePath) { Files.readString(file) }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}

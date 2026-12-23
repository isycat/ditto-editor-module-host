@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.files

import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import platform.posix.chmod
import platform.posix.stat
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A file saved over keeps its permissions, as the JVM's save keeps them: the executable stays one, the private file private. */
class PermissionsTest {
    private val store = NativeFileStore(Dispatchers.Unconfined)

    private fun mode(path: FilePath): Int = memScoped {
        val info = alloc<stat>()
        check(stat(path.text, info.ptr) == 0)
        info.st_mode.toInt() and 4095
    }

    @Test
    fun aFileMadeReadOnlyIsNotReplaced() = runTest {
        val temporary = NativeFiles.environment("TMPDIR") ?: "/tmp"
        val root = FilePath.of(temporary).resolve("toolkit-read-only-${Random.nextLong().toULong()}")
        val file = root.resolve("plant")
        try {
            store.write(file, byteArrayOf(1))
            chmod(file.text, 292.convert()) // 0444
            for (write in listOf<suspend () -> Unit>({ store.write(file, byteArrayOf(2)) }, { store.writeUnflushed(file, byteArrayOf(2)) })) {
                val failure = assertFailsWith<FileProblem> { write() }
                assertEquals("$file can't be written: the file is read-only", failure.message)
                assertContentEquals(byteArrayOf(1), store.read(file))
                assertEquals(292, mode(file), "it keeps its mode")
                assertEquals(listOf("plant"), store.entries(root).map { it.path.name }, "nothing is left beside it")
            }
        } finally {
            for (entry in store.entries(root)) store.delete(entry.path)
            store.delete(root)
        }
    }

    @Test
    fun aFileWrittenOverKeepsItsPermissions() = runTest {
        val temporary = NativeFiles.environment("TMPDIR") ?: "/tmp"
        val root = FilePath.of(temporary).resolve("toolkit-permissions-${Random.nextLong().toULong()}")
        try {
            for (bits in listOf(493, 384, 416)) { // 0755, 0600, 0640
                val file = root.resolve("file-$bits")
                store.write(file, byteArrayOf(1))
                chmod(file.text, bits.convert())
                store.write(file, byteArrayOf(2, 3))
                assertContentEquals(byteArrayOf(2, 3), store.read(file))
                assertEquals(bits, mode(file), "written over, the file keeps its mode")
            }
        } finally {
            for (entry in store.entries(root)) store.delete(entry.path)
            store.delete(root)
        }
    }
}

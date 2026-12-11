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

/** A file saved over keeps its permissions, as the JVM's save keeps them: the executable stays one, the private file private. */
class PermissionsTest {
    private val store = NativeFileStore(Dispatchers.Unconfined)

    private fun mode(path: FilePath): Int = memScoped {
        val info = alloc<stat>()
        check(stat(path.text, info.ptr) == 0)
        info.st_mode.toInt() and 4095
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

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.files

import kotlinx.cinterop.convert
import platform.windows.FILE_ATTRIBUTE_NORMAL
import platform.windows.FILE_ATTRIBUTE_READONLY
import platform.windows.SetFileAttributesW
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A file with Windows' read-only attribute is not saved over. */
class ReadOnlyTest {
    @Test
    fun aFileMadeReadOnlyIsNotReplaced() {
        val root = FilePath.of(checkNotNull(NativeFiles.environment("TEMP"))).resolve("toolkit-read-only-${Random.nextLong().toULong()}")
        val file = root.resolve("plant")
        try {
            Disk.write(file, byteArrayOf(1))
            SetFileAttributesW(file.text, FILE_ATTRIBUTE_READONLY.convert())
            val failure = assertFailsWith<FileProblem> { Disk.write(file, byteArrayOf(2)) }
            assertEquals("$file can't be written: the file is read-only", failure.message)
            assertContentEquals(byteArrayOf(1), Disk.read(file))
            assertEquals(listOf("plant"), Disk.entries(root).map { it.path.name }, "nothing is left beside it")
        } finally {
            SetFileAttributesW(file.text, FILE_ATTRIBUTE_NORMAL.convert())
            Disk.delete(file)
            Disk.delete(root)
        }
    }
}

package toolkit.files

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [Disk]'s calls, the same on the JVM and natively, in a temporary directory of the system's. */
class DiskTest {
    @Test
    fun writesReadsListsMovesAndDeletes() = runTest {
        val dir = Disk.realPath(systemFiles.temporaryDirectory("disk-test"))
        val file = dir.resolve("a/b/file.bin")
        Disk.write(file, byteArrayOf(1, 2, 3, 4, 5))
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), Disk.read(file))
        assertContentEquals(byteArrayOf(3, 4), Disk.read(file, 2, 2))
        assertContentEquals(byteArrayOf(5), Disk.read(file, 4, 10))
        assertEquals(FileKind.FILE, Disk.kind(file))
        assertEquals(FileKind.DIRECTORY, Disk.kind(dir.resolve("a")))
        assertEquals(5L, Disk.size(file))
        assertTrue((Disk.modified(file) ?: 0) > 0)
        val large = dir.resolve("large.bin")
        val bytes = ByteArray(200_001) { (it * 7).toByte() }
        Disk.write(large, bytes)
        assertEquals(Sha256.hex(bytes), Disk.sha256(large))
        Disk.delete(large)
        // Written again, it is replaced whole, and nothing is left beside it.
        Disk.write(file, byteArrayOf(9))
        assertEquals(listOf("file.bin"), Disk.entries(dir.resolve("a/b")).map { it.path.name })
        val moved = dir.resolve("a/moved.bin")
        Disk.move(file, moved)
        assertNull(Disk.kind(file))
        assertContentEquals(byteArrayOf(9), Disk.read(moved))
        assertEquals(listOf("b" to FileKind.DIRECTORY, "moved.bin" to FileKind.FILE), Disk.entries(dir.resolve("a")).map { it.path.name to it.kind }.sortedBy { it.first })
        Disk.delete(moved)
        Disk.delete(moved)
        assertNull(Disk.size(moved))
        assertNull(Disk.modified(moved))
        assertFailsWith<FileProblem> { Disk.read(moved) }
        Disk.makeDirectories(dir.resolve("c/d"))
        assertEquals(FileKind.DIRECTORY, Disk.kind(dir.resolve("c/d")))
        for (gone in listOf("c/d", "c", "a/b", "a")) Disk.delete(dir.resolve(gone))
        Disk.delete(dir)
        assertNull(Disk.kind(dir))
    }
}

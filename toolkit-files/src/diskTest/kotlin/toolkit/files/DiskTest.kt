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
        val dir = Disk.temporaryDirectory("disk-test")
        // A new empty directory, as a real path, whose name starts as asked.
        assertEquals(dir, Disk.realPath(dir))
        assertTrue(dir.name.startsWith("disk-test"))
        assertEquals(emptyList(), Disk.list(dir))
        val file = dir.resolve("a/b/file.bin")
        Disk.write(file, byteArrayOf(1, 2, 3, 4, 5))
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), Disk.read(file))
        assertContentEquals(byteArrayOf(3, 4), Disk.read(file, 2, 2))
        assertContentEquals(byteArrayOf(5), Disk.read(file, 4, 10))
        assertEquals(FileKind.FILE, Disk.kind(file))
        assertEquals(FileKind.DIRECTORY, Disk.kind(dir.resolve("a")))
        assertEquals(5L, Disk.size(file))
        assertTrue((Disk.modified(file) ?: 0) > 0)
        // Set to a moment of the caller's, to the millisecond, as a cache marks a file it read.
        Disk.setModified(file, 1_700_000_000_123)
        assertEquals(1_700_000_000_123, Disk.modified(file))
        val large = dir.resolve("large.bin")
        val bytes = ByteArray(200_001) { (it * 7).toByte() }
        Disk.write(large, bytes)
        assertEquals(Sha256.hex(bytes), Disk.sha256(large))
        val stat = checkNotNull(Disk.stat(large))
        assertEquals(FileKind.FILE, stat.kind)
        assertEquals(200_001L, stat.size)
        // As finely as the system keeps it, and the same moment as the coarser call says.
        assertEquals(Disk.modified(large), stat.modifiedNanos / 1_000_000)
        assertEquals(listOf(stat), Disk.list(dir).filter { it.path.name == "large.bin" })
        assertEquals(FileKind.DIRECTORY, Disk.stat(dir.resolve("a"))?.kind)
        assertNull(Disk.stat(dir.resolve("none")))
        assertNull(Disk.stat(dir.resolve("none/deeper")))
        assertTrue(Disk.sameFile(large, dir.resolve("a/../large.bin")))
        assertTrue(!Disk.sameFile(large, file))
        // Copied whole into a new directory, and over a file already there, nothing left beside it.
        val copy = dir.resolve("copies/large.bin")
        Disk.copy(large, copy)
        assertContentEquals(bytes, Disk.read(copy))
        Disk.copy(file, copy)
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), Disk.read(copy))
        assertEquals(listOf("large.bin"), Disk.entries(dir.resolve("copies")).map { it.path.name })
        assertFailsWith<FileProblem> { Disk.copy(dir.resolve("none"), copy) }
        Disk.delete(copy)
        Disk.delete(dir.resolve("copies"))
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

    @Test
    fun aDirectoryBrowsedShowsWhatAPersonSees() {
        val dir = Disk.temporaryDirectory("browse-test")
        Disk.makeDirectories(dir.resolve("plants"))
        val file = dir.resolve("Birch.plant")
        Disk.write(file, byteArrayOf(1, 2, 3))
        Disk.setModified(file, 1_700_000_000_123)
        val rows = Disk.browse(dir).associateBy { it.path.name }
        assertEquals(setOf("plants", "Birch.plant"), rows.keys)
        val birch = rows.getValue("Birch.plant")
        assertEquals(file, birch.path)
        assertEquals(listOf<Any>(false, 3L, 1_700_000_000_123, false), listOf(birch.isDirectory, birch.size, birch.modified, birch.hidden))
        val plants = rows.getValue("plants")
        assertEquals(listOf<Any>(true, -1L, false), listOf(plants.isDirectory, plants.size, plants.hidden))
        assertTrue(plants.modified > 1_700_000_000_123)
        val gone = assertFailsWith<FileProblem> { Disk.browse(dir.resolve("gone")) }
        assertEquals(FileProblem.Reason.MISSING, gone.reason)
        Disk.delete(file)
        Disk.delete(dir.resolve("plants"))
        Disk.delete(dir)
    }

    @Test
    fun aPathIsAbsoluteUnderARootOfTheComputers() {
        val roots = Disk.roots()
        val here = Disk.absolute(FilePath.of("some/file.txt"))
        assertTrue(here.isAbsolute, "$here")
        assertEquals("file.txt", here.name)
        assertTrue(roots.any { here.startsWith(it) }, "$here under one of $roots")
        assertEquals(here, Disk.absolute(here))
        assertTrue(roots.any { Disk.kind(it) == FileKind.DIRECTORY }, "$roots")
    }
}

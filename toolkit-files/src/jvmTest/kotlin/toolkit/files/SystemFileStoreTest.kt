package toolkit.files

import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SystemFileStoreTest {
    private val store = SystemFileStore()

    @Test
    fun writesReadsListsAndDeletes() = runTest {
        val root = Files.createTempDirectory("toolkit-store").toRealPath().filePath
        try {
            val oak = root.resolve("plants/oak.plant")
            store.write(oak, byteArrayOf(1, 2, 3))
            assertContentEquals(byteArrayOf(1, 2, 3), store.read(oak))
            assertEquals(FileKind.DIRECTORY, store.kind(root.resolve("plants")))
            assertEquals(FileKind.FILE, store.kind(oak))
            val listed = store.entries(root.resolve("plants")).single()
            assertEquals(oak, listed.path)
            assertEquals(3L, listed.size)
            assertEquals(oak, oak.path.filePath, "a path converts there and back")
            store.delete(oak)
            assertNull(store.kind(oak))
            assertFailsWith<FileProblem> { store.read(oak) }
        } finally {
            root.path.toFile().deleteRecursively()
        }
    }

    @Test
    fun aFileMadeReadOnlyIsNotReplaced() = runTest {
        val root = Files.createTempDirectory("toolkit-store").toRealPath().filePath
        val file = root.resolve("plant")
        try {
            store.write(file, byteArrayOf(1))
            assertTrue(file.path.toFile().setReadOnly())
            for (write in listOf<suspend () -> Unit>({ store.write(file, byteArrayOf(2)) }, { store.writeUnflushed(file, byteArrayOf(2)) })) {
                val failure = assertFailsWith<FileProblem> { write() }
                assertEquals("$file can't be read or written: the file is read-only", failure.message)
                assertContentEquals(byteArrayOf(1), store.read(file))
                assertEquals(listOf("plant"), store.entries(root).map { it.path.name }, "nothing is left beside it")
            }
            // Made writable again, it is written, by the same way.
            assertTrue(file.path.toFile().setWritable(true))
            store.write(file, byteArrayOf(3))
            assertContentEquals(byteArrayOf(3), store.read(file))
        } finally {
            file.path.toFile().setWritable(true)
            root.path.toFile().deleteRecursively()
        }
    }

    @Test
    fun aFileWrittenOverKeepsItsPermissions() = runTest {
        if ("unix" !in java.nio.file.FileSystems.getDefault().supportedFileAttributeViews()) return@runTest
        val root = Files.createTempDirectory("toolkit-store").toRealPath().filePath
        try {
            for (bits in listOf(493, 384, 416, 1005)) { // 0755, 0600, 0640, 01755
                val file = root.resolve("file-$bits")
                store.write(file, byteArrayOf(1))
                for (write in listOf<suspend () -> Unit>({ store.write(file, byteArrayOf(2)) }, { store.writeUnflushed(file, byteArrayOf(2)) })) {
                    Files.setAttribute(file.path, "unix:mode", bits)
                    write()
                    assertEquals(bits, Files.getAttribute(file.path, "unix:mode") as Int and 4095, "written over, the file keeps its mode")
                }
            }
        } finally {
            root.path.toFile().deleteRecursively()
        }
    }

    @Test
    fun appendsAreInTheFileAsTheyReturnAndAddToWhatWasThere() = runTest {
        val root = Files.createTempDirectory("toolkit-store").toRealPath().filePath
        val log = root.resolve("logs/run.log")
        val first = store.appending(log)
        first.append("one\n")
        assertEquals("one\n", Files.readString(log.path), "in the file before anything waits")
        first.append("twö\n")
        first.close()
        first.append("after closing\n")
        val again = store.appending(log)
        again.append("three\n")
        again.close()
        assertEquals("one\ntwö\nthree\n", store.read(log).decodeToString())
        root.path.toFile().deleteRecursively()
    }

    @Test
    fun temporaryTimesRealPathsCopiesAndWalks() = runTest { checkTemporaryTimesRealPathsCopiesAndWalks(store) }
}

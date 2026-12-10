package toolkit.files

import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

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

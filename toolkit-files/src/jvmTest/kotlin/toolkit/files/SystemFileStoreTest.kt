package toolkit.files

import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SystemFileStoreTest {
    @Test
    fun writesReadsListsAndDeletes() = runTest {
        val root = Files.createTempDirectory("toolkit-store").toRealPath().filePath
        try {
            val oak = root.resolve("plants/oak.plant")
            SystemFileStore.write(oak, byteArrayOf(1, 2, 3))
            assertContentEquals(byteArrayOf(1, 2, 3), SystemFileStore.read(oak))
            assertEquals(FileKind.DIRECTORY, SystemFileStore.kind(root.resolve("plants")))
            assertEquals(FileKind.FILE, SystemFileStore.kind(oak))
            val listed = SystemFileStore.entries(root.resolve("plants")).single()
            assertEquals(oak, listed.path)
            assertEquals(3L, listed.size)
            assertEquals(oak, oak.path.filePath, "a path converts there and back")
            SystemFileStore.delete(oak)
            assertNull(SystemFileStore.kind(oak))
            assertFailsWith<FileProblem> { SystemFileStore.read(oak) }
        } finally {
            root.path.toFile().deleteRecursively()
        }
    }
}

package toolkit.files

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class NativeFileStoreTest {
    private val store = NativeFileStore(Dispatchers.Unconfined)

    /** A directory of its own under the system's temporary one. */
    private fun scratch(): FilePath {
        val temporary = NativeFiles.environment("TMPDIR") ?: NativeFiles.environment("TEMP") ?: "/tmp"
        return FilePath.of(temporary).resolve("toolkit-store-${Random.nextLong().toULong()}")
    }

    @Test
    fun writesReadsListsReplacesAndDeletes() = runTest {
        val root = scratch()
        val oak = root.resolve("plants/oak.plant")
        store.write(oak, byteArrayOf(1, 2, 3))
        assertContentEquals(byteArrayOf(1, 2, 3), store.read(oak))
        assertEquals(FileKind.DIRECTORY, store.kind(root.resolve("plants")))
        assertEquals(FileKind.FILE, store.kind(oak))
        val listed = store.entries(root.resolve("plants")).single()
        assertEquals(oak, listed.path, "nothing of the write left beside it")
        assertEquals(3L, listed.size)
        val big = ByteArray(200_000) { it.toByte() }
        store.write(oak, big)
        assertContentEquals(big, store.read(oak), "written whole over the old, past one read's chunk")
        store.write(root.resolve("plants/empty.txt"), ByteArray(0))
        assertContentEquals(ByteArray(0), store.read(root.resolve("plants/empty.txt")))
        store.delete(oak)
        store.delete(root.resolve("plants/empty.txt"))
        assertNull(store.kind(oak))
        assertFailsWith<FileProblem> { store.read(oak) }
        store.delete(oak)
        store.delete(root.resolve("plants"))
        store.delete(root)
        assertNull(store.kind(root))
    }

    @Test
    fun preferencesAreKeptInTheirDirectory() {
        val directory = scratch()
        val preferences = Preferences(directory)
        assertNull(preferences.read("theme"))
        preferences.write("theme", "dark")
        assertEquals("dark", Preferences(directory).read("theme"))
        NativeFiles.delete(directory.resolve("theme").text)
        NativeFiles.delete(directory.text)
    }

    @Test
    fun appendsAreInTheFileAsTheyReturnAndAddToWhatWasThere() = runTest {
        val root = scratch()
        val log = root.resolve("logs/run.log")
        val first = store.appending(log)
        first.append("one\n")
        assertEquals("one\n", store.read(log).decodeToString(), "in the file before anything waits")
        first.append("twö\n")
        first.close()
        first.append("after closing\n")
        val again = store.appending(log)
        again.append("three\n")
        again.close()
        assertEquals("one\ntwö\nthree\n", store.read(log).decodeToString())
        store.delete(log)
        store.delete(root.resolve("logs"))
        store.delete(root)
    }

    @Test
    fun temporaryTimesRealPathsCopiesAndWalks() = runTest { checkTemporaryTimesRealPathsCopiesAndWalks(store) }
}

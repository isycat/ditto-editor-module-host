package toolkit.updates

import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What an update replaces: the single file the person has, under whatever name, never what it unpacked. */
class ProgramOfTest {
    private val directory = Disk.temporaryDirectory("program-of")
    private val key = "0123456789abcdef".repeat(2)
    private val unpacked = directory.resolve("apps/sample-$key/sample")
    private val renamed = directory.resolve("sample (1)")

    init {
        Disk.write(unpacked, ByteArray(10))
        Disk.write(renamed, "MSSINGLE".encodeToByteArray() + ByteArray(16) + key.encodeToByteArray() + ByteArray(8))
    }

    @AfterTest
    fun cleanUp() = remove(directory)

    private fun remove(path: FilePath) {
        if (Disk.kind(path) == FileKind.DIRECTORY) for (inside in Disk.entries(path)) remove(inside.path)
        Disk.delete(path)
    }

    @Test
    fun aRenamedSingleFileIsTheProgram() = assertEquals(renamed, programOf(unpacked, renamed.text))

    @Test
    fun aSingleFileOfTheSameNameIsTheProgram() {
        // Its key says otherwise once an update has put a new version there while this one runs.
        val same = directory.resolve("sample")
        assertEquals(same, programOf(unpacked, same.text))
    }

    @Test
    fun whatASingleFileUnpackedIsNeverReplaced() {
        assertNull(programOf(unpacked, null))
        assertNull(programOf(unpacked, directory.resolve("another").text), "started from another program, which inherits that one's")
    }

    @Test
    fun aProgramThatIsOneFileByItselfIsReplaced() {
        val alone = directory.resolve("alone/sample")
        Disk.write(alone, ByteArray(10))
        assertEquals(alone, programOf(alone, null))
        Disk.write(directory.resolve("alone/libsample.so"), ByteArray(10))
        Disk.write(directory.resolve("alone/sample.dll"), ByteArray(10))
        assertNull(programOf(alone, null))
    }
}

package toolkit.shell

import toolkit.files.Disk
import toolkit.files.FilePath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A program knows the single file it was unpacked from by the key both carry, not by the name the person gave that file. */
class UnpackedProgramsTest {
    private val directory = Disk.temporaryDirectory("unpacked")
    private val single = directory.resolve("sample (1)")
    private val key = "0123456789abcdef".repeat(2)

    @AfterTest
    fun cleanUp() {
        Disk.delete(single)
        Disk.delete(directory)
    }

    private fun trailer(mark: String = "MSSINGLE", key: String = this.key) = mark.encodeToByteArray() + ByteArray(16) { 0x80.toByte() } + key.encodeToByteArray() + ByteArray(8)

    private fun at(path: String) = FilePath.of(path)

    @Test
    fun aSingleFileIsKnownByItsKeyWhateverItsName() {
        Disk.write(single, ByteArray(1000) { it.toByte() } + trailer())
        assertTrue(UnpackedPrograms.isOf(at("/home/x/.sample/apps/sample-$key/sample"), single))
        assertTrue(UnpackedPrograms.isOf(at("/home/x/apps/sample-$key/bin/sample"), single))
        assertFalse(UnpackedPrograms.isOf(at("/home/x/apps/sample-${"f".repeat(32)}/sample"), single), "another version's or app's")
        assertFalse(UnpackedPrograms.isOf(at("/usr/bin/sample"), single))
    }

    @Test
    fun anotherFileUnpackedNothing() {
        val program = at("/home/x/apps/sample-$key/sample")
        assertFalse(UnpackedPrograms.isOf(program, single), "no such file")
        for (bytes in listOf(ByteArray(0), ByteArray(63), ByteArray(500), trailer("MSSINGLC"), trailer(key = "not a key in hexadecimal digits!"))) {
            Disk.write(single, bytes)
            assertFalse(UnpackedPrograms.isOf(program, single))
        }
    }

    @Test
    fun anUnpackedDirectoryIsKnownByItsName() {
        val unpacked = listOf("/home/x/.sample/apps/sample-$key/sample", "/home/x/apps/sample-$key/bin/sample")
        val not = listOf("/home/x/apps/sample/sample", "/home/x/apps/sample-$key", "/home/x/sample-$key/sample", "/opt/apps/sample-1.2/sample")
        assertEquals(unpacked, (unpacked + not).filter { UnpackedPrograms.isUnpacked(at(it)) })
    }
}

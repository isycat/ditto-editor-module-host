package toolkit.files

import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking

class ZipEntriesTest {
    @Test
    fun aZipsNamesAreReadFromItsDirectoryAloneAsFromItsWhole() = runBlocking {
        val dir = Files.createTempDirectory("zip-entries")
        try {
            val zip = dir.resolve("examples.zip")
            val names = listOf("feature-tour/", "feature-tour/feature-tour.moonshine", "feature-tour/cells/0.txt", "café/é.txt")
            ZipOutputStream(Files.newOutputStream(zip)).use { out ->
                out.setComment("c".repeat(300))
                for (name in names) {
                    out.putNextEntry(ZipEntry(name))
                    // Enough stored after each that the directory is far from the start.
                    if (!name.endsWith("/")) out.write(ByteArray(200_000) { (it * 31).toByte() })
                    out.closeEntry()
                }
            }
            assertEquals(names, ZipEntries.names(zip.filePath, SystemFileStore()))
            assertEquals(names, ZipEntries.names(Files.readAllBytes(zip)))
            assertEquals(emptyList(), ZipEntries.names(ByteArray(100)), "no zip")
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun aPartOfAFileIsReadWithoutTheRest() = runBlocking {
        val dir = Files.createTempDirectory("read-part")
        try {
            val file = dir.resolve("bytes")
            val bytes = ByteArray(10_000) { it.toByte() }
            Files.write(file, bytes)
            val store = SystemFileStore()
            assertContentEquals(bytes.copyOfRange(9_000, 9_100), store.read(file.filePath, 9_000, 100))
            assertContentEquals(bytes.copyOfRange(9_950, 10_000), store.read(file.filePath, 9_950, 100), "fewer where it ends")
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}

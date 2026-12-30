package toolkit.files

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TemporaryFilesTest {
    @Test
    fun whatARunLeftGoesAfterAMonth() {
        val home = Disk.temporaryDirectory("temporary-files")
        try {
            val directory = TemporaryFiles.within(home)
            assertEquals(home.resolve("temp"), directory)
            Disk.write(directory.resolve("left/inside/file"), byteArrayOf(1))
            Disk.write(directory.resolve("new"), byteArrayOf(1))
            val now = checkNotNull(Disk.modified(directory.resolve("new")))
            val month = 31L * 24 * 60 * 60 * 1000
            Disk.setModified(directory.resolve("new"), now + month)
            TemporaryFiles.sweep(directory, now)
            assertEquals(2, Disk.list(directory).size)
            TemporaryFiles.sweep(directory, now + month)
            assertEquals(listOf("new"), Disk.list(directory).map { it.path.name })
            TemporaryFiles.sweep(directory, now + 3 * month)
            assertTrue(Disk.list(directory).isEmpty())
        } finally {
            Disk.delete(home.resolve("temp"))
            Disk.delete(home)
        }
    }
}

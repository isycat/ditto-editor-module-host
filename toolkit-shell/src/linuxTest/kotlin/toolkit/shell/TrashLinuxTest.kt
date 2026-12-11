@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.toKString
import platform.posix.F_OK
import platform.posix.access
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.getenv
import platform.posix.getpid
import platform.posix.mkdir
import platform.posix.setenv
import toolkit.files.FilePath
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The desktop's trash as GIO keeps it, in a data directory of the test's own (XDG_DATA_HOME), so no one's trash is touched. */
class TrashLinuxTest {
    private val dir = "/tmp/toolkit-shell-trash-${getpid()}"
    private var data: String? = null

    @BeforeTest
    fun dataDirectory() {
        mkdir(dir, 0x1edu)
        data = getenv("XDG_DATA_HOME")?.toKString()
        setenv("XDG_DATA_HOME", "$dir/data", 1)
    }

    @AfterTest
    fun restore() {
        if (data == null) platform.posix.unsetenv("XDG_DATA_HOME") else setenv("XDG_DATA_HOME", data!!, 1)
        waitFor(listOf("rm", "-rf", dir))
    }

    private fun exists(path: String) = access(path, F_OK) == 0

    @Test
    fun aFileMovesToTheTrashWithItsInfo() {
        val file = "$dir/note.txt"
        fopen(file, "w")!!.also { fputs("x", it); fclose(it) }
        assertTrue(moveToTrash(FilePath.of(file)))
        assertFalse(exists(file))
        assertTrue(exists("$dir/data/Trash/files/note.txt"))
        assertTrue(exists("$dir/data/Trash/info/note.txt.trashinfo"))
    }

    @Test
    fun aFileThatIsNotThereIsNotMoved() {
        assertEquals(false, moveToTrash(FilePath.of("$dir/missing.txt")))
    }
}

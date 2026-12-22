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
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The recycle bin itself, so only on CI's runner, which is thrown away: a test never fills a person's bin. */
class TrashMingwTest {
    @Test
    fun aFileMovesToTheRecycleBinAndAMissingOneDoesNot() {
        if (getenv("GITHUB_ACTIONS")?.toKString() != "true") return
        val directory = getenv("TEMP")!!.toKString()
        val file = "$directory\\toolkit-shell-trash-${getpid()}.txt"
        fopen(file, "w")!!.also { fputs("x", it); fclose(it) }
        assertTrue(moveToTrash(FilePath.of(file)))
        assertFalse(access(file, F_OK) == 0)
        assertFalse(moveToTrash(FilePath.of("$directory\\toolkit-shell-missing-${getpid()}.txt")))
    }
}

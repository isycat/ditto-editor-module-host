@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.files

import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import platform.posix.EIO
import platform.posix.MAP_ANONYMOUS
import platform.posix.MAP_FAILED
import platform.posix.MAP_PRIVATE
import platform.posix.PROT_READ
import platform.posix._SC_PAGESIZE
import platform.posix.mmap
import platform.posix.munmap
import platform.posix.strerror
import platform.posix.sysconf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * A file whose read fails part way, as a failing disk's does: the process's own memory as Linux's `/proc/self/mem` gives
 * it, a page that is there and then one that is not, whose read ends in EIO.
 */
class ReadPartWayTest {
    @Test
    fun aFileThatFailsPartWayIsNotReturnedShort() {
        val memory = FilePath.of("/proc/self/mem")
        val page = sysconf(_SC_PAGESIZE)
        val pages = mmap(null, (2 * page).convert(), PROT_READ, MAP_PRIVATE or MAP_ANONYMOUS, -1, 0)
        check(pages != null && pages != MAP_FAILED)
        val start = pages.toLong()
        check(munmap(kotlinx.cinterop.interpretCPointer<kotlinx.cinterop.ByteVar>(pages.rawValue + page), page.convert()) == 0)
        try {
            assertEquals(page.toInt(), Disk.read(memory, start, page.toInt()).size, "the first page reads")
            val failure = assertFailsWith<FileProblem> { Disk.read(memory, start, 2 * page.toInt()) }
            assertEquals("$memory can't be read or written: ${checkNotNull(strerror(EIO)).toKString()}", failure.message)
        } finally {
            munmap(pages, page.convert())
        }
    }
}

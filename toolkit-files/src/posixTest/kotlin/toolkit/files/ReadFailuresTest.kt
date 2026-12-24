@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.files

import kotlinx.cinterop.toKString
import platform.posix.EISDIR
import platform.posix.strerror
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A read the system refuses once the file is open is told, never taken for the file's end. A directory opens, and refuses every read. */
class ReadFailuresTest {
    @Test
    fun aReadTheSystemRefusesIsTold() {
        val directory = Disk.temporaryDirectory("read-failures")
        val why = checkNotNull(strerror(EISDIR)).toKString()
        try {
            val reads = listOf<Pair<String, () -> Unit>>(
                "whole" to { Disk.read(directory) },
                "a part" to { Disk.read(directory, 0L, 10) },
                "its SHA-256" to { Disk.sha256(directory) },
            )
            for ((what, read) in reads) {
                val failure = assertFailsWith<FileProblem>(what) { read() }
                assertEquals("$directory can't be read or written: $why", failure.message, what)
            }
        } finally {
            Disk.delete(directory)
        }
    }
}

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.files

import kotlinx.cinterop.toKString
import platform.posix.EFBIG
import platform.posix.SIGXFSZ
import platform.posix.SIG_IGN
import platform.posix.signal
import platform.posix.strerror
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A write the system stops part way is told in its own words, of the file saved. */
class SaveFailuresTest {
    /** Runs [work] with no file of this process let past [bytes], as a full disk stops one: the write fails with EFBIG. */
    private fun <T> withFilesUpTo(bytes: Int, work: () -> T): T {
        // Without this the signal that comes with the refusal ends the process.
        val handler = signal(SIGXFSZ, SIG_IGN)
        val before = limitFileSize(bytes.toULong())
        try {
            return work()
        } finally {
            limitFileSize(before)
            signal(SIGXFSZ, handler)
        }
    }

    @Test
    fun aWriteTheSystemStopsIsToldInItsWordsOfTheFileSaved() {
        val root = Disk.temporaryDirectory("save-failures")
        val file = root.resolve("plant")
        val source = root.resolve("source")
        val why = checkNotNull(strerror(EFBIG)).toKString()
        try {
            Disk.write(file, byteArrayOf(1))
            Disk.write(source, ByteArray(LARGE))
            val writes = listOf<Pair<String, () -> Unit>>(
                "refused as it is written" to { Disk.write(file, ByteArray(LARGE)) },
                "refused as it is flushed" to { Disk.write(file, ByteArray(SMALL)) },
                "refused as it closes" to { Disk.writeUnflushed(file, ByteArray(SMALL)) },
                "refused as it is copied" to { Disk.copy(source, file) },
            )
            for ((what, write) in writes) {
                val failure = withFilesUpTo(SMALL / 2) { assertFailsWith<FileProblem>(what) { write() } }
                assertEquals("$file can't be read or written: $why", failure.message, what)
                assertEquals(why, failure.why, what)
                assertContentEquals(byteArrayOf(1), Disk.read(file), "$what: the old file stays")
                assertEquals(setOf("plant", "source"), Disk.entries(root).map { it.path.name }.toSet(), "$what: nothing is left beside it")
            }
        } finally {
            for (entry in Disk.entries(root)) Disk.delete(entry.path)
            Disk.delete(root)
        }
    }

    private companion object {
        /** More than the C library's buffer holds: it goes to the system as it is written. */
        const val LARGE = 200_000

        /** Less than that: it goes to the system at the flush or the close. */
        const val SMALL = 1_000
    }
}

/** Has the system let no file of this process past [bytes] (RLIMIT_FSIZE), which each system's bindings name elsewhere; the limit before. */
internal expect fun limitFileSize(bytes: ULong): ULong

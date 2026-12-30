package toolkit.files

import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * A program's own directory for temporary files on Windows, whose system names one among its application data: `temp` in
 * the product's directory ([Product.home][within]). What a run that ended without tidying up left there goes after a month.
 */
internal object TemporaryFiles {
    private var swept = false

    /** The directory in the product's [home], made where there is none. */
    fun within(home: FilePath): FilePath {
        val directory = home.resolve("temp")
        Disk.makeDirectories(directory)
        if (!swept) {
            swept = true
            runCatching { sweep(directory) }
        }
        return directory
    }

    /** Removes what in [directory] last changed over a month before [now], in ms since 1970. */
    @OptIn(ExperimentalTime::class)
    fun sweep(directory: FilePath, now: Long = Clock.System.now().toEpochMilliseconds()) {
        for (left in Disk.list(directory)) if (now - left.modifiedNanos / 1_000_000 > A_MONTH) runCatching { remove(left) }
    }

    /** Removes [left] with what is in it; a link goes, not what it leads to. */
    private fun remove(left: FileStat) {
        if (left.kind == FileKind.DIRECTORY) for (inside in Disk.list(left.path)) remove(inside)
        Disk.delete(left.path)
    }

    private const val A_MONTH = 30L * 24 * 60 * 60 * 1000
}

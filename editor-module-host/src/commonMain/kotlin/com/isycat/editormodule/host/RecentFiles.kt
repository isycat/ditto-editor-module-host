package com.isycat.editormodule.host

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import toolkit.files.FilePath

/** A [file] or directory opened lately; [missing] while it is not where it was, as one deleted or on a drive that is not connected. */
@Immutable
class RecentFile(val file: FilePath, val missing: Boolean) {
    override fun equals(other: Any?): Boolean = other is RecentFile && other.file == file && other.missing == missing
    override fun hashCode(): Int = file.hashCode() * 31 + missing.hashCode()
    override fun toString(): String = if (missing) "$file, missing" else "$file"
}

/**
 * What was opened lately, the latest first: [kept] at first, at most [most], given to [keep] as it changes. One that is
 * missing stays, as a drive may be connected again. On the interface's thread alone.
 */
internal class RecentFiles(kept: List<FilePath>, private val most: Int, private val keep: (List<FilePath>) -> Unit) {
    var all: List<RecentFile> by mutableStateOf(kept.take(most).map { RecentFile(it, missing = false) })
        private set

    /** Those still there. */
    val there: List<FilePath> get() = all.filter { !it.missing }.map { it.file }

    /** Puts [file], open now, first. */
    fun note(file: FilePath) = change(listOf(RecentFile(file, missing = false)) + all.filter { it.file != file })

    fun forget(file: FilePath) = change(all.filter { it.file != file })

    /** Has [now], which [file] was moved or renamed to, in its place. */
    fun found(file: FilePath, now: FilePath) =
        change(all.filter { it.file != now || it.file == file }.map { if (it.file == file) RecentFile(now, missing = false) else it })

    /** Looks for each, one after another, as [isThere] tells; what is said of one is marked as soon as it is known. */
    suspend fun look(isThere: suspend (FilePath) -> Boolean) {
        for (file in all.map { it.file }) {
            val missing = !isThere(file)
            if (all.any { it.file == file && it.missing != missing }) all = all.map { if (it.file == file) RecentFile(file, missing) else it }
        }
    }

    private fun change(to: List<RecentFile>) {
        all = to.take(most)
        keep(all.map { it.file })
    }
}

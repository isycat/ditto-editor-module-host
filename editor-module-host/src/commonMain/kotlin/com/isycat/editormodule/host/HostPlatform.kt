package com.isycat.editormodule.host

import kotlin.coroutines.CoroutineContext
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore

/**
 * What a host needs of the platform it runs on (docs/multiplatform.md, decision 4): its files, where they are read and
 * written, which of a directory's files a person sees, and the system's file manager. [systemHost] is the platform's own;
 * a test gives its own.
 */
interface HostPlatform {
    /** The files documents are read from and written to. */
    val files: FileStore

    /** Where files are read and written: off the interface's thread, one at a time, so none holds the window. */
    val opening: CoroutineContext

    /**
     * The files in [directory] and below that the person's file view shows (no dotfiles, nothing git ignores), in path
     * order; reading stops where [going] turns false.
     */
    suspend fun filesOf(directory: FilePath, going: () -> Boolean): List<FilePath>

    /**
     * Has the person allow the program to use [path] where the platform asks them each run, as a browser does for a
     * directory of the computer: called from the click or key that opens or saves it, as a browser asks only then.
     * Whether it may be used: always where the program may use what the person may. A failure where it can't be, as a
     * directory no longer there.
     */
    suspend fun allow(path: FilePath): Boolean = true

    /** Whether there is a file manager to show a file in ([reveal]); without one, no menu offers it. */
    val hasFileManager: Boolean get() = true

    /** Whether a program ends itself, as Quit does; a page goes as the person closes it, so its menu offers no Quit. */
    val quits: Boolean get() = true

    /** Shows [file] in the system's file manager, selected in its directory; [failed] says why it could not. */
    fun reveal(file: FilePath, failed: (String) -> Unit)

    /**
     * Whether it hands the person a file as a download ([download]): a browser does, whose pages keep their files where
     * nothing else on the computer reaches them.
     */
    val downloads: Boolean get() = false

    /** Hands the person a file called [name] that holds [bytes], as a download, where it can ([downloads]); a failure where it can't. */
    suspend fun download(name: String, bytes: ByteArray): Unit = throw FileProblem("There are no downloads here")

    /** Where Save as starts for a document that is no file's: the person's documents directory. */
    fun documentsDirectory(): FilePath

    /** Why [failure] happened, in the system's few words ("No space left on device"); null where it says none. */
    fun reason(failure: Throwable): String? = failure.message

}

/** The platform's own [HostPlatform]: the computer's files and file manager on the desktop, the origin's files in a browser. */
expect val systemHost: HostPlatform

/** Runs [work] while holding [lock] against other threads, where the platform has them. */
internal expect inline fun <T> locked(lock: Any, work: () -> T): T

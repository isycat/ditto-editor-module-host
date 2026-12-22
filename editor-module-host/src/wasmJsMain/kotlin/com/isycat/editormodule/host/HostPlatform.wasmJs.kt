package com.isycat.editormodule.host

import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.CoroutineContext
import toolkit.files.BrowserFileStore
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.text.loc

/**
 * A browser's: the origin's private files, every call answered later on the page's one thread. A directory's files are
 * those not hidden (no dotfiles); its files are no git checkout.
 */
open class BrowserHost : HostPlatform {
    override val files: FileStore = BrowserFileStore

    override val opening: CoroutineContext = Dispatchers.Default

    override suspend fun filesOf(directory: FilePath, going: () -> Boolean): List<FilePath> {
        val out = ArrayList<FilePath>()
        suspend fun walk(at: FilePath) {
            for (entry in files.entries(at).sortedBy { it.path.name }) {
                if (!going()) return
                if (entry.path.name.startsWith('.')) continue
                if (entry.kind == FileKind.DIRECTORY) walk(entry.path) else out += entry.path
            }
        }
        walk(directory)
        return out.sortedBy { it.relativeTo(directory) }
    }

    /** A browser has no file manager to show a file in. */
    override val hasFileManager: Boolean get() = false

    /** The person closes the page; it cannot close itself. */
    override val quits: Boolean get() = false

    override fun reveal(file: FilePath, failed: (String) -> Unit) = failed("A browser has no file manager to show {file} in".loc("file" to file.name))

    override fun documentsDirectory(): FilePath = FilePath.of("/")

}

actual val systemHost: HostPlatform = BrowserHost()

/** A browser runs a page's code on one thread: nothing to hold. */
internal actual inline fun <T> locked(lock: Any, work: () -> T): T = work()

package com.isycat.editormodule.host

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.CoroutineContext
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.files.NativeFileStore

/**
 * A native desktop program's: the computer's files through the system's own calls, read on one IO thread at a time
 * (a test's own context, at once). A directory's files are those not hidden (no dotfiles), as a page's.
 */
open class NativeHost(override val opening: CoroutineContext = Dispatchers.IO.limitedParallelism(1)) : HostPlatform {
    override val files: FileStore = NativeFileStore(opening)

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

    override fun reveal(file: FilePath, failed: (String) -> Unit) {
        toolkit.shell.Outside.reveal(file, failed)
    }

    override fun documentsDirectory(): FilePath = toolkit.shell.documentsDirectory()

    override fun finish(work: suspend () -> Unit) {
        runBlocking(opening) { work() }
    }
}

actual val systemHost: HostPlatform = NativeHost()

/**
 * The one lock the host's native code holds while it changes what several threads read: reentrant, so code holding it may
 * take it again. Short work only, as on the JVM.
 */
@PublishedApi
internal val hostLock: SynchronizedObject = SynchronizedObject()

internal actual inline fun <T> locked(lock: Any, work: () -> T): T = synchronized(hostLock, work)

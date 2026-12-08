@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.host

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import platform.posix.PTHREAD_MUTEX_RECURSIVE
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock
import platform.posix.pthread_mutexattr_init
import platform.posix.pthread_mutexattr_settype
import platform.posix.pthread_mutexattr_t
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
 * The one lock the host's native code holds while it changes what several threads read: a recursive POSIX mutex, so
 * code holding it may take it again. Short work only, as on the JVM.
 */
@PublishedApi
internal val hostLock: pthread_mutex_t = nativeHeap.alloc<pthread_mutex_t>().also { lock ->
    memScoped {
        val attributes = alloc<pthread_mutexattr_t>()
        pthread_mutexattr_init(attributes.ptr)
        pthread_mutexattr_settype(attributes.ptr, PTHREAD_MUTEX_RECURSIVE)
        pthread_mutex_init(lock.ptr, attributes.ptr)
    }
}

internal actual inline fun <T> locked(lock: Any, work: () -> T): T {
    pthread_mutex_lock(hostLock.ptr)
    try {
        return work()
    } finally {
        pthread_mutex_unlock(hostLock.ptr)
    }
}

package com.isycat.editormodule.host

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore
import toolkit.files.GitIgnore
import toolkit.files.NativeFileStore

/**
 * A native desktop program's: the computer's files through the system's own calls, read on one IO thread at a time
 * (a test's own context, at once). A directory's files are those the person's file view shows
 * ([toolkit.ui.FileVisibility]: no dotfiles, nothing git ignores, until they show them), as on the JVM.
 */
open class NativeHost(override val opening: CoroutineContext = Dispatchers.IO.limitedParallelism(1)) : HostPlatform {
    override val files: FileStore = NativeFileStore(opening)

    override suspend fun filesOf(directory: FilePath, going: () -> Boolean): List<FilePath> {
        // Made here, on the interface's thread, where it is made first, as the JVM's does (DesktopHost.filesOf says why).
        val visibility = toolkit.ui.FileVisibility.shared
        return withContext(Dispatchers.IO) {
            val shown = visibility.filter(GitIgnore.of(directory, files = files))
            val out = ArrayList<FilePath>()
            suspend fun walk(at: FilePath) {
                if (!going()) return
                // One it may not read, or gone since it was listed, is left out.
                val entries = try { files.entries(at) } catch (_: FileProblem) { return }
                val shows = shown.within(at)
                for (entry in entries) {
                    if (!going()) return
                    val isDirectory = entry.kind == FileKind.DIRECTORY
                    if (!shows(entry.path.name, isDirectory)) continue
                    if (isDirectory) walk(entry.path) else out += entry.path
                }
            }
            walk(directory)
            out.sortedBy { it.relativeTo(directory) }
        }
    }

    override fun reveal(file: FilePath, failed: (String) -> Unit) {
        toolkit.shell.Outside.reveal(file, failed)
    }

    override fun documentsDirectory(): FilePath = toolkit.shell.documentsDirectory()

}

actual val systemHost: HostPlatform = NativeHost()

/**
 * The one lock the host's native code holds while it changes what several threads read: reentrant, so code holding it may
 * take it again. Short work only, as on the JVM.
 */
@PublishedApi
internal val hostLock: SynchronizedObject = SynchronizedObject()

internal actual inline fun <T> locked(lock: Any, work: () -> T): T = synchronized(hostLock, work)

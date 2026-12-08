package com.isycat.editormodule.host

import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.FileSystemException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.files.SystemFileStore
import toolkit.files.filePath
import toolkit.files.path

/** The desktop's: the computer's files through java.nio, read on one of Java's IO threads at a time. */
open class DesktopHost(override val opening: CoroutineContext = Dispatchers.IO.limitedParallelism(1)) : HostPlatform {
    override val files: FileStore = SystemFileStore(opening)

    override suspend fun filesOf(directory: FilePath, going: () -> Boolean): List<FilePath> {
        // Made here, on the interface's thread, where it is made first: its state made on the reading thread would be
        // newer than the frame being composed, which then fails to read it and stops drawing the window.
        val visibility = toolkit.ui.FileVisibility.shared
        val root = directory.path
        return withContext(Dispatchers.IO) {
            val shown = visibility.filter(toolkit.files.GitIgnore.of(root))
            val out = ArrayList<Path>()
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes) =
                    if (!going()) FileVisitResult.TERMINATE
                    else if (dir == root || shown.shows(dir, true)) FileVisitResult.CONTINUE else FileVisitResult.SKIP_SUBTREE

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isRegularFile && shown.shows(file, false)) out.add(file)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: java.io.IOException) = FileVisitResult.CONTINUE
            })
            out.sortBy { root.relativize(it).joinToString("/") }
            out.map { it.filePath }
        }
    }

    override fun reveal(file: FilePath, failed: (String) -> Unit) {
        toolkit.shell.Outside.reveal(file.path, failed)
    }

    override fun documentsDirectory(): FilePath = com.isycat.editormodule.documentsDirectory().filePath

    override fun reason(failure: Throwable): String? =
        generateSequence(failure) { it.cause }.firstNotNullOfOrNull { (it as? FileSystemException)?.reason } ?: failure.message

    override fun finish(work: suspend () -> Unit) {
        runBlocking(opening) { work() }
    }
}

actual val systemHost: HostPlatform = DesktopHost()

@Suppress("NOTHING_TO_INLINE")
internal actual inline fun <T> locked(lock: Any, work: () -> T): T = synchronized(lock, work)

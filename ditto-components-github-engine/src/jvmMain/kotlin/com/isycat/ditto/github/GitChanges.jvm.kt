package com.isycat.ditto.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import toolkit.files.path
import java.nio.file.ClosedWatchServiceException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds
import java.nio.file.WatchKey
import java.nio.file.WatchService

/** Told by the system. */
internal actual fun gitChanges(gitDirectory: FilePath, ready: () -> Unit): Flow<Unit> = callbackFlow {
    val service = FileSystems.getDefault().newWatchService()
    val watch = GitWatch(gitDirectory.path, service)
    ready()
    val watching = launch(Dispatchers.IO) {
        var key = take(service)
        while (isActive && key != null) {
            if (watch.isChange(key)) trySend(Unit)
            key = if (key.reset()) take(service) else null
        }
    }
    awaitClose {
        service.close()
        watching.cancel()
    }
}

private fun take(service: WatchService): WatchKey? = try {
    service.take()
} catch (_: ClosedWatchServiceException) {
    null
} catch (_: InterruptedException) {
    null
}

private class GitWatch(private val gitDirectory: Path, private val service: WatchService) {
    private val watched = HashSet<Path>()

    init {
        watch(gitDirectory)
        listOf("refs/heads", "refs/tags", "refs/remotes").map(gitDirectory::resolve).filter(Files::isDirectory).forEach { refs ->
            runCatching { Files.walk(refs).use { all -> all.filter(Files::isDirectory).forEach(::watch) } }
        }
    }

    private fun watch(directory: Path) {
        if (!Files.isDirectory(directory) || !watched.add(directory)) return
        runCatching {
            directory.register(service, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_DELETE)
        }
    }

    /** Whether what [key] tells of is a change of the repository's state; a new directory of refs is watched from then on. */
    fun isChange(key: WatchKey): Boolean {
        val directory = key.watchable() as Path
        var change = false
        for (event in key.pollEvents()) {
            val name = (event.context() as? Path)?.toString() ?: continue
            if (name.endsWith(".lock")) continue
            val full = directory.resolve(name)
            if (full.startsWith(gitDirectory.resolve("refs"))) watch(full)
            if (directory != gitDirectory || name in GIT_STATE) change = true
        }
        return change
    }
}

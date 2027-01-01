package com.isycat.ditto.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStat
import kotlin.time.Duration.Companion.seconds

/** Looked at once a second: a handful of files and the refs not packed, which git keeps few. */
internal actual fun gitChanges(gitDirectory: FilePath, ready: () -> Unit): Flow<Unit> = flow {
    var before = stateOf(gitDirectory)
    ready()
    while (true) {
        delay(1.seconds)
        val now = stateOf(gitDirectory)
        if (now != before) emit(Unit)
        before = now
    }
}.flowOn(Dispatchers.IO)

private fun stateOf(gitDirectory: FilePath): List<FileStat> = buildList {
    GIT_STATE.forEach { name -> Disk.stat(gitDirectory.resolve(name))?.let(::add) }
    addAll(filesIn(gitDirectory.resolve("refs")))
}

private fun filesIn(directory: FilePath): List<FileStat> = try {
    Disk.list(directory).filterNot { it.path.name.endsWith(".lock") }.sortedBy { it.path }
        .flatMap { if (it.kind == FileKind.DIRECTORY) filesIn(it.path) else listOf(it) }
} catch (_: FileProblem) {
    // Gone while it was looked at: the next look sees it so.
    emptyList()
}

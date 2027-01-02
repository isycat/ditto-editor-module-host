package com.isycat.editormodule.host

import com.isycat.editormodule.extension.DocumentSnapshot
import toolkit.files.Appending
import toolkit.files.FileEntry
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore

/**
 * What this writes as [file], by file, with nothing written: [files] are as they are, and their files can be read. For a
 * document whose content is taken elsewhere than to its file, as to another runtime.
 */
suspend fun DocumentSnapshot.filesOf(files: FileStore, file: FilePath): Map<FilePath, ByteArray> =
    WrittenAside(files).also { write(it, file) }.taken()

/**
 * [base]'s files as they are, over which everything written stays in memory: what a document's snapshot writes is taken
 * from here ([taken]) with none of the program's files changed, and where [base] can't be written at all.
 */
internal class WrittenAside(private val base: FileStore) : FileStore {
    private val written = LinkedHashMap<FilePath, ByteArray>()
    private val made = LinkedHashSet<FilePath>()
    private val gone = HashSet<FilePath>()
    private val temporary = ArrayList<FilePath>()

    /** What was written and is still there, in the order written, without what lies in a [temporaryDirectory]. */
    fun taken(): Map<FilePath, ByteArray> = written.filterKeys { file -> temporary.none(file::startsWith) }

    private fun here(path: FilePath): FileKind? = when {
        path in written -> FileKind.FILE
        path in made || written.keys.any { it.startsWith(path) } -> FileKind.DIRECTORY
        else -> null
    }

    private suspend fun <T> below(path: FilePath, read: suspend () -> T): T =
        if (path in gone) throw FileProblem("There is no $path") else read()

    override suspend fun read(file: FilePath): ByteArray = written[file] ?: below(file) { base.read(file) }

    override suspend fun write(file: FilePath, bytes: ByteArray) {
        written[file] = bytes
        gone -= file
    }

    override suspend fun kind(path: FilePath): FileKind? = here(path) ?: if (path in gone) null else base.kind(path)

    override suspend fun entries(directory: FilePath): List<FileEntry> {
        val found = LinkedHashMap<FilePath, FileEntry>()
        val inMemory = here(directory) == FileKind.DIRECTORY
        if (!inMemory || base.kind(directory) == FileKind.DIRECTORY) {
            for (entry in base.entries(directory)) if (entry.path !in gone) found[entry.path] = entry
        }
        for (path in made + written.keys) {
            if (path == directory || !path.startsWith(directory)) continue
            val child = directory.resolve(path.names[directory.names.size])
            val bytes = written[child]
            found[child] = FileEntry(child, if (bytes != null) FileKind.FILE else FileKind.DIRECTORY, bytes?.size?.toLong() ?: 0L, 0L)
        }
        return found.values.toList()
    }

    override suspend fun makeDirectories(directory: FilePath) {
        made += directory
        gone -= directory
    }

    override suspend fun delete(path: FilePath) {
        written -= path
        made -= path
        gone += path
    }

    override suspend fun move(from: FilePath, to: FilePath) {
        when (kind(from)) {
            null -> throw FileProblem("There is no $from")
            FileKind.FILE -> {
                val bytes = read(from)
                delete(from)
                write(to, bytes)
            }
            FileKind.DIRECTORY -> {
                makeDirectories(to)
                for (entry in entries(from)) move(entry.path, to.resolve(entry.path.name))
                delete(from)
            }
        }
    }

    override suspend fun size(file: FilePath): Long? = written[file]?.size?.toLong() ?: if (file in gone) null else base.size(file)

    override suspend fun modified(path: FilePath): Long? = if (here(path) != null) 0L else if (path in gone) null else base.modified(path)

    override suspend fun realPath(path: FilePath): FilePath = if (here(path) != null) path else below(path) { base.realPath(path) }

    override suspend fun temporaryDirectory(prefix: String): FilePath =
        FilePath.of("/tmp").resolve("$prefix-${temporary.size}").also {
            temporary += it
            makeDirectories(it)
        }

    override fun appending(file: FilePath): Appending = object : Appending {
        private var open = true

        override fun append(text: String) {
            if (open) written[file] = (written[file] ?: ByteArray(0)) + text.encodeToByteArray()
        }

        override fun close() {
            open = false
        }
    }
}

/** What [snapshot] writes to [file], by path, where no file of [files] changes: for a program that has it written elsewhere. */
suspend fun writtenFiles(files: FileStore, snapshot: DocumentSnapshot, file: FilePath): Map<FilePath, ByteArray> =
    WrittenAside(files).also { snapshot.write(it, file) }.taken()

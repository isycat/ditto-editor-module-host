package toolkit.files

/** Copies the file at [from] to [to], written whole as [FileStore.write] writes, its directories made: held in memory between. */
suspend fun FileStore.copy(from: FilePath, to: FilePath) = write(to, read(from))

/**
 * Every file and directory under [directory], however deep, each directory before what is in it; a directory is gone
 * into only where [enter] says so (a build's output, a repository's own files left out). A directory that goes while it
 * is walked is left out, as an entry gone while listed is. A [FileProblem] where [directory] is no directory.
 */
suspend fun FileStore.walk(directory: FilePath, enter: (FileEntry) -> Boolean = { true }): List<FileEntry> {
    val out = ArrayList<FileEntry>()
    val left = ArrayDeque(listOf(entries(directory).sortedBy { it.path.text }))
    while (left.isNotEmpty()) {
        val level = left.removeLast()
        for ((i, entry) in level.withIndex()) {
            out += entry
            if (entry.kind == FileKind.DIRECTORY && enter(entry)) {
                val inside = try {
                    entries(entry.path).sortedBy { it.path.text }
                } catch (gone: FileProblem) {
                    if (kind(entry.path) != null) throw gone
                    emptyList()
                }
                left.addLast(level.subList(i + 1, level.size))
                left.addLast(inside)
                break
            }
        }
    }
    return out
}

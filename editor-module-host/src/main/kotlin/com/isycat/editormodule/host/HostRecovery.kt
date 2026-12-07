package com.isycat.editormodule.host

import com.isycat.editormodule.extension.EditorDocument
import toolkit.files.AtomicFiles
import java.nio.file.Files
import java.nio.file.Path
import java.util.IdentityHashMap
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/**
 * Work a program keeps against a crash: each open document with work unsaved written as its Save
 * writes it into a directory of this run's own under [directory], named by the run's process id, with a note of the file it
 * saves to and its title beside it. A document saved, closed or dropped takes its copy with it, and quitting takes the
 * run's directory. A run's directory that is there while no such process runs (or one that started after the directory was
 * made, the id used again) was left by a run that crashed or was killed: its copies are the work [left] offers back as
 * the program starts, and [claim] takes them for one run alone, should two start at once.
 */
class HostRecovery(
    val directory: Path,
    private val pid: Long = ProcessHandle.current().pid(),
    /** The largest file a copy is kept of, in bytes ([LARGEST]). */
    private val largest: Long = LARGEST,
) {
    /** This run's own directory. */
    val own: Path = directory.resolve(pid.toString())

    /** Each document's copy's name, by the document, as long as it has one. */
    private val names = IdentityHashMap<EditorDocument, String>()
    private var made = 0

    /**
     * Work a run that is no longer running left: its [copy], the [file] it saves to (null for one never saved), its
     * [title], and the id of the file type it was kept as ([com.isycat.editormodule.extension.FileDocumentType.id]), null where unknown.
     */
    class Kept(val copy: Path, val file: Path?, val title: String, val type: String? = null)

    /** Where [document]'s copy goes, a file with [extension]. On the interface's thread. */
    fun copyOf(document: EditorDocument, extension: String): Path =
        own.resolve(names.getOrPut(document) { "${++made}" } + "." + extension)

    /**
     * Notes beside [copy], just written, the [file] its document saves to (null for one never saved), its [title] and
     * its file [type]'s id. Off the interface's thread.
     */
    fun noted(copy: Path, file: Path?, title: String, type: String? = null) {
        AtomicFiles.write(note(copy), ((file?.toString() ?: "") + "\n" + title + "\n" + (type ?: "") + "\n").encodeToByteArray())
        val started = own.resolve(STARTED)
        if (!Files.exists(started)) ProcessHandle.current().info().startInstant().ifPresent { AtomicFiles.write(started, "$it\n".encodeToByteArray()) }
    }

    /** The copy of [document] it has, if any, which goes now it is saved, closed or dropped: the files to delete. */
    fun forget(document: EditorDocument): List<Path> {
        val name = names.remove(document) ?: return emptyList()
        return own.listFilesNamed(name)
    }

    /** Deletes [files], as [forget] names them. Off the interface's thread. */
    fun delete(files: List<Path>) {
        for (file in files) Files.deleteIfExists(file)
    }

    /** Deletes this run's directory, as the program quits with nothing unsaved. Off the interface's thread, or as it ends. */
    fun close() {
        names.clear()
        deleteDirectory(own)
    }

    /**
     * The work left by runs no longer running, each copy with its note. A copy whose note is missing or does not read
     * (the run ended between writing the two) is offered too, as work never saved, named by its copy. Reads the disk:
     * off the interface's thread.
     */
    fun left(): List<Kept> {
        if (!directory.isDirectory()) return emptyList()
        // A run that crashed after taking another's work ([claim]) holds that work in a directory of its own, offered too.
        val runs = directory.listDirectoryEntries().filter { it.isDirectory() && it != own && it.name != SET_ASIDE && !running(it) }
            .flatMap { run -> listOf(run) + run.listDirectoryEntries().filter { it.isDirectory() && it.name.startsWith(CLAIMED) } }
        return runs.flatMap { run ->
            run.listDirectoryEntries().filter { it.isRegularFile() && it.name.count { c -> c == '.' } == 1 }.sortedBy { it.name }.map { copy ->
                val lines = runCatching { Files.readAllLines(note(copy)) }.getOrDefault(emptyList())
                val file = lines.getOrNull(0)?.takeIf { it.isNotBlank() }?.let { runCatching { Path.of(it) }.getOrNull() }
                Kept(copy, file, lines.getOrNull(1).orEmpty().ifBlank { copy.name }, lines.getOrNull(2)?.takeIf { it.isNotBlank() })
            }
        }
    }

    /**
     * Takes the runs' directories [kept] came from for this run alone, moving each into its own directory, and returns the work
     * as it now lies; work another run took first is left out. Off the interface's thread.
     */
    fun claim(kept: List<Kept>): List<Kept> = kept.groupBy { it.copy.parent }.flatMap { (run, work) ->
        val to = own.resolve(CLAIMED + run.name)
        val moved = runCatching {
            Files.createDirectories(own)
            Files.move(run, to, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            // Taken from a run that had taken it and crashed: that run's directory, now empty, goes.
            val above = run.parent
            runCatching { if (run.name.startsWith(CLAIMED) && above != directory && above.listDirectoryEntries().all { it.name == STARTED }) deleteDirectory(above) }
        }.isSuccess
        if (moved) work.map { Kept(to.resolve(it.copy.name), it.file, it.title, it.type) } else emptyList()
    }

    /** Deletes the directories [kept] came from, once their work is opened again or let go. Off the interface's thread. */
    fun release(kept: List<Kept>) {
        for (run in kept.map { it.copy.parent }.distinct()) {
            deleteDirectory(run)
            // A crashed run's directory that held only work it had taken goes with it.
            val above = run.parent
            if (run.name.startsWith(CLAIMED) && above != own && above != directory && above.isDirectory() && above.listDirectoryEntries().all { it.name == STARTED }) deleteDirectory(above)
        }
    }

    /**
     * Moves the copy of work that does not open, with its note, into the recovery directory's [SET_ASIDE] directory, where the
     * person can find it and it is offered no more; where it now is. Off the interface's thread.
     */
    fun setAside(kept: Kept): Path {
        val aside = Files.createDirectories(directory.resolve(SET_ASIDE))
        val to = generateSequence(0) { it + 1 }.map { aside.resolve(if (it == 0) kept.copy.name else "${kept.copy.name.substringBefore('.')} $it.${kept.copy.name.substringAfter('.')}") }
            .first { !it.exists() }
        Files.move(kept.copy, to)
        val note = note(kept.copy)
        if (note.exists()) Files.move(note, note(to))
        return to
    }

    /**
     * Whether the run that made [run] is running: a process of its id that started when the run says it did ([STARTED]),
     * or, for a directory that does not say, before the directory was made.
     */
    private fun running(run: Path): Boolean {
        val id = run.name.toLongOrNull() ?: return true
        val process = ProcessHandle.of(id).orElse(null) ?: return false
        val started = process.info().startInstant().orElse(null) ?: return true
        val said = runCatching { java.time.Instant.parse(Files.readString(run.resolve(STARTED)).trim()) }.getOrNull()
        // A second's slack: the clocks' grains apart.
        if (said != null) return java.time.Duration.between(said, started).abs() <= java.time.Duration.ofSeconds(1)
        val made = runCatching { Files.readAttributes(run, java.nio.file.attribute.BasicFileAttributes::class.java).creationTime().toInstant() }.getOrNull()
            ?: return true
        // A second's slack: the directory is made after its run starts, the clocks' grains apart.
        return !started.isAfter(made.plusSeconds(1))
    }

    private fun note(copy: Path): Path = copy.resolveSibling(copy.name + NOTE)

    private fun Path.listFilesNamed(stem: String): List<Path> =
        if (!isDirectory()) emptyList() else listDirectoryEntries().filter { it.name.substringBefore('.') == stem }

    private fun deleteDirectory(run: Path) {
        if (!run.isDirectory()) return
        run.listDirectoryEntries().forEach { if (it.isDirectory()) deleteDirectory(it) else Files.deleteIfExists(it) }
        Files.deleteIfExists(run)
    }

    /** Whether [file] is too large to keep a copy of ([largest]); a file that is not there yet is not. Off the interface's thread. */
    fun tooLarge(file: Path): Boolean = runCatching { Files.size(file) > largest }.getOrDefault(false)

    companion object {
        /**
         * The largest file a copy is kept of, in bytes: past it, writing the whole of it again every so often costs the
         * disk more than the copy keeps safe, and its work waits for Save alone (docs/ux-standards.md U7).
         */
        const val LARGEST: Long = 256L shl 20

        /** In a run's directory, when its process started: what tells it from a later process given its id. */
        private const val STARTED = "started"

        /** What a copy's note adds to the copy's name. */
        private const val NOTE = ".from"

        /** What a crashed run's directory is named by, once this run took its work ([claim]). */
        private const val CLAIMED = "claimed-"

        /** Where work that does not open is moved to, out of the way ([setAside]). */
        private const val SET_ASIDE = "not opened"
    }
}

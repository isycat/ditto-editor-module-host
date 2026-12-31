package com.isycat.editormodule.host

import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.DocumentRecovery.Kept
import toolkit.files.FileEntry
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore

/**
 * Work a program keeps against a crash, the same on every platform: each open document with work unsaved written as its
 * Save writes it into a directory of this run's own under [directory], named by the run ([Runs.own]), with a note of the
 * file it saves to and its title beside it. A document saved, closed or dropped takes its copy with it, and quitting
 * takes the run's directory. A run's directory that is there while its run no longer runs was left by a run that
 * crashed or was killed: its copies are the work [left] offers back as the program starts, and [claim] takes them for
 * one run alone, should two start at once. Its files go through [files]: the computer's on the desktop, the origin's in
 * a browser.
 */
class HostRecovery(
    val directory: FilePath,
    private val files: FileStore = systemHost.files,
    private val runs: Runs = systemRuns,
    /** The largest file a copy is kept of, in bytes ([LARGEST]). */
    private val largest: Long = LARGEST,
    /** The most failed copies kept in [SET_ASIDE] before the oldest are removed ([MAX_SET_ASIDE]). */
    private val maxSetAside: Int = MAX_SET_ASIDE,
    /** The most bytes of failed copies kept in [SET_ASIDE] before the oldest are removed ([MAX_SET_ASIDE_BYTES]). */
    private val maxSetAsideBytes: Long = MAX_SET_ASIDE_BYTES,
) : DocumentRecovery {
    init {
        require(maxSetAside >= 1) { "maxSetAside must be at least 1: $maxSetAside" }
        require(maxSetAsideBytes >= 0L) { "maxSetAsideBytes must be non-negative: $maxSetAsideBytes" }
    }

    /** This run's own directory. */
    val own: FilePath = directory.resolve(runs.own)

    /** Each document's copy's name, by the document, as long as it has one. */
    private val names = ArrayList<Pair<EditorDocument, String>>()
    private var made = 0

    /** Where [document]'s copy goes, a file with [extension]. On the interface's thread. */
    override fun copyOf(document: EditorDocument, extension: String): FilePath {
        val name = locked(names) { names.firstOrNull { it.first === document }?.second ?: "${++made}".also { names += document to it } }
        return own.resolve("$name.$extension")
    }

    /**
     * Notes beside [copy], just written, the [file] its document saves to (null for one never saved), its [title] and
     * its file [type]'s id. Off the interface's thread.
     */
    override suspend fun noted(copy: FilePath, file: FilePath?, title: String, type: String?) {
        // Forgotten while it was being written, when there was nothing of it to delete yet: it goes now.
        if (locked(copyFiles) { copy.name.substringBefore('.') in forgotten }) return files.delete(copy)
        files.writeUnflushed(note(copy), ((file?.text ?: "") + "\n" + title + "\n" + (type ?: "") + "\n").encodeToByteArray())
        val late = locked(copyFiles) {
            (copy.name.substringBefore('.') in forgotten).also { late ->
                if (!late) for (written in listOf(copy, note(copy))) if (written !in copyFiles) copyFiles += written
            }
        }
        if (late) return delete(listOf(copy, note(copy)))
        val started = own.resolve(STARTED)
        val at = runs.started
        if (at != null && files.kind(started) == null) files.writeUnflushed(started, "$at\n".encodeToByteArray())
    }

    /** The copy of [document] it has, if any, which goes now it is saved, closed or dropped: the files to delete. */
    override fun forget(document: EditorDocument): List<FilePath> {
        val name = locked(names) {
            val index = names.indexOfFirst { it.first === document }
            if (index < 0) return emptyList()
            names.removeAt(index).second
        }
        // The copy and its note, whatever its extension.
        return locked(copyFiles) {
            forgotten += name
            copyFiles.filter { it.name.substringBefore('.') == name }.also { copyFiles -= it.toSet() }
        }
    }

    override fun leave(document: EditorDocument) {
        locked(names) { names.removeAll { it.first === document } }
    }

    /** The files of copies written so far, as [noted] heard of them, for [forget], which runs on the interface's thread. */
    private val copyFiles = ArrayList<FilePath>()

    /** The names of copies let go of, none given twice: one still being written then is deleted as [noted] hears of it. */
    private val forgotten = HashSet<String>()

    /** Deletes [files], as [forget] names them. Off the interface's thread. */
    override suspend fun delete(files: List<FilePath>) {
        for (file in files) this.files.delete(file)
    }

    /** Deletes this run's directory, as the program quits with nothing unsaved. Off the interface's thread, or as it ends. */
    override suspend fun close() {
        locked(names) { names.clear() }
        locked(copyFiles) { copyFiles.clear() }
        deleteDirectory(own)
    }

    /**
     * The work left by runs no longer running, each copy with its note. A copy whose note is missing or does not read
     * (the run ended between writing the two) is offered too, as work never saved, named by its copy. Also bounds
     * [SET_ASIDE] to [maxSetAside] and [maxSetAsideBytes]. Reads the disk: off the interface's thread.
     */
    override suspend fun left(): List<Kept> {
        if (files.kind(directory) != FileKind.DIRECTORY) return emptyList()
        runCatching { pruneSetAside() }
        // A run that crashed after taking another's work ([claim]) holds that work in a directory of its own, offered too.
        return workIn(directories(directory).filter { it != own && it.name != SET_ASIDE && !running(it) })
    }

    override suspend fun leftBy(run: String): List<Kept> =
        workIn(directories(directory).filter { it.name == run && it != own && it.name != SET_ASIDE })

    /** The work in the directories of [runs], and in those of work they had taken. */
    private suspend fun workIn(runs: List<FilePath>): List<Kept> {
        val runDirectories = runs.flatMap { run -> listOf(run) + directories(run).filter { it.name.startsWith(CLAIMED) } }
        return runDirectories.flatMap { run ->
            files.entries(run).filter { it.kind == FileKind.FILE && it.path.name.count { c -> c == '.' } == 1 && !saysStart(it.path) }.map { it.path }.sortedBy { it.name }.map { copy ->
                val lines = runCatching { files.read(note(copy)).decodeToString(throwOnInvalidSequence = true).lines() }.getOrDefault(emptyList())
                val file = lines.getOrNull(0)?.takeIf { it.isNotBlank() }?.let { runCatching { FilePath.of(it) }.getOrNull() }
                Kept(copy, file, lines.getOrNull(1).orEmpty().ifBlank { copy.name }, lines.getOrNull(2)?.takeIf { it.isNotBlank() })
            }
        }
    }

    /**
     * Takes the runs' directories [kept] came from for this run alone, moving each into its own directory, and returns the work
     * as it now lies; work another run took first is left out. Work nobody took that does not move is returned where it
     * lies: it opens rather than going unsaid. Off the interface's thread.
     */
    override suspend fun claim(kept: List<Kept>): List<Kept> = kept.groupBy { it.copy.parent!! }.flatMap { (run, work) ->
        val to = own.resolve(CLAIMED + run.name)
        val moved = runCatching {
            files.makeDirectories(own)
            files.move(run, to)
            // Taken from a run that had taken it and crashed: that run's directory, now empty, goes.
            val above = run.parent!!
            runCatching { if (run.name.startsWith(CLAIMED) && above != directory && files.entries(above).all { saysStart(it.path) }) deleteDirectory(above) }
        }.isSuccess
        when {
            moved -> work.map { Kept(to.resolve(it.copy.name), it.file, it.title, it.type) }
            files.kind(run) != null -> work
            else -> emptyList()
        }
    }

    /** Deletes the directories [kept] came from, once their work is opened again or let go. Off the interface's thread. */
    override suspend fun release(kept: List<Kept>) {
        for (run in kept.map { it.copy.parent!! }.distinct()) {
            deleteDirectory(run)
            // A crashed run's directory that held only work it had taken goes with it.
            val above = run.parent!!
            if (run.name.startsWith(CLAIMED) && above != own && above != directory && files.kind(above) == FileKind.DIRECTORY &&
                files.entries(above).all { saysStart(it.path) }
            ) deleteDirectory(above)
        }
    }

    /**
     * Moves the copy of work that does not open, with its note, into the recovery directory's [SET_ASIDE] directory, where the
     * person can find it and it is offered no more; where it now is. Prunes older copies in [SET_ASIDE] past
     * [maxSetAside] or [maxSetAsideBytes]. Off the interface's thread.
     */
    override suspend fun setAside(kept: Kept): FilePath {
        val aside = directory.resolve(SET_ASIDE)
        files.makeDirectories(aside)
        val copy = kept.copy
        var to = aside.resolve(copy.name)
        var n = 0
        while (files.kind(to) != null) to = aside.resolve("${copy.name.substringBefore('.')} ${++n}.${copy.name.substringAfter('.')}")
        files.move(copy, to)
        val note = note(copy)
        if (files.kind(note) != null) files.move(note, note(to))
        runCatching { pruneSetAside(keep = to) }
        return to
    }

    /**
     * Removes the oldest failed copies (with their [NOTE] notes) from [SET_ASIDE] past [maxSetAside] or
     * [maxSetAsideBytes], plus any orphaned note whose copy is gone. [keep], where given, is ordered first so a copy
     * just set aside is never immediately removed. Off the interface's thread.
     */
    private suspend fun pruneSetAside(keep: FilePath? = null) {
        val aside = directory.resolve(SET_ASIDE)
        if (files.kind(aside) != FileKind.DIRECTORY) return
        val entries = files.entries(aside).filter { it.kind == FileKind.FILE }
        val notesByCopyName = HashMap<String, FileEntry>()
        val payloads = ArrayList<FileEntry>()
        for (entry in entries) {
            val name = entry.path.name
            if (name.endsWith(NOTE)) notesByCopyName[name.removeSuffix(NOTE)] = entry else payloads += entry
        }
        val payloadNames = payloads.mapTo(HashSet()) { it.path.name }
        for ((copyName, noteEntry) in notesByCopyName) {
            if (copyName !in payloadNames) runCatching { files.delete(noteEntry.path) }
        }
        val ordered = payloads.sortedWith(
            compareByDescending<FileEntry> { it.path == keep }
                .thenByDescending { it.modified }
                .thenByDescending { it.path.name },
        )
        var keptCount = 0
        var keptBytes = 0L
        var exceeded = false
        for (entry in ordered) {
            val noteEntry = notesByCopyName[entry.path.name]
            val pairBytes = entry.size + (noteEntry?.size ?: 0L)
            if (!exceeded && keptCount < maxSetAside && (keptCount == 0 || keptBytes + pairBytes <= maxSetAsideBytes)) {
                keptCount++
                keptBytes += pairBytes
            } else {
                exceeded = true
                runCatching { files.delete(entry.path) }
                if (noteEntry != null) runCatching { files.delete(noteEntry.path) }
            }
        }
    }

    /** Whether the run that made [run] is running, as [runs] tells, by its name and when it said it started ([STARTED]). */
    private suspend fun running(run: FilePath): Boolean {
        val said = runCatching { files.read(run.resolve(STARTED)).decodeToString().trim() }.getOrNull()
        return runs.running(run.name, said)
    }

    /** Whether [file], in a run's directory, says when it started ([STARTED]), or is one a crash left half written (`started.saving`): never work. */
    private fun saysStart(file: FilePath): Boolean = file.name.substringBefore('.') == STARTED

    private fun note(copy: FilePath): FilePath = copy.sibling(copy.name + NOTE)

    private suspend fun directories(of: FilePath): List<FilePath> =
        if (files.kind(of) != FileKind.DIRECTORY) emptyList() else files.entries(of).filter { it.kind == FileKind.DIRECTORY }.map { it.path }

    private suspend fun deleteDirectory(run: FilePath) {
        if (files.kind(run) != FileKind.DIRECTORY) return
        for (entry in files.entries(run)) if (entry.kind == FileKind.DIRECTORY) deleteDirectory(entry.path) else files.delete(entry.path)
        files.delete(run)
    }

    /** Whether [file] is too large to keep a copy of ([largest]); a file that is not there yet is not. Off the interface's thread. */
    override suspend fun tooLarge(file: FilePath): Boolean = runCatching { (files.size(file) ?: 0L) > largest }.getOrDefault(false)

    companion object {
        /**
         * The largest file a copy is kept of, in bytes: past it, writing the whole of it again every so often costs the
         * disk more than the copy keeps safe, and its work waits for Save alone (docs/ux-standards.md U7).
         */
        const val LARGEST: Long = 256L shl 20

        /** The most failed copies kept in [SET_ASIDE] before the oldest are removed. */
        const val MAX_SET_ASIDE: Int = 20

        /** The most bytes of failed copies (with their notes) kept in [SET_ASIDE] before the oldest are removed. */
        const val MAX_SET_ASIDE_BYTES: Long = 256L shl 20

        /** In a run's directory, when its run started: what tells it from a later run given its process id. */
        private const val STARTED = "started"

        /** What a copy's note adds to the copy's name. */
        private const val NOTE = ".from"

        /** What a crashed run's directory is named by, once this run took its work ([claim]). */
        private const val CLAIMED = "claimed-"

        /** Where work that does not open is moved to, out of the way ([setAside]). */
        private const val SET_ASIDE = "not opened"
    }
}

/**
 * The program's runs, as the platform tells them, for the work kept against a crash: this run's name, and which others
 * still run. A process on the desktop; a page in a browser, each tab its own run.
 */
interface Runs {
    /** This run's name, which names its directory of kept work: one no other run has, or its work passes for this one's. */
    val own: String

    /** When this run started, as [running] reads it again, which tells it from a later run given its process id; null where nothing is given twice. */
    val started: String?

    /** Whether the run named [name], which said it started at [started] (null where it said nothing), still runs. A name no run of this platform has is no run's: not running. */
    suspend fun running(name: String, started: String?): Boolean

    companion object {
        /** A run named [name] that has ended, as a crashed one has: what a check stands for one with. */
        fun ended(name: String): Runs = object : Runs {
            override val own = name
            override val started: String? = null
            override suspend fun running(name: String, started: String?) = false
        }
    }
}

/**
 * A name for a run of the process [id] that no other run has: the id, and a random part. The system gives an id again,
 * at times at once, and a run named by it alone would take the work of a killed run for its own (EDITOR-188).
 */
internal fun processRunName(id: Long): String = "$id-${kotlin.random.Random.nextLong().toULong().toString(16)}"

/** The process of the run named [name]: by [processRunName], or by its id alone, as hosts up to 0.48.0 name theirs; null for no process's. */
internal fun processOfRun(name: String): Long? = name.substringBefore('-').toLongOrNull()

/** The platform's own [Runs]: processes on the desktop, tabs in a browser. */
expect val systemRuns: Runs

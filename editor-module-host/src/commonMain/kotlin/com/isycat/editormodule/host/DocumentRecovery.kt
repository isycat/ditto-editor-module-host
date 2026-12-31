package com.isycat.editormodule.host

import com.isycat.editormodule.extension.EditorDocument
import toolkit.files.FilePath

/**
 * Work a program keeps against a crash: each open document with work unsaved written as its Save writes it, with a note
 * of the file it saves to, its title and its type; offered back as the next run starts where the run that kept it ended
 * without quitting. On the desktop a [HostRecovery]. Bookkeeping ([copyOf], [forget]) is on the interface's thread; what
 * reads or writes files waits, off it.
 */
interface DocumentRecovery {
    /**
     * Work a run that is no longer running left: its [copy], the [file] it saves to (null for one never saved), its
     * [title], and the id of the file type it was kept as ([com.isycat.editormodule.extension.FileDocumentType.id]), null where unknown.
     */
    class Kept(val copy: FilePath, val file: FilePath?, val title: String, val type: String? = null)

    /** Where [document]'s copy goes, a file with [extension]. */
    fun copyOf(document: EditorDocument, extension: String): FilePath

    /** Notes beside [copy], just written, the [file] its document saves to (null for one never saved), its [title] and type's id. */
    suspend fun noted(copy: FilePath, file: FilePath?, title: String, type: String? = null)

    /** The copy of [document] it has, if any, which goes now it is saved, closed or dropped: the files to delete. */
    fun forget(document: EditorDocument): List<FilePath>

    /**
     * Holds [document] no longer, its copy kept as it is, as the program lets its documents go without quitting (another
     * project opened in place of theirs). From any thread. Nothing by default.
     */
    fun leave(document: EditorDocument) {}

    /** Deletes [files], as [forget] names them. */
    suspend fun delete(files: List<FilePath>)

    /** Deletes this run's work, as the program quits with nothing unsaved. */
    suspend fun close()

    /** The work left by runs no longer running, each copy with its note. */
    suspend fun left(): List<Kept>

    /**
     * The work kept by the run named [run] ([Runs.own]) alone, though its process may still be ending, which [left] leaves
     * out: for a program that starts itself again after a failure, with that run's name, and [claim]s what it opened again
     * so that it is not offered too. Only for a run that writes no more. None by default.
     */
    suspend fun leftBy(run: String): List<Kept> = emptyList()

    /** Takes [kept] for this run alone and returns it as it now lies; work another run took first is left out. */
    suspend fun claim(kept: List<Kept>): List<Kept>

    /** Deletes where [kept] came from, once its work is opened again or let go. */
    suspend fun release(kept: List<Kept>)

    /** Moves the copy of work that does not open, with its note, where the person can find it; where it now is. */
    suspend fun setAside(kept: Kept): FilePath

    /** Whether [file] is too large to keep a copy of; a file that is not there yet is not. */
    suspend fun tooLarge(file: FilePath): Boolean
}

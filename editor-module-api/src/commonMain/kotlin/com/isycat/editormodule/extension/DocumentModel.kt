package com.isycat.editormodule.extension

import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.text.loc
import toolkit.ui.model.DocumentHistory

/**
 * A document as data, as a module declares it (docs/module-api-split.md): its file, its tab's title, whether it has
 * unsaved changes, its own named undo, and how it saves. The editor's save prompt asks about it as the editor or its tab
 * closes, and saves it with Ctrl+S. What it shows is its [EditorDocument]'s, in the interface's API.
 */
interface DocumentModel : AutoCloseable, DocumentSaving {
    /**
     * The file it is the document of, absolute: for one never saved ([untitled]), where Save would put it, which Save
     * as starts at; null for one that is no file's.
     */
    val file: FilePath?

    /** Whether it has never been saved anywhere, so Save asks where, starting at [file]. */
    val untitled: Boolean get() = false

    /**
     * Its content as it stands, taken now, on the interface's thread, to write to any file: what the host's Save and
     * Save as write, and the copies it keeps against a crash (docs/ux-standards.md U7). Null for a document that cannot
     * be written elsewhere than its own file, which its [saveAndWait] writes.
     */
    fun snapshot(): DocumentSnapshot? = null

    /**
     * Its content as it stands, as [snapshot] takes it, for the copy the host keeps against a crash alone: a document that
     * writes its own file ([snapshot] null) gives its content here, so its unsaved work is kept as any other's. Never told
     * it was saved ([DocumentSnapshot.savedAs]). What Save writes, by default.
     */
    fun crashCopy(): DocumentSnapshot? = snapshot()

    /** Its tab's title, as the file's name. */
    override val title: String

    /** Its tab's tip, where it lies; null for where its [file] lies. */
    val tip: String? get() = null

    /** Whether it has changes its file does not hold. */
    override val dirty: Boolean

    /**
     * Its own undo, whose steps the History panel and Ctrl+Z take while it is in front; null for a document whose
     * content undoes as it is typed, as a text field's, which Ctrl+Z then leaves to it.
     */
    val undo: DocumentHistory?

    /**
     * Saves it where it writes its own file ([snapshot] null), as Save and closing its tab ask ([DocumentSaving]), and
     * returns once it has, saved or not. A document whose content the host writes ([snapshot]) is saved by the host and
     * never asked: by default it says so.
     */
    override suspend fun saveAndWait(): SaveOutcome = SaveOutcome.NotSaved("{file} is saved by the program that shows it".loc("file" to title))

    /**
     * Saves it to [file], the file Save as chose, where it writes its own files ([snapshot] null), as an environment that
     * writes its assets beside it: on the interface's thread, returning once it has, saved or not, as [saveAndWait]. One
     * that saves to its own file alone says so, by default.
     */
    suspend fun saveAndWait(file: toolkit.files.FilePath): SaveOutcome =
        SaveOutcome.NotSaved("{file} saves to its own file alone".loc("file" to title))

    /**
     * Saves it as saving by itself does (docs/ux-standards.md U7, toolkit.ui.AutoSave), where it writes its own file and
     * [savesByItself]: as [saveAndWait], but a document that formats as Save writes leaves the text as typed, so code being
     * typed is never reformatted under the caret.
     */
    suspend fun saveByItself(): SaveOutcome = saveAndWait()

    /**
     * Finishes what it has under way that would still change it, as a game playing in it whose kept edits reach it only
     * as it stops: on the interface's thread, returning once done. The host waits for it, its window in use meanwhile,
     * before it decides whether anything is unsaved, whichever way the program quits (the window's close button, its menu,
     * the system), and as the document's tab closes or another directory opens. The person may still cancel then, so
     * it stays usable after. Asked again while it runs, the host waits for the same run; the question answered, it is not asked again. One that fails, or takes longer
     * than ten seconds, stops the close and the host says so; closing again then goes on without it. Nothing by default.
     */
    suspend fun settle() {}

    /**
     * Don't Save ([DocumentSaving]): lets go of its unsaved work as its tab closes; nothing by default, for a document
     * whose work goes with it as it [close]s. One whose work is held elsewhere lets that go here.
     */
    override fun discard() {}

    /**
     * Whether it saves by itself (docs/ux-standards.md U7, toolkit.ui.AutoSave): code, which hot reload reads from its
     * file, does; everything else (assets, graphs, scenes, settings) waits for Save, its unsaved work held where the
     * editor keeps it against a crash, as an app keeps its documents'. Code is a
     * [TextDocument], so only a document of code that is none says so.
     */
    val savesByItself: Boolean get() = false

    /**
     * Whether the host may save or keep a crash copy of this document automatically ([crashCopy], [savesByItself]).
     * True by default; a document may return false temporarily (for example, during an active stroke or transient
     * state) or permanently to skip automatic recovery snapshots and auto-save while explicit Save still works.
     */
    val canAutoSave: Boolean get() = true

    /**
     * Runs [command], one of the editor's editing commands (Delete, Duplicate, Cut, Copy, Paste), on what is chosen in it,
     * as its keys do while it is in front; false for one it does not take, which then does nothing.
     */
    fun perform(command: com.isycat.editormodule.Command): Boolean = false

    /**
     * What [command] does here as a modifier key it is bound to alone goes down and ends, in place of [perform], which any
     * other key goes to; null, the default, for one it [perform]s as such a key is let go with nothing else pressed.
     */
    fun holdOf(command: com.isycat.editormodule.Command): toolkit.appshell.keys.KeyHold? = null

    /**
     * Its own actions, in a [toolkit.appshell.keys.KeyContext] of its kind's: their keys heard while it is in front, before
     * the editor's commands, so they may be keys those use; quick search lists them first while it is in front.
     */
    val keyActions: List<toolkit.appshell.keys.KeyAction> get() = emptyList()

    /** The views it shows its file in, by name, as a particle effect's "visual" and "code"; none where it has one alone. */
    val views: List<String> get() = emptyList()

    /** Shows its view [name], one of [views], as a click on its switch would; false where it has none so named. */
    fun showView(name: String): Boolean = false

    /**
     * Lets go of what it holds, its changes unsaved, as its tab closes: one with work unsaved closes only once the save
     * prompt's Save or Don't Save has answered for it (docs/ux-standards.md W9), and the editor lets its unsaved
     * edit go after.
     */
    override fun close() {}
}

/**
 * A document's content as it stood when [DocumentModel.snapshot] took it: written to a file off the interface's
 * thread, then, where Save or Save as wrote it, told so on that thread. The module decides what saving writes; the
 * host decides where (its file dialog) and when (its crash copies).
 */
interface DocumentSnapshot {
    /** Writes it to [file] in [files], off the interface's thread; throws saying why where it could not. */
    suspend fun write(files: FileStore, file: FilePath)

    /** What the person should know of how [write] went, as another program's version kept aside; null for nothing. Read once written. */
    val said: String? get() = null

    /**
     * Told on the interface's thread once Save or Save as wrote it to [file]: the document is [file]'s from now on,
     * no longer [DocumentModel.untitled], what was taken saved, and an edit made while it was written still unsaved.
     * Never told of a crash copy.
     */
    fun savedAs(file: FilePath)
}

/**
 * A document of text, as code: what the editor's own tools read of it, as a preview beside a shader draws what is
 * typed.
 */
interface TextModel : DocumentModel {
    /** Code saves by itself (U7). */
    override val savesByItself: Boolean get() = true

    /** Its file, absolute. */
    override val file: FilePath

    /** Its text as it stands, typed and not saved included. */
    val text: String

    /** Its text as its file holds it. */
    val savedText: String

    /** Whether its text, as last checked, has errors. */
    val hasErrors: Boolean

    /** Where its caret is, as an offset into [text]; -1 for a document that does not say. */
    val caret: Int get() = -1

    /**
     * Selects the [length] characters of [text] from [offset], the caret after them, and brings them into view: as a
     * tool beside the code shows what it has chosen there. Nothing by default.
     */
    fun select(offset: Int, length: Int = 0) {}

    /**
     * Puts [replacement] in place of the [length] characters of [text] from [offset], as typing would, unsaved, the
     * caret after it: as an agent changes code through the editor's command channel. False where it cannot be typed in.
     */
    fun type(offset: Int, length: Int, replacement: String): Boolean = false

    /** Opens completion at the caret, as Ctrl+Space does; false where it offers none. */
    fun complete(): Boolean = false

}

/** A document's [text] as it stood, written whole as UTF-8, never half-written; [saved] told once Save or Save as wrote it. */
class TextSnapshot(private val text: String, private val saved: (FilePath) -> Unit) : DocumentSnapshot {
    override suspend fun write(files: FileStore, file: FilePath) = files.write(file, text.encodeToByteArray())

    override fun savedAs(file: FilePath) = saved(file)
}

/**
 * Saves [this] to its own file, as Save does where no program shows its file dialog: its [DocumentModel.snapshot]
 * written through [files] where it has one, else its own [DocumentModel.saveAndWait]. A document never saved, or
 * no file's, has nowhere to go and is not saved.
 */
suspend fun DocumentModel.saveToItsFile(files: FileStore): SaveOutcome {
    val snapshot = snapshot() ?: return saveAndWait()
    val file = file
    if (file == null || untitled) return SaveOutcome.NotSaved("{file} has no file to save to yet".loc("file" to title))
    return try {
        snapshot.write(files, file)
        snapshot.savedAs(file)
        SaveOutcome.Saved
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        SaveOutcome.NotSaved(failure.message ?: failure::class.simpleName ?: "its save failed".loc)
    }
}

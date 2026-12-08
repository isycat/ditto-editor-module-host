package com.isycat.editormodule.extension

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.text.loc
import toolkit.ui.model.UndoStack

/**
 * A document an extension opens: its tab's title, whether it has unsaved changes, its own named undo, and what it
 * shows. The editor's save prompt asks about it as the editor or its tab closes, and saves it with Ctrl+S. While one is
 * in front, the editor's shortcuts that act on its own main view do nothing.
 */
interface EditorDocument : AutoCloseable, DocumentSaving {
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
     * be written elsewhere than its own file, which its [save] writes.
     */
    fun snapshot(): DocumentSnapshot? = null

    /** Its tab's title, as the file's name. */
    override val title: String

    /** Its tab's tip, where it lies; null for where its [file] lies. */
    val tip: String? get() = null

    /** Its tab's icon; null for the one its host gives its kind of file. */
    val icon: ImageVector? get() = null

    /**
     * The taskbar group a window of the editor showing it alone joins, apart from the editor's own: its Windows app id
     * ([toolkit.shell.AppUserModel]), as a plant's or code's; null for the editor's.
     * An app made of the editor's parts keeps all its windows in its own.
     */
    val taskbarGroup: String? get() = null

    /** Whether it has changes its file does not hold. */
    override val dirty: Boolean

    /**
     * Its own undo, whose steps the History panel and Ctrl+Z take while it is in front; null for a document whose
     * content undoes as it is typed, as a text field's, which Ctrl+Z then leaves to it.
     */
    val undo: UndoStack?

    /** Writes its changes to its file. */
    fun save()

    /**
     * [save] as closing its tab asks for it ([DocumentSaving]): by default [save], ended at once, saved where nothing of it
     * is left unsaved. A document whose save takes time, or that says better why it did not save, says so itself.
     */
    override suspend fun saveAndWait(): SaveOutcome = try {
        save()
        if (dirty) SaveOutcome.NotSaved("{file} still has changes its file does not hold".loc("file" to title)) else SaveOutcome.Saved
    } catch (failure: Exception) {
        SaveOutcome.NotSaved(failure.message ?: failure::class.simpleName ?: "its save failed".loc)
    }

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
     * [save] as saving by itself does it (toolkit.ui.AutoSave): the same write, but a document that formats as it
     * saves does not format. Called only where it is [dirty] and [savesByItself].
     */
    fun autoSave() = save()

    /** What it shows in the middle of the window, its toolbar with it. */
    @Composable
    fun Content(modifier: Modifier)

    /**
     * Its own commands, made as the menu opens: what makes something of the whole document or brings something into
     * it (an export). They stand behind the hamburger under its name and quick search finds them
     * (docs/ux-standards.md W7), never as buttons in its panes.
     */
    fun commands(): List<toolkit.ui.MenuItem> = emptyList()

    /**
     * Runs [command], one of the editor's editing commands (Delete, Duplicate, Cut, Copy, Paste), on what is chosen in it,
     * as its keys do while it is in front; false for one it does not take, which then does nothing.
     */
    fun perform(command: com.isycat.editormodule.Command): Boolean = false

    /**
     * Its own actions, in a [toolkit.appshell.keys.KeyContext] of its kind's: their keys heard while it is in front, before
     * the editor's commands, so they may be keys those use; quick search lists them first while it is in front.
     */
    val keyActions: List<toolkit.appshell.keys.KeyAction> get() = emptyList()

    /** The views it shows its file in, by name, as a particle effect's "visual" and "code"; none where it has one alone. */
    val views: List<String> get() = emptyList()

    /** Shows its view [name], one of [views], as a click on its switch would; false where it has none so named. */
    fun showView(name: String): Boolean = false

    /** Gives the keyboard to what it shows, as the panel that had it hides; nothing where it takes none. */
    fun takeKeyboard() {}

    /**
     * Lets go of what it holds, its changes unsaved, as its tab closes: one with work unsaved closes only once the save
     * prompt's Save or Don't Save has answered for it (docs/ux-standards.md W9), and the editor lets its unsaved
     * edit go after.
     */
    override fun close() {}
}

/**
 * A document's content as it stood when [EditorDocument.snapshot] took it: written to a file off the interface's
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
     * no longer [EditorDocument.untitled], what was taken saved, and an edit made while it was written still unsaved.
     * Never told of a crash copy.
     */
    fun savedAs(file: FilePath)
}

/**
 * A document of text, as code: what the editor's own tools read of it, as a preview beside a shader draws what is
 * typed.
 */
interface TextDocument : EditorDocument {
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

    /** A window of the editor showing code alone groups on the taskbar as the code editor, apart from the editor and the IDE. */
    override val taskbarGroup: String? get() = codeEditorTaskbarGroup()
}

/** A document's [text] as it stood, written whole as UTF-8, never half-written; [saved] told once Save or Save as wrote it. */
class TextSnapshot(private val text: String, private val saved: (FilePath) -> Unit) : DocumentSnapshot {
    override suspend fun write(files: FileStore, file: FilePath) = files.write(file, text.encodeToByteArray())

    override fun savedAs(file: FilePath) = saved(file)
}

/** The taskbar group a window showing code alone joins, where the system groups windows; null where it groups none. */
internal expect fun codeEditorTaskbarGroup(): String?

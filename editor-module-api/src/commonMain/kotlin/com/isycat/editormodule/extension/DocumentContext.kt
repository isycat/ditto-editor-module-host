package com.isycat.editormodule.extension

import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import toolkit.appshell.keys.KeyDeclaration
import toolkit.appshell.keys.KeyChord
import toolkit.files.FilePath
import toolkit.files.FileStore
import kotlin.reflect.KClass

/**
 * What a document has to work with: one for each directory the host has open, or one for the program where it has none.
 * The console, the person's preferences and keymap, the host's other documents, and what lasts while the directory is open.
 */
interface DocumentContext {
    /** The directory the host works in (a game project's, a CAD assembly's); null for a program of single files. */
    val workspace: FilePath? get() = null

    /** The files the host works with: the computer's on the desktop, the origin's private files in a browser. */
    val files: FileStore get() = toolkit.files.systemFiles

    val log: Log

    /**
     * Where a document runs work of its own that waits (reading or writing [files]) for as long as the context lasts:
     * on the interface's thread, cancelled as the context closes.
     */
    val scope: kotlinx.coroutines.CoroutineScope

    /**
     * Where the host keeps the person's choices across directories, which a module keeps its own in under keys of its own;
     * null where none are kept, as in a tool or a test.
     */
    val preferences: toolkit.files.Preferences? get() = null

    /** Opens [file] as the document the host opens it as, in front: the one shown, or null where none opened it here. */
    fun open(file: FilePath): EditorDocument? = null

    /** Shows [document] in a tab of its own, in front. */
    fun show(document: EditorDocument)

    /** Closes [document] as its tab does, its unsaved changes dropped, as when its file is deleted. */
    fun close(document: EditorDocument)

    /**
     * Opens [file] in the preview tab, as a click on it in a file tree does: a tab the next file previewed takes over,
     * unless its document was edited or kept ([keep]) meanwhile. A file open already comes forward as it is. Where the
     * host keeps no preview tab, as [open].
     */
    fun preview(file: FilePath) {
        open(file)
    }

    /** Makes [file]'s preview tab one of its own, as a double click on the file does; nothing where it is no preview. */
    fun keep(file: FilePath) {}

    /**
     * Puts [with] where [document] is among the tabs, in front where it was, and closes [document], its unsaved changes
     * dropped: a renamed file's tab keeps its place. Where the host keeps no order, [document] closes and [with] shows.
     */
    fun replace(document: EditorDocument, with: EditorDocument) {
        close(document)
        show(with)
    }

    /** The document in front of the middle, read as state; null while a panel is. */
    val documentInFront: EditorDocument? get() = null

    /** The keys [command] is given in the person's keymap (`Ctrl+C`), for a menu to show beside it; null where none. */
    fun keys(command: Command): String? = null

    /** The keys [action] has in the person's keymap (`Ctrl+B`), for a tooltip to show; null where none. */
    fun keys(action: KeyDeclaration): String? = null

    /**
     * Whether the key [event] runs [command] in the person's keymap, for a panel or document that runs it on its own
     * (a panel's Copy and Paste); never while a field is being typed in.
     */
    fun runs(command: Command, event: androidx.compose.ui.input.key.KeyEvent): Boolean = false

    /** Whether [pressed] is one of [action]'s keys in the person's keymap, for a text editor that runs its tab's actions itself, as it has the keyboard. */
    fun runs(action: KeyDeclaration, pressed: KeyChord): Boolean = false

    /**
     * Whether the key [event] presses [action]'s keys in the person's keymap, for a view that runs its document's keys
     * itself while it has the keyboard (a graph's canvas); never while a field is being typed in.
     */
    fun runs(action: KeyDeclaration, event: androidx.compose.ui.input.key.KeyEvent): Boolean = false

    /**
     * The one [type] this directory shares among its documents, made by [make] the first time it is asked for and closed,
     * if it is [AutoCloseable], as the directory closes: what a module keeps for every document it opens.
     */
    fun <T : Any> shared(type: KClass<T>, make: () -> T): T

    /** The service of [type] a module provides, this directory's; null where none does. */
    fun <T : Any> service(type: KClass<T>): T? = null
}

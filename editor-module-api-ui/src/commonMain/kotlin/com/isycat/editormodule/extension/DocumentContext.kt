package com.isycat.editormodule.extension

import toolkit.files.FilePath

/** What a document has to work with ([ModuleContext]), and the host's other documents. */
interface DocumentContext : ModuleContext {
    /** Opens [file] as the document the host opens it as, in front: the one shown, or null where none opened it here. */
    fun open(file: FilePath): EditorDocument? = null

    /** Shows [document] in a tab of its own, in front. */
    fun show(document: EditorDocument)

    /** Shows the program's start in front, the documents left open behind it, as the tab bar's + does. */
    fun showStart() {}

    /**
     * Asks which directory to work in, then works in it ([workspace]), as the program's own Open a directory does;
     * nothing where the host works in none. The person may choose none, and everything then stays as it is.
     */
    fun chooseDirectory() {}

    /** Opens quick search, as its keys, the tab bar's search box and the menu do. */
    fun quickSearch() {}

    /** Opens the program's Preferences at the page [page] names, by its id or title; at the first where null. */
    fun openPreferences(page: String? = null) {}

    /** Puts the program's Preferences away, as their close button does. */
    fun closePreferences() {}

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

    /**
     * Says that a program saved [document] itself, past the host's Save, once that has gone well: as a project of many files,
     * which one never saved became. The host then does as after a Save of its own, in every view of it: work opened again
     * after a crash counts as unsaved no more, and the copy kept against one goes. An edit made since is kept again with the
     * next. On the interface's thread.
     */
    fun saved(document: EditorDocument) {}

    /**
     * Tells the person [notice], in place of the one told last from the same document: that a save failed, that a file changed
     * on disk. One told [from] a document shows while that is in front, comes back with it, and goes as it closes; one of
     * work under way ([toolkit.ui.Notice.progress]) stays over the window's other tabs too, with what comes of it. For null it
     * shows over the main window whatever is in front. It stays until it is put away or goes by itself. Whether the host
     * shows it: where false, whoever tells it says it some other way. From any thread.
     */
    fun tell(notice: toolkit.ui.Notice, from: EditorDocument? = null): Boolean = false

    /** Puts [notice] away where it still shows, as what it said is no longer so. From any thread. */
    fun putAway(notice: toolkit.ui.Notice) {}

    /** The document in front of the middle, read as state; null while a panel is. */
    val documentInFront: EditorDocument? get() = null

    /**
     * Whether the key [event] runs [command] in the person's keymap, for a panel or document that runs it on its own
     * (a panel's Copy and Paste); never while a field is being typed in.
     */
    fun runs(command: com.isycat.editormodule.Command, event: androidx.compose.ui.input.key.KeyEvent): Boolean = false

    /**
     * Whether the key [event] presses [action]'s keys in the person's keymap, for a view that runs its document's keys
     * itself while it has the keyboard (a graph's canvas); never while a field is being typed in.
     */
    fun runs(action: toolkit.appshell.keys.KeyDeclaration, event: androidx.compose.ui.input.key.KeyEvent): Boolean = false
}

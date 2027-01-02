package com.isycat.editormodule.host

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorDocument
import toolkit.appshell.PreferencesPage
import toolkit.files.FilePath

/**
 * The window of another program that shows this one's documents as its own tabs ([GuestDocuments]): what this one leaves to
 * it, as it has the tabs, the keys, the file dialogs, the save prompt and Preferences. On the interface's thread.
 */
interface OuterWindow {
    /** Shows [document], new or open, in a tab of its own, in front; [type] is its file type's id, where it has one. */
    fun show(document: EditorDocument, type: String?)

    /** [document] has closed here: its tab goes. */
    fun closed(document: EditorDocument)

    /** Closes [document] as its tab's button does, asking first where it has work unsaved. */
    fun close(document: EditorDocument)

    /** Saves [document], under another name where [elsewhere], then does [then]. */
    fun save(document: EditorDocument, elsewhere: Boolean, then: () -> Unit)

    /** [document] was saved past Save ([com.isycat.editormodule.extension.DocumentContext.saved]). */
    fun saved(document: EditorDocument)

    fun download(document: EditorDocument)

    /** Puts [with] in [document]'s place among the tabs. */
    fun replace(document: EditorDocument, with: EditorDocument)

    /** Opens [file], in the preview tab where [previewed]: one open already comes forward. */
    fun open(file: FilePath, previewed: Boolean)

    /** Runs one of the window's own commands ([GuestDocuments.LEFT]); whether it did. */
    fun run(command: Command): Boolean

    fun showStart()

    fun openPreferences(page: String?)
}

/**
 * The documents of a program shown in the window of another ([outer]), a guest there: it holds its documents and their
 * content, as any program does, and leaves their tabs, and all a window does with them, to the one that shows them. The
 * document in front is the one that window shows, null while it shows one of its own.
 */
class GuestDocuments(session: EditorSession, private val outer: OuterWindow) : HostDocuments(
    session.program.name, session.extensions, session.log, session.dialogs, session.scope, session.home.preferences, session.settings,
    platform = session.platform, newMakesDocument = true,
) {
    /** The page of this program's settings the window shows in its Preferences, in place of a document. */
    var page: PreferencesPage? by mutableStateOf(null)
        private set

    /** Whether the window closes a document here itself, and need not hear of it. */
    private var closing: EditorDocument? = null

    /** What the window shows of this program now: [document], or [page], or nothing. */
    fun front(document: EditorDocument?, page: PreferencesPage?) {
        this.page = page
        front = document
        keysToFront = true
    }

    /** The window closed [document], and asked about its work where it had to. */
    fun drop(document: EditorDocument) {
        closing = document
        open.drop(document)
        closing = null
    }

    /** As [HostDocuments.adopt], for the window that asked for [document]. */
    fun take(document: EditorDocument, type: com.isycat.editormodule.extension.FileDocumentType) = adopt(document, type)

    /** The id of the file type [document] is of, where it is known. */
    fun typeId(document: EditorDocument): String? = typeOf(document)?.id

    override val ownCommands: Set<Command> get() = LEFT

    override fun runs(command: Command): Boolean = command in LEFT && outer.run(command)

    override fun show(document: EditorDocument) {
        if (document is PreferencesDocument) return outer.openPreferences(null)
        super.show(document)
        outer.show(document, typeId(document))
    }

    override fun left(document: EditorDocument) {
        if (document !== closing) outer.closed(document)
    }

    override fun close(document: EditorDocument) = outer.close(document)

    override fun save(document: EditorDocument, then: () -> Unit) {
        com.isycat.compose.ditto.keepTyped()
        outer.save(document, elsewhere = false, then)
    }

    override fun saveAs(document: EditorDocument, then: () -> Unit) {
        com.isycat.compose.ditto.keepTyped()
        outer.save(document, elsewhere = true, then)
    }

    override fun savedWork(document: EditorDocument) = outer.saved(document)

    override fun download(document: EditorDocument) = outer.download(document)

    override fun replace(document: EditorDocument, with: EditorDocument) {
        if (with !in documents) documents += with
        outer.replace(document, with)
    }

    /** The window saves by itself what saves so. */
    override fun autoSave() {}

    override fun open(file: FilePath) = outer.open(file, previewed = false)

    override fun preview(file: FilePath) = outer.open(file, previewed = true)

    override fun newDocument() {
        outer.run(Command.NEW)
    }

    override fun chooseFile() {
        outer.run(Command.OPEN)
    }

    override fun showStart() = outer.showStart()

    override fun openPreferences(page: String?) = outer.openPreferences(page)

    companion object {
        /** The commands that are the window's own, whichever program's document it shows; the rest act on the document here. */
        val LEFT: Set<Command> = HOST_COMMANDS + setOf(Command.BACK, Command.FORWARD, Command.NEXT_AREA, Command.PREVIOUS_AREA)
    }
}

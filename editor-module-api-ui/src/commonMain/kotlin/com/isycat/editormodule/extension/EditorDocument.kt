package com.isycat.editormodule.extension

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import toolkit.files.FilePath

/**
 * A document an extension opens, with what it shows: its [DocumentModel] (file, title, unsaved changes, undo, saving)
 * and its content in the middle of the window. While one is in front, the editor's shortcuts that act on its own main
 * view do nothing.
 */
interface EditorDocument : DocumentModel {
    /**
     * A key [event] nothing in the window's interface took while it is in front, pressed or let go, as an editor with
     * keys of its own beside the keymap's hears them (a menu of its own closed by Escape wherever the keyboard is):
     * whether it took it. Asked before the editor's commands; none taken where it hears none.
     */
    fun keyLeft(event: androidx.compose.ui.input.key.KeyEvent): Boolean = false

    /**
     * Whether its editing keys still reach it after a press in a panel beside it, as a game editor's environment's do,
     * its hierarchy and inspector editing it too; otherwise a press elsewhere in the window takes them from it until a
     * press in it, or its coming forward, gives them back. Undo, save and the program's own keys reach it either way.
     */
    val editedBeside: Boolean get() = false

    /**
     * The scope its keys act in while it is in front: [toolkit.appshell.keys.KeyScope.DOCUMENT] by default; a game
     * editor's environment its view's, so the view's keys act there and a document's elsewhere.
     */
    val keyScope: toolkit.appshell.keys.KeyScope get() = toolkit.appshell.keys.KeyScope.DOCUMENT

    /**
     * Whether a view of its own has the keyboard and takes every key pressed there, as a game playing in it does: the
     * host then runs nothing of its own for them, its commands, quick search's tap and [keyLeft] alike. None by default.
     */
    val holdsKeys: Boolean get() = false

    /**
     * What Back and Forward step through in it while it has the keys: its selection as it was chosen, a code editor's
     * caret as it jumped, within what it holds and never opening another document. Null for none: Back and Forward then
     * step through the window's tabs as they were turned to.
     */
    val backForward: toolkit.ui.BackForward? get() = null

    /** Its tab's icon; null for the one its host gives its kind of file. */
    val icon: ImageVector? get() = null

    /**
     * Whether its tab shows its icon and no title, as a game editor's one game, always open: the tab's tip and what a
     * screen reader says still name it. One with no icon of its own, nor its host's for its kind of file, shows its title.
     */
    val iconAlone: Boolean get() = false

    /**
     * The editor it is in, by which the host keeps the panels round it: where they dock, their sizes, the panes hidden
     * and the windows they float in. Documents of one editor share one layout, whichever file each is; null for its
     * class's, the editor that made it.
     */
    val editor: String? get() = null

    /**
     * The taskbar group a window of the editor showing it alone joins, apart from the editor's own: its Windows app id
     * ([toolkit.shell.AppUserModel]), as a plant's or code's; null for the editor's.
     * An app made of the editor's parts keeps all its windows in its own.
     */
    val taskbarGroup: String? get() = null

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
     * The files it takes when they are dropped on its window from the computer, by name: `*.png`, or `*` for any. Read as
     * they are dropped, before a browser hands over what they hold. None by default: the program opens what it can of them.
     */
    val dropPatterns: List<String> get() = emptyList()

    /**
     * Takes [files], those of its [dropPatterns] among the ones dropped on its window while it is in front; whether it
     * did. Where it took none, the program opens them as Open does. It isn't asked where a file it does not take, and the
     * program opens, was dropped with them, as a deck of cards with its pictures. On a page they are copies, kept among
     * the program's files for good once taken.
     */
    fun dropped(files: List<FilePath>): Boolean = false

    /**
     * What takes all that is carried over its window from other programs while it is in front, in place of
     * [dropPatterns] and [dropped]: files, directories and selected text, known with their place before they are let go.
     * The host then opens none of them and shows no hint of its own: the document does both. None by default.
     */
    val carryTarget: com.isycat.editormodule.CarryTarget? get() = null

    /** Gives the keyboard to what it shows, as the panel that had it hides; nothing where it takes none. */
    fun takeKeyboard() {}

    /**
     * Whether in front of the main window it covers all of it below the title bar, the panels and the status line too, as
     * a program's page of its project's settings does. They stay as they were behind it, beside the document shown before,
     * which is in front again once this one closes. In a window it was torn off to it stands alone as any other. Fixed
     * for as long as it is open; not by default.
     */
    val coversWindow: Boolean get() = false

    /**
     * Whether its content stays composed while the start or another tab shows, the last such shown in its window, laid
     * out and drawn only once it shows again: one whose content is costly to compose and lay out anew (a model's
     * screen). It reads whether it shows from [LocalDocumentShown]. None by default.
     */
    val keptComposed: Boolean get() = false

    /**
     * Makes another view of it, for a window that shows two places in it side by side: a document of the same file, work,
     * undo and unsaved changes, with a place, a selection and a caret of its own. Asked as the person shows it on the other
     * side too; a view gives further ones the same way. The host saves either for both, asks about their work once, as the
     * last closes, and [close]s each as its own tab goes, so what they share goes with the last. Null, the default, for one
     * shown in one place at a time.
     */
    val anotherView: (() -> EditorDocument)? get() = null
}

/**
 * Whether the document or panel whose content reads it shows, false while it is kept composed out of sight
 * ([EditorDocument.keptComposed], [EditorPanel.keptComposed]).
 */
val LocalDocumentShown = androidx.compose.runtime.compositionLocalOf { true }

/** A document of text, as code, with what it shows ([TextModel]). */
interface TextDocument : EditorDocument, TextModel {
    /** A window of the editor showing code alone groups on the taskbar as the code editor, apart from the editor and the IDE. */
    override val taskbarGroup: String? get() = codeEditorTaskbarGroup()
}

/** The taskbar group a window showing code alone joins, where the system groups windows; null where it groups none. */
internal expect fun codeEditorTaskbarGroup(): String?

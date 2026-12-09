package com.isycat.editormodule.extension

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.text.SourceText
import toolkit.ui.MenuItem

/** Where a module's panel works: the documents it works beside. */
interface PanelPlace {
    /** Where documents are opened, shown and kept, with the log and the person's keymap. */
    val documents: DocumentContext

    /**
     * The document open in front of the middle, read as state, as code beside which a panel shows what the code makes;
     * null for none.
     */
    val front: EditorDocument? get() = null
}

/**
 * A panel a module docks beside the documents ([EditorExtensionHost.panel]). [P] is the place it works in: a
 * [PanelPlace] in any host, or a host's wider place for a panel of that host's (the engine's `EnginePanelPlace`).
 */
interface EditorPanel<in P : PanelPlace> {
    /** What names it in saved layouts, as `LAYERS`: unique among the editor's panels, never changed once shipped. */
    val id: String

    /** Its tab's title and its View menu item: "Layers". */
    val title: SourceText

    val icon: ImageVector

    /** Where it docks until it is moved, after the host's own panels there. */
    val side: PanelSide get() = PanelSide.RIGHT

    /**
     * The keys of its show command until the person changes them: the command brings it to the front with the keyboard,
     * or hides it while it has the keyboard, as IntelliJ IDEA's Alt+7 its structure. None by default.
     */
    val keys: List<KeyChord> get() = emptyList()

    /** Its show command's keys on macOS, where they differ from [keys]; null for the same. */
    val macKeys: List<KeyChord>? get() = null

    /** Whether it shows beside [front], the document in front: a shader's preview beside a shader's code alone. True by default. */
    fun showsBeside(front: EditorDocument): Boolean = true

    /** Its commands, in a menu of its name beside the editor's while it shows, as a document's are (docs/ux-standards.md W7). */
    fun commands(place: P): List<MenuItem> = emptyList()

    /** The actions whose keys it hears while it shows, before the editor's commands, wherever the keys are. */
    fun keyActions(place: P): List<KeyAction> = emptyList()

    /** What it shows, working through [place]. */
    @Composable
    fun Content(place: P, modifier: Modifier)
}

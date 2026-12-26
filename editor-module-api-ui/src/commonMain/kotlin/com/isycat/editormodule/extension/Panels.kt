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

    /** Whether the panel shows in the middle, designing the document in front in place of it ([EditorPanel.designs]). */
    val inMiddle: Boolean get() = false

    /** Shows [document] in design, its designing panel in the middle in its place, or as itself ([EditorPanel.designs]). */
    fun design(document: EditorDocument, design: Boolean) {}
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
    val showKeys: List<KeyChord> get() = emptyList()

    /** Its show command's keys on macOS, where they differ from [showKeys]; null for the same. */
    val macShowKeys: List<KeyChord>? get() = null

    /** Whether it shows beside [front], the document in front: a shader's preview beside a shader's code alone. True by default. */
    fun showsBeside(front: EditorDocument): Boolean = true

    /**
     * Whether it shows beside [middle], a panel docked in the middle ([PanelSide.MIDDLE]) in front while no document is:
     * an inspector of the world beside the world's view, not the game's. True by default.
     */
    fun showsBesidePanel(middle: EditorPanel<*>): Boolean = true

    /**
     * Whether it shows while neither a document nor a middle panel is in front, as before a program's project is open:
     * false for one that belongs to certain documents ([showsBeside]), which then comes with the first of them. True by
     * default.
     */
    val showsAlone: Boolean get() = true

    /**
     * [showsAlone] for a panel that says so by where it works, read as state: one of a directory's files shows alone
     * while the program works in one (`place.documents.workspace`), and not before. What the host asks; [showsAlone] by
     * default.
     */
    fun showsAlone(place: P): Boolean = showsAlone

    /**
     * Whether it designs [document] in the middle in place of what the document shows, as an interface editor its
     * interface's code: shown there while the document is in design, as it is when it first shows, and in its dock
     * beside the document while it shows as itself ([PanelPlace.design]). False by default.
     */
    fun designs(document: EditorDocument): Boolean = false

    /**
     * Whether it stays as it was left while its dock shows another panel or its pane is hidden, or while what is in front
     * is nothing it shows beside: composed, but neither laid out nor drawn, so that coming back to it builds nothing anew
     * and finds what it remembers, as how far its lists are scrolled. For one slow to build, as an outline of a large
     * project. It reads whether it shows from [LocalDocumentShown], and stops then what it need not do. It is let go once
     * nothing open is what it shows beside, as it is put in a window of its own and as it designs a document in the middle.
     * False by default.
     */
    val keptComposed: Boolean get() = false

    /** Its commands, in a menu of its name beside the editor's while it shows, as a document's are (docs/ux-standards.md W7). */
    fun commands(place: P): List<MenuItem> = emptyList()

    /**
     * Its own entries in the menu a right press on its heading opens, over Fold, Dock left or right, and Float, which every
     * panel has there: its [commands] by default.
     */
    fun headingMenu(place: P): List<MenuItem> = commands(place)

    /** Whether it shows one named thing: its heading then opens that thing's own menu, [headingMenu] alone. False by default. */
    val showsNamed: Boolean get() = false

    /**
     * The actions whose keys it hears while it shows, before the editor's commands, wherever the keyboard is: with no
     * document open and under Preferences too. The document in front hears its own first, and a field typed in the keys that
     * type or edit in it. A panel put away or folded to its heading hears none.
     */
    fun keyActions(place: P): List<KeyAction> = emptyList()

    /** What it shows, working through [place]. */
    @Composable
    fun Content(place: P, modifier: Modifier)
}

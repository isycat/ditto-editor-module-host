package com.isycat.editormodule.extension

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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

    /**
     * Whether [document] is in design, a panel designing it in the middle in its place, read as state: false while it shows
     * as itself, as code, and for one no panel designs ([EditorPanel.designs]).
     */
    fun inDesign(document: EditorDocument): Boolean = false

    /** Shows [document] in design, its designing panel in the middle in its place, or as itself ([EditorPanel.designs]). */
    fun design(document: EditorDocument, design: Boolean) {}
}

/**
 * The one thing a panel shows, as an inspector the thing chosen ([EditorPanel.namedThing]): its [name] as it is, in no
 * need of translation, its [icon] where it has one, and a line more [about] it where there is one, as what it is made of.
 * [kind] is a word for the sort of thing it is, in the person's language, as "Maths" for a node that reckons; empty for none.
 */
@Stable
class NamedThing(val name: String, val icon: ImageVector? = null, val about: String = "", val kind: String = "") {
    @Deprecated("Kept for programs built against 0.46.0", level = DeprecationLevel.HIDDEN)
    constructor(name: String, icon: ImageVector, about: String = "") : this(name, icon, about, "")
}

/**
 * What a panel's heading offers at once, beside its menu ([EditorPanel.headingActions]): called [name], in the person's
 * language, by its [icon], or in words where that is null. [on] is whether what it turns on is on, as a lock is. One with
 * a [menu] opens that instead of running its [action], made as it opens. [color] is the icon's own where that says something,
 * as a green play does; else it has the heading's. While it is not [enabled], [why] says in its tooltip what is missing.
 */
@Stable
class PanelAction private constructor(
    val name: String,
    val on: Boolean,
    val enabled: Boolean,
    val menu: (() -> List<MenuItem>)?,
    val action: () -> Unit,
    val icon: ImageVector?,
    val color: Color,
    val why: String,
) {
    /** One shown by its [icon], its [name] told as the pointer rests on it. */
    constructor(
        name: String, icon: ImageVector, on: Boolean = false, enabled: Boolean = true, menu: (() -> List<MenuItem>)? = null, color: Color = Color.Unspecified, why: String = "", action: () -> Unit = {},
    ) : this(name, on, enabled, menu, action, icon, color, why)

    /** One shown by its [name] in words, where no icon says it: "Open the entity". */
    constructor(name: String, enabled: Boolean = true, menu: (() -> List<MenuItem>)? = null, why: String = "", action: () -> Unit = {}) :
        this(name, false, enabled, menu, action, null, Color.Unspecified, why)

    @Deprecated("Kept for modules built against 0.49.0", level = DeprecationLevel.HIDDEN)
    constructor(name: String, icon: ImageVector, on: Boolean = false, enabled: Boolean = true, menu: (() -> List<MenuItem>)? = null, action: () -> Unit = {}) :
        this(name, on, enabled, menu, action, icon, Color.Unspecified, "")

    @Deprecated("Kept for modules built against 0.49.0", level = DeprecationLevel.HIDDEN)
    constructor(name: String, enabled: Boolean = true, menu: (() -> List<MenuItem>)? = null, action: () -> Unit = {}) :
        this(name, false, enabled, menu, action, null, Color.Unspecified, "")
}

/** A thing a panel holds beside what it shows by itself ([HeldThings]), known by its [key]; [menu] is the thing's own, made as it opens. */
@Stable
class HeldThing(val key: Any, val thing: NamedThing, val menu: () -> List<MenuItem> = { emptyList() })

/**
 * The [things] a panel holds beside what it shows by itself, as an inspector things kept in sight whatever is chosen
 * ([EditorPanel.heldThings]). [chosen] is the key of the one it shows now, null while it shows its own; [choose] asks for
 * another, or for its own by null, and [close] lets one go. The panel keeps them, and draws the one chosen as its content.
 */
@Stable
class HeldThings(val things: List<HeldThing>, val chosen: Any?, val choose: (key: Any?) -> Unit, val close: (key: Any) -> Unit)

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
     * [showsBeside] for a panel that says so by where it works, read as state: a palette of elements shows beside an
     * interface's code only while that is in design ([PanelPlace.inDesign]). What the host asks; [showsBeside] by default.
     */
    fun showsBeside(front: EditorDocument, place: P): Boolean = showsBeside(front)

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
     * How far below its top what it designs begins, in the middle, where tools of its own stand over that: what a program
     * draws over the design, as the choice between design and code, stands below them. Read as state; 0 by default.
     */
    fun designTop(place: P): Dp = 0.dp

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
     * panel has there: its [commands] by default, and for one that shows one named thing ([namedThing]) that thing's own.
     */
    fun headingMenu(place: P): List<MenuItem> = commands(place)

    /** Said whether its heading opened [headingMenu] alone. No heading does: every panel can be folded, docked and floated from there. */
    @Deprecated("Has no effect: say which thing the panel shows with namedThing")
    val showsNamed: Boolean get() = false

    /**
     * The one named thing it shows now, which its heading names in place of its [title], read as state; null for none. The
     * title still names the panel in the View menu and on the keys page. For a panel docked beside the documents.
     */
    fun namedThing(place: P): NamedThing? = null

    /** What its heading offers at once while it is in front, read as state, the last at the end: few, as a lock or what adds to its list. */
    fun headingActions(place: P): List<PanelAction> = emptyList()

    /** The things it holds beside what it shows by itself, each to be turned to and closed, read as state; null where it holds none. */
    fun heldThings(place: P): HeldThings? = null

    /**
     * Its own top row, read as state: what it is worked with above its [Content], as a path and a search, or the kinds of
     * line a console shows. The host draws it in a row of its own over the content, as high as a panel's heading, 6 between
     * what stands in it, so that what the host has to put there, as the icon a panel is dragged by, stands in the same row.
     * The panel does not draw it again. Null for none. For a panel docked beside the documents.
     */
    fun topRow(place: P): (@Composable RowScope.() -> Unit)? = null

    /**
     * Whether a line parts its [topRow] from its [Content]: false for one whose content parts itself from the row, as a map on
     * a ground of its own, or goes on from it, as figures under their sum. True by default.
     */
    val topRowLine: Boolean get() = true

    /**
     * Whether it has its tab above it while it is alone in its dock, in a program whose lone panels have theirs: false for
     * one that is a fixed part of its editor, as the parts and the details of what is edited. That one is headed by its
     * [namedThing] with its [headingActions], as no tab, or by its title where [loneTitle], and else by nothing. It has its
     * tab all the same beside another panel, folded, and while it holds things to turn to ([heldThings]). True by default.
     */
    val loneTab: Boolean get() = true

    /**
     * Whether its title stands over it while it is alone in its dock without its tab ([loneTab]) and shows no [namedThing]:
     * for one whose content doesn't say what it is. One with [headingActions] has its title beside them all the same. False
     * by default: nothing stands over it.
     */
    val loneTitle: Boolean get() = false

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

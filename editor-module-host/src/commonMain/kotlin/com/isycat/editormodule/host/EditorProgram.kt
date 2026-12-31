package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.Licence
import com.isycat.compose.ditto.Tool
import toolkit.appshell.keys.KeyScope
import toolkit.ui.MenuItem

/** What a program says of itself in its About. */
class ProgramAbout(
    /** What it is for, in a sentence; empty for a program whose name says it, which leaves no gap. */
    val line: String,
    val version: String,
    /** Its mark, drawn large; the program's icon in its accent where null. */
    val mark: (@Composable () -> androidx.compose.ui.graphics.painter.Painter)? = null,
    /** Its name as it writes it, in place of plain text. */
    val wordmark: (@Composable () -> Unit)? = null,
    /**
     * What else a report of a fault needs, under its version, each by its name: "Graphics" to the graphics card, "Java" to
     * its version. Read as its About shows, so it may name what is known only once a window has opened.
     */
    val facts: () -> List<Pair<String, String>> = { emptyList() },
    /** What its About leads to, under all that, each by its words and what a press on them does once About has closed: "Third-party licences". */
    val links: List<Pair<String, () -> Unit>> = emptyList(),
    /**
     * What it holds that others made, each by its name with the text of its licence. Its About then has a link of its own,
     * "Third-party licences", after [links], to a dialog that shows them. Asked for each time that is pressed. None where null.
     */
    val licences: (suspend () -> List<Licence>)? = null,
) {
    @Deprecated("Kept for programs built against 0.51.0", level = DeprecationLevel.HIDDEN)
    constructor(
        line: String, version: String, mark: (@Composable () -> androidx.compose.ui.graphics.painter.Painter)? = null, wordmark: (@Composable () -> Unit)? = null,
        facts: () -> List<Pair<String, String>> = { emptyList() }, links: List<Pair<String, () -> Unit>> = emptyList(),
    ) : this(line, version, mark, wordmark, facts, links, null)

    @Deprecated("Kept for programs built against 0.48.0", level = DeprecationLevel.HIDDEN)
    constructor(
        line: String, version: String, mark: (@Composable () -> androidx.compose.ui.graphics.painter.Painter)? = null, wordmark: (@Composable () -> Unit)? = null,
        facts: () -> List<Pair<String, String>> = { emptyList() },
    ) : this(line, version, mark, wordmark, facts, emptyList(), null)

    @Deprecated("Kept for programs built against 0.45.0", level = DeprecationLevel.HIDDEN)
    constructor(line: String, version: String, mark: (@Composable () -> androidx.compose.ui.graphics.painter.Painter)? = null, wordmark: (@Composable () -> Unit)? = null) :
        this(line, version, mark, wordmark, { emptyList() }, emptyList(), null)
}

/**
 * A piece of a program's own action bar, by which it asks the first time it opens how many buttons the person wants
 * ([toolkit.appshell.InterfaceSettings.actionBar]): with its tools alone ([slick]), and with the buttons for what every
 * selection can do as well ([clicky]), in groups.
 */
class ActionBarPiece(val slick: List<List<Tool>>, val clicky: List<List<Tool>>)

/**
 * A program made of editor modules on the host, as dittoCAD and dittoCODE are: what it is called and
 * wears, what its keys page calls its main view, its menu's own entries, and what shows with no document open.
 */
class EditorProgram(
    /** What it keeps the person's choices under (editor-module-frame's runEditor): "dittocad". */
    val id: String,
    /** Its name, as its window, its title bar and its messages say it. */
    val name: String,
    /** What shows beside its name in its title bar; the host's logo where null. */
    val icon: ImageVector? = null,
    /**
     * Its own colours, over the host's base in every window, popup, menu and dialog it opens ([toolkit.ui.EditorTheme]);
     * null keeps those provided around it (the standard ones where nothing is).
     */
    val colors: toolkit.ui.EditorColors? = null,
    /** The colour its [icon] is drawn in: its own [colors]' accent where it has them. */
    val accent: Color = (colors ?: toolkit.ui.EditorColors()).accent,
    /** What its keys page calls [toolkit.appshell.keys.KeyScope.VIEW]: "the model view"; null where it has no main view. */
    val mainView: String? = null,
    /** Keys the program itself installs, beyond its modules', listed on its keys page: the engine apps' bug-report picture. */
    val keys: List<toolkit.appshell.keys.KeyDeclaration> = emptyList(),
    /** Its menu's own entries, after New, for the documents as they stand: none by default. */
    val menu: (HostDocuments) -> List<MenuItem> = { emptyList() },
    /**
     * Its whole menu, in its own order: the host's rows, each by its name, with its own among them and menus of its own
     * inside, as a Help that holds [HostMenu.shortcuts] and [HostMenu.about], or its own menu of what was opened lately
     * in place of [HostMenu.recent]. A line that would come first, last or after another is left out. The host's order
     * where null, with [menu]'s entries after New.
     */
    val menuOrder: ((HostDocuments, HostMenu) -> List<MenuItem>)? = null,
    /**
     * Whether it works in a directory, as an IDE does ([HostDocuments.openDirectory]): its menu opens one and lists those worked
     * in lately, and its documents and panels work with it ([com.isycat.editormodule.extension.DocumentContext.workspace]).
     */
    val directories: Boolean = false,
    /**
     * Whether a warning or error its modules log (a file the IDE's files could not make, a build Gradle could not read)
     * shows across the top of its main window, as its own problems do; its log alone holds them otherwise.
     */
    val showsWarnings: Boolean = false,
    /**
     * Shipped key schemes beside the standard one, for the system it runs on, as other programs bind the keys: the
     * person is asked which to start with on the program's first start for them ([toolkit.appshell.keys.Keymap.firstStart]).
     */
    val keyPresets: List<toolkit.appshell.keys.KeyPreset> = emptyList(),
    /**
     * Its own keys, for the system it runs on, for commands and actions its modules or the host declare, by command id
     * or action key: its standard scheme binds them so in place of their declared defaults. None by default.
     */
    val standardKeys: Map<String, List<toolkit.appshell.keys.KeyChord>> = emptyMap(),
    /**
     * The host's own commands ([com.isycat.editormodule.Command.STANDARD]) that nothing in the program does, as one with no
     * view to fit a selection in has no use for [com.isycat.editormodule.Command.FRAME]: no key runs them, and its keys
     * page does not list them. None by default.
     */
    val without: Set<com.isycat.editormodule.Command> = emptySet(),
    /**
     * What its keyboard shortcuts list, by group, as "The model view": commands, keys of its own and what the mouse does,
     * with its modules' lines among them ([ShortcutRow.Given]). It stands in place of the host's list, so it names the
     * host's commands it wants there too; the host's own list where null.
     */
    val shortcuts: List<ShortcutGroup>? = null,
    /** Its own pages of Preferences, the first before the keyboard's, the rest after it, then its modules': none by default. */
    val pages: (HostDocuments) -> List<toolkit.appshell.PreferencesPage> = { emptyList() },
    /** Whether its menus take letters, each row's underlined, a letter pressed while one is open running its row: none by default. */
    val menuLetters: Boolean = false,
    /**
     * Its own quick search, opened in place of the host's by the same keys, the tab bar's search box and the menu, given
     * what the host's would find ([hostSearchables]) to find too; the host's own where null.
     */
    val search: ((found: () -> List<toolkit.ui.SearchResult>) -> Unit)? = null,
    /**
     * The mouse's back ([back]) or forward button pressed where nothing under the pointer took it, as on the tab bar;
     * whether it did something. Nothing by default.
     */
    val sideButton: (HostDocuments, back: Boolean) -> Boolean = { _, _ -> false },
    /** Whether New makes a new document at once rather than showing its start, which the start tab still shows ([HostDocuments.newMakesDocument]). */
    val newMakesDocument: Boolean = false,
    /**
     * Whether a tab pulled off the bar goes to a window of its own, where the platform opens windows: false for one whose
     * documents share what one window draws, as a model view drawn into its window's surface. Each may by default.
     */
    val tearsOff: Boolean = true,
    /**
     * Whether a window shows two documents side by side, each side with its own tabs over it in the title bar: a tab let go
     * on the right part of the document's area splits it, and it shows one again as a side's last tab goes. Not in a window
     * under 600 wide. Not by default.
     */
    val splits: Boolean = false,
    /**
     * Whether its tab bar begins with the start's tab: false for a program whose middle always shows a view of its own
     * (a panel docked in the middle, [com.isycat.editormodule.extension.PanelSide.MIDDLE]) while no document is in front.
     */
    val startTab: Boolean = true,
    /**
     * Whether a plus after its tabs does what New does, as the design has it: false for a program whose tabs open from
     * elsewhere, as an IDE's from its files. A narrow window's list of the documents ends in it either way.
     */
    val newTab: Boolean = true,
    /**
     * What that plus does in place of what New does, as `{ it.showStart() }` for one whose New makes a document at once
     * ([newMakesDocument]) and whose plus shows its start. New in the menu and its keys stay as they are.
     */
    val onNewTab: ((HostDocuments) -> Unit)? = null,
    /**
     * What its window works on, after its name in the window's title and alone in its title bar, as a game editor's
     * project by its name: the directory it works in ([HostDocuments.workspace]) by default, none while it works in none.
     */
    val workingOn: (HostDocuments) -> String? = { it.workspace?.name },
    /**
     * What wraps the main window's work area, everything under its tab bar but its status bar: a frame round it that says
     * what mode the program is in, as a game editor's while its game plays. As it is by default.
     */
    val body: @Composable (content: @Composable () -> Unit) -> Unit = { it() },
    /**
     * Its own signs and buttons at the main window's tab bar's end, before the search and the modules' signs: what its
     * build is doing and its Play button, as a game editor's. None by default.
     */
    val barStart: @Composable androidx.compose.foundation.layout.RowScope.(HostDocuments) -> Unit = {},
    /**
     * A document's icon on its tab where the document names none itself: what the program knows of its file, as a game
     * editor shows its asset's kind. None by default, the program's icon then.
     */
    val documentIcon: (com.isycat.editormodule.extension.EditorDocument) -> androidx.compose.ui.graphics.vector.ImageVector? = { null },
    /** A document's tip on its tab where the document gives none itself, as a game editor its asset's path. None by default. */
    val documentTip: (com.isycat.editormodule.extension.EditorDocument) -> String? = { null },
    /**
     * Whether a dock holding one panel draws that panel's tab above it, as a game editor's docks do, or the panel alone
     * with no strip above it, as the IDE's files. Alone by default. A panel can go without its own
     * ([com.isycat.editormodule.extension.EditorPanel.loneTab]).
     */
    val loneTabs: Boolean = false,
    /**
     * What the host's quick search finds of the program's own besides the host's ([hostSearchables]), after them: a game
     * editor's entities and assets. None by default.
     */
    val searchables: (HostDocuments) -> List<toolkit.ui.SearchResult> = { emptyList() },
    /** What the host's quick search says it finds besides commands, in its empty box; the host's words where null. */
    val searchFinds: String? = null,
    /** Whether its documents are text: quick search then shades the window a little, where it leaves a view as it is. */
    val overText: Boolean = false,
    /** What runs along the main window's foot, under its work area: what the program is doing, and where; none where null. */
    val statusBar: (@Composable (HostDocuments) -> Unit)? = null,
    /** Optional styled label shown beside the icon in the window's title bar; falls back to [workingOn] or [hostTitle] when null. */
    val titleBar: (@Composable (HostDocuments) -> androidx.compose.ui.text.AnnotatedString?)? = null,
    /**
     * The dittoSPACE project its bug and crash reports go to, by its id, key or name, where that is not its [id]: an IDE
     * whose id is `ide` names its own.
     */
    val reportsTo: String = id,
    /** What it is, for its menu's About; no such entry where null. */
    val about: ProgramAbout? = null,
    /** A piece of its action bar, shown as it asks how many buttons the person wants; it does not ask where null. */
    val actionBar: ActionBarPiece? = null,
    /**
     * How far under the title bar its windows' notices stand, as under a view's own toolbar for the documents as they
     * stand. They are in the middle of the whole window, whatever panels it shows.
     */
    val noticeTop: (HostDocuments) -> androidx.compose.ui.unit.Dp = { toolkit.ui.NOTICE_TOP },
    /**
     * How wide its panels' panes are at the sides and how high at the bottom, and where a split one divides, until the person drags them: for each of its editors
     * ([com.isycat.editormodule.extension.EditorDocument.editor]), and null for no document in front. The host's by default.
     */
    val dockSizes: (editor: String?) -> DockSizes = { DockSizes() },
    /**
     * The same while the document in front, one that a panel designs ([com.isycat.editormodule.extension.EditorPanel.designs]),
     * shows as its code, with that panel docked beside it. What the person drags is then kept for each of the two; null,
     * they share [dockSizes] and what was dragged.
     */
    val codeDockSizes: ((editor: String?) -> DockSizes)? = null,
    /**
     * Which panes start closed, for each of its editors ([com.isycat.editormodule.extension.EditorDocument.editor]), and
     * null for no document in front: as a game editor's assets show without the bottom one, `{ setOf(Pane.BOTTOM) }`. One
     * the person opens stays open in that editor, in later runs too. None by default.
     */
    val closedPanes: (editor: String?) -> Set<Pane> = { emptySet() },
    /**
     * What takes all that is carried over a window from other programs while its start shows, as
     * [com.isycat.editormodule.extension.EditorDocument.carryTarget] does over a document. None by default: files let go
     * there open, as Open opens them.
     */
    val startCarryTarget: ((HostDocuments) -> com.isycat.editormodule.CarryTarget?)? = null,
    /**
     * Where its new versions come from: the frame's runEditor then asks at its start whether to update, and does it, on
     * Windows, macOS and Linux (docs/updates.md). The version it has is its [about]'s, unless this names it. No updates where null.
     * In a browser, where nothing updates itself, it is where the program's desktop app is offered from.
     */
    val updates: toolkit.updates.UpdaterConfig? = null,
    /**
     * What shows with no document open: what starts one, and what opens one. Most programs show the frame's `HostStart`,
     * which this is where null, with their own recent documents and what to start from.
     */
    val start: (@Composable (HostDocuments) -> Unit)? = null,
) {
    init {
        require(id.isNotEmpty() && id.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }) { "a program's id is lowercase letters, digits and hyphens: \"$id\"" }
    }

    /** The version it is, as its [updates] are told apart by; null where it says none. */
    val version: String? get() = updates?.version ?: about?.version

    /** Where its commands' keys can act: in a document's tab, in its main view where it has one, and everywhere. */
    val keyScopes: List<KeyScope> get() = if (mainView == null) SCOPES else listOf(KeyScope.DOCUMENT, KeyScope.VIEW, KeyScope.EVERYWHERE)

    companion object {
        /** Where a program's keys can act without a main view: in a document's tab, and everywhere. */
        val SCOPES: List<KeyScope> = listOf(KeyScope.DOCUMENT, KeyScope.EVERYWHERE)
    }
}

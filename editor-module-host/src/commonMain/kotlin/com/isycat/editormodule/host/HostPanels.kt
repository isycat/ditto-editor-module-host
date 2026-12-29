package com.isycat.editormodule.host

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.HeldThings
import com.isycat.editormodule.extension.NamedThing
import com.isycat.editormodule.extension.PanelAction
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.PanelSide
import toolkit.files.Preferences
import toolkit.text.SourceText
import toolkit.ui.MenuItem

/** A module's panel ([EditorPanel]) as the host docks it round the documents, with its show command ([showCommand]). */
class HostPanel(val panel: EditorPanel<PanelPlace>) : DockPanel {
    override val name: String get() = panel.id
    override val title: SourceText get() = panel.title
    override val icon: ImageVector get() = panel.icon
    /** Whether it docks in the middle among the documents ([PanelSide.MIDDLE]), a tab of the tab bar. */
    override val document: Boolean get() = panel.side == PanelSide.MIDDLE

    val command: Command = showCommand(panel)
}

/**
 * The command that brings [panel] to the front of its dock, its pane shown, and gives it the keyboard; where it has the
 * keyboard already, hides its pane and gives the keyboard back to the document in front: IntelliJ IDEA's tool window
 * keys (Alt+7, the structure). One in a window of its own has that window brought to the front, and one docked in the
 * middle shows there; neither is hidden. One that shows only beside some documents brings forward the one of those turned
 * to last. Its id is `panel-` and the panel's id in lower case; its keys the panel's
 * ([EditorPanel.showKeys]). A program lists these in its keymap ([HostExtensions.panelCommands]).
 */
fun showCommand(panel: EditorPanel<*>): Command = Command(
    "panel-" + panel.id.lowercase().map { if (it == '/' || it == '=' || it == ',' || it.isWhitespace()) '-' else it }.joinToString(""),
    panel.title, SHOW_PANEL_EXPLAINS, PANELS, panel.showKeys, panel.macShowKeys,
)

/** Where the panels' show commands stand on the keys page, and the menu that lists them. */
const val PANELS: SourceText = "View"

private const val SHOW_PANEL_EXPLAINS: SourceText = "Brings the panel to the front with the keyboard, or hides it while it has the keyboard"

/**
 * Runs [panel]'s show command ([showCommand]). Whether it acted: not for a panel that shows only beside documents of
 * which none is open ([showable]).
 */
internal fun showOrHide(state: HostDocuments, panel: HostPanel): Boolean {
    val docks = state.docks
    if (!showable(state, panel)) return false
    val dock = docks.dockOf(panel)
    if (!panel.document && state.front?.coversWindow != true && docks.visible(panel) && dock != null && docks.keyboardIn == panel && docks.paneShown(dock.pane) && !docks.folds(dock) && docks.shown(dock) == panel) {
        docks.showPane(dock.pane, false)
        docks.keyboardIn = null
        state.front?.takeKeyboard()
    } else {
        bring(state, panel)
    }
    return true
}

/**
 * Brings [panel] to the front, in the middle where it docks there, and asks the frame to give it the keyboard. One that
 * does not show beside what is in front brings forward what it shows beside: the document turned to last of those, else
 * a panel docked in the middle. One designing that document ([EditorPanel.designs]) shows in its place then.
 */
internal fun bring(state: HostDocuments, panel: HostPanel) {
    state.leaveCovering()
    if (panel.document) return state.showPanel(panel)
    if (!state.docks.visible(panel)) besideDocument(state, panel)?.let(state::show) ?: besideMiddle(state, panel)?.let(state::showPanel)
    if (state.docks.visible(panel)) state.docks.call(panel)
}

/** Whether [bring] can show [panel]: beside what is in front, or beside something open it then brings forward. */
internal fun showable(state: HostDocuments, panel: HostPanel): Boolean =
    state.docks.visible(panel) || besideDocument(state, panel) != null || besideMiddle(state, panel) != null

private fun besideDocument(state: HostDocuments, panel: HostPanel): EditorDocument? =
    state.open.history.last { it in state.documents && state.docks.showsBeside(panel, it) } ?: state.documents.firstOrNull { state.docks.showsBeside(panel, it) }

private fun besideMiddle(state: HostDocuments, panel: HostPanel): HostPanel? =
    state.docks.panels.firstOrNull { it.document && panel.panel.showsBesidePanel(it.panel) }

/** A panel's show command's ask that it take the keyboard: a new one each time, for the frame to act on each. */
class KeyboardAsk(val panel: HostPanel)

/**
 * Where a program's modules' panels dock in its main window, each first on the side it names, in the order the modules
 * added them; one that shows only beside some documents ([EditorPanel.showsBeside]) or middle panels
 * ([EditorPanel.showsBesidePanel]) shows while one of those is in front, and while nothing is unless it says no ([EditorPanel.showsAlone]).
 * Each editor ([EditorDocument.editor]) keeps a layout of its own, which the panels follow as one of its documents comes
 * in front of the main window: where they dock, their sizes, the panes hidden and the windows they float in; the
 * documents' tabs are the window's, whichever is in front. With no document in front the panels stay as they are, in the
 * layout of the editor last in front, as its last document closing moves nothing. Kept in the program's preferences as the program quits, where
 * it has panels, and laid out again as each was left.
 */
class HostDocks(
    val panels: List<HostPanel>,
    /** The document in front, which panels show beside. */
    private val front: () -> EditorDocument?,
    private val preferences: Preferences?,
    /** The panel docked in the middle in front while no document is ([HostDocuments.middle]), which panels show beside. */
    private val middle: () -> HostPanel? = { null },
) : Docks<HostPanel>({ name -> panels.firstOrNull { it.name == name } }, defaultsOf(panels)) {
    /** Each editor's layout as [save] wrote it, by editor ([EditorDocument.editor]), but the one in use. */
    private val layouts = HashMap<String, String>()

    /** The editor whose layout the panels are in now, the one last in front of the main window; [START] before any was. */
    internal var editor: String = START
        private set

    /**
     * The panes' sizes by default in each editor ([EditorDocument.editor]), and with no document in front, null
     * ([EditorProgram.dockSizes]). What the person dragged, now or in a run before, stays ([defaultSizes]).
     */
    var sizes: (editor: String?) -> DockSizes = { DockSizes() }
        set(value) {
            field = value
            sizeBy(editor)
        }

    /** The same while the document in front shows as its code ([design]); null, as [sizes] says ([EditorProgram.codeDockSizes]). */
    var codeSizes: ((editor: String?) -> DockSizes)? = null
        set(value) {
            if (value == null) turn(false)
            field = value
            sizeBy(editor)
        }

    /**
     * The panes closed in each editor ([EditorDocument.editor]), and with no document in front, null, until the person
     * opens them there ([EditorProgram.closedPanes], [Docks.closedPanes]).
     */
    var closed: (editor: String?) -> Set<Pane> = { emptySet() }
        set(value) {
            field = value
            closeBy(editor)
        }

    private fun closeBy(editor: String) {
        closedPanes = closed(editor.takeIf { it != START })
    }

    /** Whether the panes have the sizes for code now ([codeSizes]); what was dragged of them in design is then in [aside], and the other way round. */
    private var asCode = false

    /** What was dragged in each editor, by [editor], in the one of design and code whose sizes the panes don't have now, or for code alone where the editor isn't in front. */
    private val aside = HashMap<String, String>()

    /** Gives the panes the sizes they have over code, or in design again. */
    private fun turn(code: Boolean) {
        if (code == asCode) return
        val now = dragged
        dragged = aside[editor]
        aside[editor] = now.orEmpty()
        asCode = code
        sizeBy(editor)
    }

    /** Also what was dragged of the sizes this editor's panes don't have now, in design or over code. */
    override fun reset() {
        super.reset()
        aside.remove(editor)
    }

    /** Whether [document] is one a panel designs that shows as its code, where that has sizes of its own. */
    private fun coded(document: EditorDocument?): Boolean = codeSizes != null && document != null && designs(document) && !designing(document)

    private fun sizeBy(editor: String) {
        defaultSizes = (codeSizes.takeIf { asCode } ?: sizes)(editor.takeIf { it != START })
    }

    init {
        if (panels.isNotEmpty()) preferences?.read(KEY)?.let { kept -> runCatching { read(kept) } }
        layouts.remove(editor)?.let { runCatching { load(it) } }
    }

    /** The editors' layouts, as [keep] wrote them: each `editor <name>` line, then that editor's layout ([save]); the last is the one that was in use. */
    private fun read(kept: String) {
        var name: String? = null
        val lines = StringBuilder()
        fun end() {
            name?.let {
                if (it.endsWith(AS_CODE)) aside[it.removeSuffix(AS_CODE)] = lines.toString() else {
                    layouts[it] = lines.toString()
                    editor = it
                }
            }
            lines.clear()
        }
        for (line in kept.lines()) {
            if (line.startsWith(EDITOR)) {
                end()
                name = line.removePrefix(EDITOR)
            } else lines.append(line).append('\n')
        }
        end()
    }

    /**
     * Lays the panels out as [editor] left them, its first time by default, keeping the layout of the one before; the
     * documents' tabs stay as they are ([layBeside]). Null, no document in front, leaves the panels as they are; so does
     * the first editor of all, which takes them as the person laid them out at the start. [document] is the one in front.
     */
    internal fun follow(editor: String?, document: EditorDocument? = null) {
        if (editor == null) return
        // A layout is kept with the sizes of design.
        if (editor != this.editor) turn(false)
        move(editor)
        turn(coded(document))
    }

    private fun move(editor: String) {
        if (editor == this.editor) return
        val before = this.editor
        this.editor = editor
        if (before != START) layouts[before] = save()
        sizeBy(editor)
        closeBy(editor)
        if (before == START && editor !in layouts) return
        layBeside(layouts.remove(editor))
    }

    /** Where the panels work, which their own entries act through ([EditorPanel.headingMenu]) and which says whether they show alone; none until the host is made. */
    internal var place: PanelPlace? = null

    override fun headingEntries(panel: HostPanel): List<MenuItem> = place?.let(panel.panel::headingMenu).orEmpty()

    override fun namedThing(panel: HostPanel): NamedThing? = place?.let(panel.panel::namedThing)

    override fun headingActions(panel: HostPanel): List<PanelAction> = place?.let(panel.panel::headingActions).orEmpty()

    override fun heldThings(panel: HostPanel): HeldThings? = place?.let(panel.panel::heldThings)

    override fun topRow(panel: HostPanel): (@Composable RowScope.() -> Unit)? = place?.let(panel.panel::topRow)

    override fun topRowLine(panel: HostPanel): Boolean = panel.panel.topRowLine

    override fun loneTab(panel: HostPanel): Boolean = panel.panel.loneTab

    override fun loneTitle(panel: HostPanel): Boolean = panel.panel.loneTitle

    /** Folds it, the keyboard going back from it to the document in front. */
    override fun fold(panel: HostPanel) {
        val had = keyboardIn == panel
        super.fold(panel)
        if (had) {
            keyboardIn = null
            front()?.takeKeyboard()
        }
    }

    /** The panel the keyboard is in, as the frame finds it; null where it is in none. */
    var keyboardIn: HostPanel? by mutableStateOf(null)

    /** The last ask that a panel take the keyboard ([showCommand]), which the frame gives it once the panel shows; null once given. */
    var keyboardAsked: KeyboardAsk? by mutableStateOf(null)

    /** Brings [panel], one docked beside the documents, to the front ([show]) and asks the frame to give it the keyboard ([keyboardAsked]). */
    fun call(panel: HostPanel) {
        show(panel)
        keyboardAsked = KeyboardAsk(panel)
    }

    /** The panel whose show command [command] is ([showCommand]); null for any other command. */
    fun panelOf(command: Command): HostPanel? = panels.firstOrNull { it.command == command }

    /** Whether [panel] shows beside [document], in front or not, as it stands now: in design or as itself ([EditorPanel.showsBeside]). */
    fun showsBeside(panel: HostPanel, document: EditorDocument): Boolean =
        place?.let { panel.panel.showsBeside(document, it) } ?: panel.panel.showsBeside(document)

    override fun visible(panel: HostPanel): Boolean = panel.document ||
        (front()?.let { front -> showsBeside(panel, front) && !(designing(front) && panel.panel.designs(front)) }
            ?: middle()?.let { panel.panel.showsBesidePanel(it.panel) } ?: place?.let(panel.panel::showsAlone) ?: panel.panel.showsAlone)

    /**
     * The panels that show now, the one with the keyboard first: each dock's in front but where its pane is hidden or it is
     * folded to its heading, those in windows of their own, and the one in the middle. Preferences in front, they are the
     * ones it stands over, which stay as they were.
     */
    fun showing(): List<HostPanel> {
        val beside = Dock.entries.filter { it != Dock.CENTER && paneShown(it.pane) && !folds(it) }.mapNotNull(::shown)
        val inMiddle = front()?.let(::designerOf) ?: middle()
        return (beside + detached.filter(::visible) + listOfNotNull(inMiddle)).distinct().sortedByDescending { it == keyboardIn }
    }

    /** The documents shown as themselves rather than in design ([HostDocuments.design]). */
    private val asThemselves = androidx.compose.runtime.mutableStateMapOf<EditorDocument, Boolean>()

    /** The panel designing [document] in the middle in its place ([EditorPanel.designs]), where one does and it is in design. */
    fun designerOf(document: EditorDocument): HostPanel? =
        if (asThemselves[document] == true) null else panels.firstOrNull { it.panel.designs(document) }

    /**
     * Whether a panel designs [document] ([EditorPanel.designs]), in design now or not: one to offer the choice between the
     * two for. Which shows is [designerOf]'s to say, and [design] turns to the other.
     */
    fun designs(document: EditorDocument): Boolean = panels.any { it.panel.designs(document) }

    private fun designing(document: EditorDocument): Boolean = designerOf(document) != null

    /** Shows [document] in design, its designing panel in the middle, or as itself with that panel docked beside. */
    fun design(document: EditorDocument, design: Boolean) {
        if (design) asThemselves.remove(document) else asThemselves[document] = true
        if (document == front()) turn(coded(document))
    }

    /** Forgets [document] as it closes. */
    internal fun closed(document: EditorDocument) {
        asThemselves.remove(document)
    }

    /** Keeps every editor's layout in the preferences, the one in use last, as it stands now. */
    fun keep() {
        if (panels.isEmpty()) return
        val was = asCode
        turn(false)
        // Those for code first: the last is the layout in use.
        val all = aside.mapKeys { it.key + AS_CODE } + layouts + (editor to save())
        turn(was)
        preferences?.write(KEY, buildString { for ((name, layout) in all) append(EDITOR).append(name).append('\n').append(layout) })
    }

    internal companion object {
        private const val KEY = "docks"
        private const val EDITOR = "editor "

        /** Ends the name of what is kept of an editor's sizes over code ([codeSizes]). */
        private const val AS_CODE = " as code"

        /** The editor named until a first document comes in front of the main window: the program's start. */
        const val START = "start"

        /** The editor [document] is in: its own name for it ([EditorDocument.editor]), else its class's. */
        fun editorOf(document: EditorDocument): String = document.editor ?: document::class.simpleName ?: "document"

        private fun defaultsOf(panels: List<HostPanel>): List<Pair<Dock, List<HostPanel>>> = listOf(
            Dock.LEFT to panels.filter { it.panel.side == PanelSide.LEFT },
            Dock.LEFT_LOWER to panels.filter { it.panel.side == PanelSide.LEFT_LOWER },
            Dock.CENTER to panels.filter { it.panel.side == PanelSide.MIDDLE },
            Dock.RIGHT to panels.filter { it.panel.side == PanelSide.RIGHT },
            Dock.RIGHT_LOWER to panels.filter { it.panel.side == PanelSide.RIGHT_LOWER },
            Dock.BOTTOM to panels.filter { it.panel.side == PanelSide.BOTTOM },
        )
    }
}

/** Where a module's panel works on the host: the program's documents, and the one in front. */
class HostPanelPlace internal constructor(private val state: HostDocuments, override val inMiddle: Boolean, private val shows: () -> EditorDocument?) : PanelPlace {
    constructor(state: HostDocuments, inMiddle: Boolean = false) : this(state, inMiddle, { state.worksOn })

    override val documents get() = state.moduleContext
    override val front: EditorDocument? get() = shows()
    override fun inDesign(document: EditorDocument): Boolean = state.docks.designerOf(document) != null
    override fun design(document: EditorDocument, design: Boolean) = state.docks.design(document, design)
}

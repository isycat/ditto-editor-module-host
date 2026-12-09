package com.isycat.editormodule.host

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.PanelSide
import toolkit.files.Preferences
import toolkit.text.SourceText

/** A module's panel ([EditorPanel]) as the host docks it round the documents, with its show command ([showCommand]). */
class HostPanel(val panel: EditorPanel<PanelPlace>) : DockPanel {
    override val name: String get() = panel.id
    override val title: SourceText get() = panel.title
    override val icon: ImageVector get() = panel.icon
    override val document: Boolean get() = false

    val command: Command = showCommand(panel)
}

/**
 * The command that brings [panel] to the front of its dock, its pane shown, and gives it the keyboard; where it has the
 * keyboard already, hides its pane and gives the keyboard back to the document in front: IntelliJ IDEA's tool window
 * keys (Alt+7, the structure). Its id is `panel-` and the panel's id in lower case; its keys the panel's
 * ([EditorPanel.keys]). A program lists these in its keymap ([HostExtensions.panelCommands]).
 */
fun showCommand(panel: EditorPanel<*>): Command = Command(
    "panel-" + panel.id.lowercase().map { if (it == '/' || it == '=' || it == ',' || it.isWhitespace()) '-' else it }.joinToString(""),
    panel.title, SHOW_PANEL_EXPLAINS, PANELS, panel.keys, panel.macKeys,
)

/** Where the panels' show commands stand on the keys page, and the menu that lists them. */
const val PANELS: SourceText = "View"

private const val SHOW_PANEL_EXPLAINS: SourceText = "Brings the panel to the front with the keyboard, or hides it while it has the keyboard"

/**
 * Runs [panel]'s show command ([showCommand]): hides its pane where the panel has the keyboard, in front of its dock,
 * the document in front taking the keyboard; else brings it to the front and asks the frame to give it the keyboard
 * ([HostDocks.keyboardAsked]). Whether it acted: not for a panel that shows only beside other documents than the one in front.
 */
fun showPanel(state: HostDocuments, panel: HostPanel): Boolean {
    val docks = state.docks
    if (!docks.visible(panel)) return false
    val dock = docks.dockOf(panel)
    if (dock != null && docks.keyboardIn == panel && docks.paneShown(dock.pane) && docks.shown(dock) == panel) {
        docks.showPane(dock.pane, false)
        docks.keyboardIn = null
        state.front?.takeKeyboard()
        return true
    }
    docks.call(panel)
    return true
}

/** A panel's show command's ask that it take the keyboard: a new one each time, for the frame to act on each. */
class KeyboardAsk(val panel: HostPanel)

/**
 * Where a program's modules' panels dock in its main window, each first on the side it names, in the order the modules
 * added them; one that shows only beside some documents ([EditorPanel.showsBeside]) shows while one of those is in front.
 * Kept in the program's preferences as the program quits, where it has panels, and laid out again as it was left.
 */
class HostDocks(
    val panels: List<HostPanel>,
    /** The document in front, which panels show beside. */
    private val front: () -> EditorDocument?,
    private val preferences: Preferences?,
) : Docks<HostPanel>({ name -> panels.firstOrNull { it.name == name } }, defaultsOf(panels)) {
    init {
        if (panels.isNotEmpty()) preferences?.read(KEY)?.let { kept -> runCatching { load(kept) } }
    }

    override fun visible(panel: HostPanel): Boolean = front()?.let(panel.panel::showsBeside) ?: true

    /** The panel the keyboard is in, as the frame finds it; null where it is in none. */
    var keyboardIn: HostPanel? by mutableStateOf(null)

    /** The last ask that a panel take the keyboard ([showPanel]), which the frame gives it once the panel shows. */
    var keyboardAsked: KeyboardAsk? by mutableStateOf(null)

    /** Brings [panel] to the front ([show]) and asks the frame to give it the keyboard ([keyboardAsked]). */
    fun call(panel: HostPanel) {
        show(panel)
        keyboardAsked = KeyboardAsk(panel)
    }

    /** The panel whose show command [command] is ([showCommand]); null for any other command. */
    fun panelOf(command: Command): HostPanel? = panels.firstOrNull { it.command == command }

    /** Keeps the layout as it stands now in the preferences. */
    fun keep() {
        if (panels.isNotEmpty()) preferences?.write(KEY, save())
    }

    private companion object {
        const val KEY = "docks"

        fun defaultsOf(panels: List<HostPanel>): List<Pair<Dock, List<HostPanel>>> = listOf(
            Dock.LEFT to panels.filter { it.panel.side == PanelSide.LEFT },
            Dock.RIGHT to panels.filter { it.panel.side == PanelSide.RIGHT },
            Dock.BOTTOM to panels.filter { it.panel.side == PanelSide.BOTTOM },
        )
    }
}

/** Where a module's panel works on the host: the program's documents, and the one in front. */
class HostPanelPlace(private val state: HostDocuments) : PanelPlace {
    override val documents get() = state.documentContext
    override val front: EditorDocument? get() = state.front
}

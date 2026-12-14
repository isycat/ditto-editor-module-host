package com.isycat.editormodule.host

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.PanelSide
import toolkit.files.Preferences
import toolkit.text.SourceText

/** A module's panel ([EditorPanel]) as the host docks it round the documents. */
class HostPanel(val panel: EditorPanel<PanelPlace>) : DockPanel {
    override val name: String get() = panel.id
    override val title: SourceText get() = panel.title
    override val icon: ImageVector get() = panel.icon
    /** Whether it docks in the middle among the documents ([PanelSide.MIDDLE]), a tab of the tab bar. */
    override val document: Boolean get() = panel.side == PanelSide.MIDDLE
}

/**
 * Where a program's modules' panels dock in its main window, each first on the side it names, in the order the modules
 * added them; one that shows only beside some documents ([EditorPanel.showsBeside]) or middle panels
 * ([EditorPanel.showsBesidePanel]) shows while one of those is in front.
 * Kept in the program's preferences as the program quits, where it has panels, and laid out again as it was left.
 */
class HostDocks(
    val panels: List<HostPanel>,
    /** The document in front, which panels show beside. */
    private val front: () -> EditorDocument?,
    private val preferences: Preferences?,
    /** The panel docked in the middle in front while no document is ([HostDocuments.middle]), which panels show beside. */
    private val middle: () -> HostPanel? = { null },
) : Docks<HostPanel>({ name -> panels.firstOrNull { it.name == name } }, defaultsOf(panels)) {
    init {
        if (panels.isNotEmpty()) preferences?.read(KEY)?.let { kept -> runCatching { load(kept) } }
    }

    override fun visible(panel: HostPanel): Boolean = panel.document ||
        (front()?.let(panel.panel::showsBeside) ?: middle()?.let { panel.panel.showsBesidePanel(it.panel) } ?: true)

    /** Keeps the layout as it stands now in the preferences. */
    fun keep() {
        if (panels.isNotEmpty()) preferences?.write(KEY, save())
    }

    private companion object {
        const val KEY = "docks"

        fun defaultsOf(panels: List<HostPanel>): List<Pair<Dock, List<HostPanel>>> = listOf(
            Dock.LEFT to panels.filter { it.panel.side == PanelSide.LEFT },
            Dock.CENTER to panels.filter { it.panel.side == PanelSide.MIDDLE },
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

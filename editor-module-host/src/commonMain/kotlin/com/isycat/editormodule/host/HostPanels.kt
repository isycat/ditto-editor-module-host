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
                layouts[it] = lines.toString()
                editor = it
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
     * the first editor of all, which takes them as the person laid them out at the start.
     */
    internal fun follow(editor: String?) {
        if (editor == null || editor == this.editor) return
        val before = this.editor
        this.editor = editor
        if (before == START && editor !in layouts) return
        if (before != START) layouts[before] = save()
        layBeside(layouts.remove(editor))
    }

    override fun visible(panel: HostPanel): Boolean = panel.document ||
        (front()?.let { front -> panel.panel.showsBeside(front) && !(designing(front) && panel.panel.designs(front)) }
            ?: middle()?.let { panel.panel.showsBesidePanel(it.panel) } ?: true)

    /** The documents shown as themselves rather than in design ([HostDocuments.design]). */
    private val asThemselves = androidx.compose.runtime.mutableStateMapOf<EditorDocument, Boolean>()

    /** The panel designing [document] in the middle in its place ([EditorPanel.designs]), where one does and it is in design. */
    fun designerOf(document: EditorDocument): HostPanel? =
        if (asThemselves[document] == true) null else panels.firstOrNull { it.panel.designs(document) }

    private fun designing(document: EditorDocument): Boolean = designerOf(document) != null

    /** Shows [document] in design, its designing panel in the middle, or as itself with that panel docked beside. */
    fun design(document: EditorDocument, design: Boolean) {
        if (design) asThemselves.remove(document) else asThemselves[document] = true
    }

    /** Forgets [document] as it closes. */
    internal fun closed(document: EditorDocument) {
        asThemselves.remove(document)
    }

    /** Keeps every editor's layout in the preferences, the one in use last, as it stands now. */
    fun keep() {
        if (panels.isEmpty()) return
        val all = layouts + (editor to save())
        preferences?.write(KEY, buildString { for ((name, layout) in all) append(EDITOR).append(name).append('\n').append(layout) })
    }

    internal companion object {
        private const val KEY = "docks"
        private const val EDITOR = "editor "

        /** The editor named until a first document comes in front of the main window: the program's start. */
        const val START = "start"

        /** The editor [document] is in: its own name for it ([EditorDocument.editor]), else its class's. */
        fun editorOf(document: EditorDocument): String = document.editor ?: document::class.simpleName ?: "document"

        private fun defaultsOf(panels: List<HostPanel>): List<Pair<Dock, List<HostPanel>>> = listOf(
            Dock.LEFT to panels.filter { it.panel.side == PanelSide.LEFT },
            Dock.CENTER to panels.filter { it.panel.side == PanelSide.MIDDLE },
            Dock.RIGHT to panels.filter { it.panel.side == PanelSide.RIGHT },
            Dock.RIGHT_LOWER to panels.filter { it.panel.side == PanelSide.RIGHT_LOWER },
            Dock.BOTTOM to panels.filter { it.panel.side == PanelSide.BOTTOM },
        )
    }
}

/** Where a module's panel works on the host: the program's documents, and the one in front. */
class HostPanelPlace(private val state: HostDocuments, override val inMiddle: Boolean = false) : PanelPlace {
    override val documents get() = state.moduleContext
    override val front: EditorDocument? get() = state.front
    override fun design(document: EditorDocument, design: Boolean) = state.docks.design(document, design)
}

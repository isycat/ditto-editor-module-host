package com.isycat.editormodule.host

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.extension.HeldThings
import com.isycat.editormodule.extension.NamedThing
import com.isycat.editormodule.extension.PanelAction
import toolkit.text.SourceText
import toolkit.ui.follow

/**
 * A panel a program docks: [name] is kept in saved layouts. A [document] panel shows in the middle, as a tab of the
 * window's tab bar; every other docks in the panes round it.
 */
interface DockPanel {
    val name: String
    val title: SourceText
    val icon: ImageVector
    val document: Boolean
}

/** The four panes of the main window: the documents in the middle, and three round them that panels dock in. */
enum class Pane { LEFT, CENTER, RIGHT, BOTTOM }

/**
 * Where panels dock in the main window: a pane, or the second half of one split in two, the left and right panes top
 * and bottom, the bottom pane left and right.
 */
enum class Dock(val pane: Pane) {
    LEFT(Pane.LEFT), LEFT_LOWER(Pane.LEFT), CENTER(Pane.CENTER), RIGHT(Pane.RIGHT), RIGHT_LOWER(Pane.RIGHT),
    BOTTOM(Pane.BOTTOM), BOTTOM_RIGHT(Pane.BOTTOM);

    /** Whether this is a pane's second half, which only shows once something docks there. */
    val second: Boolean get() = this == LEFT_LOWER || this == RIGHT_LOWER || this == BOTTOM_RIGHT

    companion object {
        /** A pane's halves: its whole, or first half, then its second. */
        fun of(pane: Pane): List<Dock> = entries.filter { it.pane == pane }
    }
}

/**
 * A tab being dragged to a new place: its panel, and where the pointer is in the main window, in its pixels. While
 * one is, the place it would go shows; let go there, it docks; let go outside the work area, it floats in a window.
 */
class TabDrag<P : DockPanel>(val panel: P) {
    var pointer: Offset by mutableStateOf(Offset.Unspecified)
}

/**
 * Where the docks, their tabs and the work area around them lie in the main window, in its pixels, as laid out last:
 * from its Compose root, where its places in the window are measured from, as the pointer's are. A place "in the
 * window" as Compose works it out asks the system for the window's place on the screen, twice; asked as every tab and
 * dock moved, it held the interface.
 */
class DockGeometry<P : DockPanel> {
    val docks = mutableStateMapOf<Dock, Rect>()
    var workspace: Rect by mutableStateOf(Rect.Zero)
    val tabs = HashMap<P, Rect>()

    /** The docks whose tabs stand in a column down their left edge, by how wide that is; the others have a strip over them. */
    val columns = mutableStateMapOf<Dock, Float>()

    /** Whether the bottom pane runs under the left one too, which ends over it; else it lies between the panes at the sides. */
    var bottomUnderLeft: Boolean by mutableStateOf(false)

    /** The tab being dragged, if one is. */
    var dragging: TabDrag<P>? by mutableStateOf(null)
}

/**
 * Where a dragged tab would go: a [dock] and its place among that dock's tabs, shown as [zone]; no dock and [floats],
 * out of the work area, into a window of its own; no dock otherwise, nowhere, as a panel over the documents.
 */
data class TabDrop(val dock: Dock?, val index: Int, val zone: Rect, val floats: Boolean = false)

/**
 * Where a panel's window of its own stands, its frame included, in the units of the system it is on: device pixels on
 * Windows and X11, points on macOS. Where [maximised], the place it goes back to from there.
 */
data class FloatingPlace(val x: Int, val y: Int, val width: Int, val height: Int, val maximised: Boolean = false)

/**
 * The menu open at the end of [panel]'s heading, that of its action called [action] ([Docks.openMenu]); [opened] are the
 * entries whose submenus show as it opens, by their labels, the menu's first and that submenu's next.
 */
class HeadingMenu<P : DockPanel>(val panel: P, val action: String, val opened: List<String> = emptyList())

/**
 * How wide the panes at the sides are and how high the bottom one is until the person drags them, and the share its first
 * half has of a pane that is split: the upper of the left and right panes' height, the left of the bottom one's width.
 */
data class DockSizes(
    val left: Dp = Docks.DEFAULT_LEFT, val right: Dp = Docks.DEFAULT_RIGHT, val bottom: Dp = Docks.DEFAULT_BOTTOM,
    val leftSplit: Float = Docks.DEFAULT_SPLIT, val rightSplit: Float = Docks.DEFAULT_RIGHT_SPLIT, val bottomSplit: Float = Docks.DEFAULT_SPLIT,
)

/**
 * Which of a program's panels sits where: tabs in each dock, the sizes between them, and the panels that float in
 * windows of their own. It saves as a few lines of text, so the layout reopens exactly as it was left, and resets to
 * [defaults], where each panel docks by default, in order. [named] finds a panel by the name a saved layout keeps.
 */
open class Docks<P : DockPanel>(
    private val named: (String) -> P?,
    /** Where each panel docks by default, in order. */
    val defaults: List<Pair<Dock, List<P>>>,
) {
    val tabs: Map<Dock, SnapshotStateList<P>> = Dock.entries.associateWith { mutableStateListOf() }
    val active = mutableStateMapOf<Dock, P>()
    val detached = mutableStateListOf<P>()

    /** Where a detached panel returns to. */
    private val home = HashMap<P, Dock>()

    /** And its place among that dock's tabs. */
    private val homeIndex = HashMap<P, Int>()

    /** Where a panel dragged out of the main window was let go, for its window to open there. */
    val floatingAt = HashMap<P, DpOffset>()

    /**
     * Where each panel's window of its own last stood, for it to open there again, after a restart too: kept with the
     * layout. The native frame's windows open there; the JVM's keep what is here as it is.
     */
    val places = HashMap<P, FloatingPlace>()

    /** Tells where a panel's window stands now, while it has one ([placedBy]). */
    private val standing = HashMap<P, () -> FloatingPlace?>()

    /** [panel]'s window opened, and [stands] tells where it is as the layout is saved or the panel leaves it; null as it closes. */
    fun placedBy(panel: P, stands: (() -> FloatingPlace?)?) {
        if (stands != null) standing[panel] = stands else standing.remove(panel)
    }

    /** Keeps where [panel]'s window stands now, as it closes with the panel still out of its docks: it opens there again. */
    fun keepPlace(panel: P) {
        val at = standing[panel]?.invoke() ?: return
        places[panel] = at
        floatingAt.remove(panel)
    }

    private fun place(panel: P) {
        standing[panel]?.invoke()?.let { places[panel] = it }
    }

    /** The panes' sizes and splits until the person drags them ([leftWidth], [rightWidth], [bottomHeight], [leftSplit] and the others). */
    var defaultSizes: DockSizes by mutableStateOf(DockSizes())

    // As the person dragged them; null for one never dragged, which goes by [defaultSizes] and is saved as such.
    private var draggedLeft: Dp? by mutableStateOf(null)
    private var draggedRight: Dp? by mutableStateOf(null)
    private var draggedBottom: Dp? by mutableStateOf(null)
    private var draggedLeftSplit: Float? by mutableStateOf(null)
    private var draggedRightSplit: Float? by mutableStateOf(null)
    private var draggedBottomSplit: Float? by mutableStateOf(null)

    var leftWidth: Dp
        get() = draggedLeft ?: defaultSizes.left
        set(value) { draggedLeft = value }
    var rightWidth: Dp
        get() = draggedRight ?: defaultSizes.right
        set(value) { draggedRight = value }
    var bottomHeight: Dp
        get() = draggedBottom ?: defaultSizes.bottom
        set(value) { draggedBottom = value }

    /** Where each split pane divides, as a share of it: of the left and right panes' height, the bottom's width. */
    var leftSplit: Float
        get() = draggedLeftSplit ?: defaultSizes.leftSplit.coerceIn(SPLITS)
        set(value) { draggedLeftSplit = value }
    var rightSplit: Float
        get() = draggedRightSplit ?: defaultSizes.rightSplit.coerceIn(SPLITS)
        set(value) { draggedRightSplit = value }
    var bottomSplit: Float
        get() = draggedBottomSplit ?: defaultSizes.bottomSplit.coerceIn(SPLITS)
        set(value) { draggedBottomSplit = value }

    /** What the person dragged of the panes' sizes and splits, as [save] writes it; set, it is that, and null none of it. */
    internal var dragged: String?
        get() = buildString {
            append("sizes")
            for (size in listOf(draggedLeft, draggedRight, draggedBottom)) append(' ').append(size?.value ?: "-")
            append(' ').append(DRAGGED).append('\n')
            append("splits")
            for (split in listOf(draggedLeftSplit, draggedRightSplit, draggedBottomSplit)) append(' ').append(split ?: "-")
            append(' ').append(DRAGGED).append('\n')
        }
        set(text) {
            val lines = text.orEmpty().lines().map { line -> line.trim().split(' ').filter { it.isNotEmpty() } }
            fun read(name: String, first: List<Float>): List<Float?> {
                val words = lines.lastOrNull { it.firstOrNull() == name }.orEmpty()
                val read = words.drop(1).take(3).map { it.toFloatOrNull() }.takeIf { it.size == 3 } ?: return listOf(null, null, null)
                // Before 0.47.0 every one was written, dragged or not: one that is what they all began with was not.
                return if (words.getOrNull(4) == DRAGGED) read else read.zip(first) { size, began -> size.takeIf { it != began } }
            }
            val (left, right, bottom) = read("sizes", FIRST_SIZES)
            draggedLeft = left?.coerceIn(120f, 1200f)?.dp
            draggedRight = right?.coerceIn(160f, 1200f)?.dp
            draggedBottom = bottom?.coerceIn(80f, 1200f)?.dp
            val (leftSplit, rightSplit, bottomSplit) = read("splits", FIRST_SPLITS)
            draggedLeftSplit = leftSplit?.coerceIn(SPLITS)
            draggedRightSplit = rightSplit?.coerceIn(SPLITS)
            draggedBottomSplit = bottomSplit?.coerceIn(SPLITS)
        }

    /** [pane] goes back to the size it has until it is dragged ([defaultSizes]). */
    fun resetSize(pane: Pane) {
        when (pane) {
            Pane.LEFT -> draggedLeft = null
            Pane.RIGHT -> draggedRight = null
            Pane.BOTTOM -> draggedBottom = null
            Pane.CENTER -> Unit
        }
    }

    /** [pane] divides again where it does until that is dragged ([defaultSizes]). */
    fun resetSplit(pane: Pane) {
        when (pane) {
            Pane.LEFT -> draggedLeftSplit = null
            Pane.RIGHT -> draggedRightSplit = null
            Pane.BOTTOM -> draggedBottomSplit = null
            Pane.CENTER -> Unit
        }
    }

    fun dockOf(panel: P): Dock? = Dock.entries.firstOrNull { panel in tabs.getValue(it) }

    /** Whether [panel] shows now: every panel, but where the program shows some only beside what is in front. */
    open fun visible(panel: P): Boolean = true

    /** [dock]'s tabs that show now. */
    fun shownTabs(dock: Dock): List<P> = tabs.getValue(dock).filter(::visible)

    /** The panel [dock] shows: its active one while it shows, else its first that does; null when none does. */
    fun shown(dock: Dock): P? = active[dock]?.takeIf(::visible) ?: shownTabs(dock).firstOrNull()

    /** Whether [pane] shows: whether any of its tabs does, and the person has not hidden it ([showPane]). The middle always shows. */
    fun paneShown(pane: Pane): Boolean = pane == Pane.CENTER || (pane !in hidden && holdsPanels(pane))

    /** Whether any of [pane]'s tabs shows, hidden or not. */
    fun holdsPanels(pane: Pane): Boolean = Dock.of(pane).any { shownTabs(it).isNotEmpty() }

    /**
     * The panes hidden now, by the person, as Alt+1 hides the left one, or from the start ([closedPanes]): their panels
     * stay docked there, out of sight, till shown.
     */
    val hidden = mutableStateListOf<Pane>()

    /** The panes the person had shown after they were hidden: these stay so, whatever [closedPanes] says. */
    private val opened = LinkedHashSet<Pane>()

    /** The panes that are hidden until the person shows them, and again after [reset]: none by default. The middle always shows. */
    var closedPanes: Set<Pane> = emptySet()
        set(value) {
            val before = field
            field = value - Pane.CENTER
            hidden.removeAll { it in before && it !in field }
            for (pane in field) if (pane !in opened && pane !in hidden) hidden += pane
        }

    /** The halves of split panes folded to their headings, the other half having their room ([folds]). */
    private val folded = mutableStateListOf<Dock>()

    /** Whether [dock] shows its heading alone: folded, and the other half of its pane shows. */
    fun folds(dock: Dock): Boolean = dock in folded && Dock.of(dock.pane).any { it != dock && shownTabs(it).isNotEmpty() }

    /**
     * Folds the dock [panel] is in, as its heading's menu does: to its heading, where the other half of its pane shows
     * and is not folded itself; else the whole pane is put away ([showPane]). [show] brings either back.
     */
    open fun fold(panel: P) {
        val dock = dockOf(panel)?.takeIf { it != Dock.CENTER } ?: return
        if (Dock.of(dock.pane).any { it != dock && shownTabs(it).isNotEmpty() && it !in folded }) { if (dock !in folded) folded += dock }
        else showPane(dock.pane, false)
    }

    /** [panel]'s own entries, over what every panel's heading can do in the menu a right press on it opens: none by default. */
    open fun headingEntries(panel: P): List<toolkit.ui.MenuItem> = emptyList()

    /** The one named thing [panel] shows now, which its heading names in place of its title, read as state; null for none. */
    open fun namedThing(panel: P): NamedThing? = null

    /** What [panel]'s heading offers at once while it is in front, read as state: nothing by default. */
    open fun headingActions(panel: P): List<PanelAction> = emptyList()

    /** The heading's menu that is open, as the person or [openMenu] opened it; null for none, and null closes it. */
    var menuOpen: HeadingMenu<P>? by mutableStateOf(null)

    /**
     * Brings [panel] to the front and opens the menu of its action called [action] ([headingActions]), as a press on that
     * does, with the submenus [opened] names by their labels showing, the menu's first and that submenu's next, as a tour
     * opens them. False where the panel offers no such menu now, and nothing happens.
     */
    fun openMenu(panel: P, action: String, opened: List<String> = emptyList()): Boolean {
        if (headingActions(panel).none { it.name == action && it.enabled && it.menu != null }) return false
        show(panel)
        menuOpen = HeadingMenu(panel, action, opened)
        return true
    }

    /** The things [panel] holds beside what it shows by itself, read as state; null for none. */
    open fun heldThings(panel: P): HeldThings? = null

    /** [panel]'s own top row, over what it shows, read as state; null for none. What draws the panel's content draws it above that. */
    open fun topRow(panel: P): (@Composable RowScope.() -> Unit)? = null

    /** Whether a line parts [panel]'s own top row ([topRow]) from what it shows under it. */
    open fun topRowLine(panel: P): Boolean = true

    /** Whether [panel] has its tab above it while it is alone in its dock, where lone panels have theirs. */
    open fun loneTab(panel: P): Boolean = true

    /** Whether [panel]'s title stands over it while it is alone in its dock without its tab and shows no [namedThing]. */
    open fun loneTitle(panel: P): Boolean = false

    @Deprecated("Has no effect: say which thing the panel shows with namedThing")
    open fun showsNamed(panel: P): Boolean = false

    /** Shows [pane] or hides it, its panels as they were. */
    fun showPane(pane: Pane, shown: Boolean) {
        if (shown) {
            if (hidden.remove(pane)) opened += pane
        } else if (pane != Pane.CENTER && pane !in hidden) {
            hidden += pane
            opened -= pane
        }
    }

    /** Brings [panel] to the front of its dock, where it docks, its pane shown; one floating stays as it is. */
    open fun show(panel: P) {
        if (panel in detached) return
        val dock = dockOf(panel) ?: return
        active[dock] = panel
        folded.remove(dock)
        showPane(dock.pane, true)
    }

    /** Moves [panel] to [dock], [index] among its tabs, the last by default, and brings it to the front there, its pane shown. */
    fun moveTo(panel: P, dock: Dock, index: Int = Int.MAX_VALUE) {
        require(panel.document == (dock == Dock.CENTER)) { "${panel.title} docks ${if (panel.document) "in the middle" else "beside it"}" }
        val list = tabs.getValue(dock)
        val was = list.indexOf(panel)
        remove(panel)
        // Within its own dock, the tabs after its old place each move one up as it leaves.
        list.add((if (was in 0 until index) index - 1 else index).coerceIn(0, list.size), panel)
        active[dock] = panel
        folded.remove(dock)
        showPane(dock.pane, true)
    }

    /** Moves [panel] among its dock's tabs to where [order], the new order of those of its kind there, puts it. */
    fun follow(panel: P, order: List<P>) {
        val dock = dockOf(panel) ?: return
        tabs.getValue(dock).follow(order, panel)
    }

    /** Puts [panel] in a window of its own, at [at] on the screen when given, as a tab dragged out lands. */
    fun detach(panel: P, at: DpOffset? = null) {
        val dock = dockOf(panel) ?: return
        home[panel] = dock
        homeIndex[panel] = tabs.getValue(dock).indexOf(panel)
        remove(panel)
        detached += panel
        if (at != null) floatingAt[panel] = at else floatingAt.remove(panel)
    }

    /**
     * Where a tab let go of at [point] goes, given where the docks lie. A document's tab goes to the middle, where the
     * tab bar is, or floats outside the work area. A panel's: a pane showing nothing has a band [band] pixels wide
     * along its edge of the work area that takes it, but on a column of tabs there; over a dock, that dock takes it, among its tabs where the point is on
     * their strip, [strip] pixels tall, or on their column ([DockGeometry.columns]), or after them; over the far part of a pane not yet split (its lower part, or the
     * bottom pane's right), it splits the pane, its second half taking the tab; over the documents, nowhere. Outside the
     * work area it floats.
     */
    fun dropAt(point: Offset, geometry: DockGeometry<P>, band: Float, strip: Float, panel: P? = null): TabDrop {
        val area = geometry.workspace
        if (area.isEmpty || !point.isSpecified || !area.contains(point)) return TabDrop(null, 0, Rect.Zero, floats = point.isSpecified)
        if (panel?.document == true) {
            val middle = geometry.docks[Dock.CENTER] ?: area
            return TabDrop(Dock.CENTER, tabs.getValue(Dock.CENTER).size, middle)
        }
        val leftEnds = if (geometry.bottomUnderLeft && paneShown(Pane.BOTTOM)) geometry.docks[Dock.BOTTOM]?.takeIf { shownTabs(Dock.BOTTOM).isNotEmpty() } ?: geometry.docks[Dock.BOTTOM_RIGHT] else null
        val edges = listOf(
            Dock.LEFT to Rect(area.left, area.top, area.left + band, leftEnds?.top ?: area.bottom),
            Dock.RIGHT to Rect(area.right - band, area.top, area.right, area.bottom),
            Dock.BOTTOM to Rect(area.left, area.bottom - band, area.right, area.bottom),
        )
        val over = geometry.docks.entries.firstOrNull { (dock, zone) -> dock != Dock.CENTER && zone.contains(point) && shownTabs(dock).isNotEmpty() }?.toPair()
        // A column of tabs at the window's left edge takes a tab let go of on it, whatever band is there.
        val onColumn = over != null && geometry.columns[over.first]?.let { point.x < over.second.left + it } == true
        if (!onColumn) for ((dock, zone) in edges) if (!paneShown(dock.pane) && zone.contains(point)) return TabDrop(dock, 0, zone)
        val (dock, zone) = over ?: return TabDrop(null, 0, Rect.Zero)
        val column = geometry.columns[dock]
        val overTabs = if (column != null) onColumn else point.y < zone.top + strip
        // A pane not yet split splits where the pointer is on its far part.
        val second = Dock.of(dock.pane).firstOrNull { it.second }
        if (!dock.second && second != null && shownTabs(second).isEmpty()) {
            val far = if (dock.pane == Pane.BOTTOM) {
                Rect(zone.left + zone.width * (1 - SPLIT_ZONE), zone.top, zone.right, zone.bottom)
            } else {
                Rect(zone.left, zone.top + zone.height * (1 - SPLIT_ZONE), zone.right, zone.bottom)
            }
            if (far.contains(point) && !overTabs) return TabDrop(second, 0, far)
        }
        val panels = tabs.getValue(dock)
        fun before(tab: Rect) = if (column != null) tab.center.y < point.y else tab.center.x < point.x
        val index = if (overTabs) panels.count { tab -> geometry.tabs[tab]?.let(::before) == true } else panels.size
        return TabDrop(dock, index, zone)
    }

    /** Docks [panel], one in a window of its own, back where it was, in front there and its pane shown. */
    fun attach(panel: P) {
        if (panel in detached) place(panel)
        if (!detached.remove(panel)) return
        val dock = home[panel] ?: defaultDock(panel)
        val list = tabs.getValue(dock)
        // Back among its tabs where it was, as it left them.
        list.add(homeIndex.remove(panel)?.coerceIn(0, list.size) ?: list.size, panel)
        active[dock] = panel
        showPane(dock.pane, true)
    }

    private fun remove(panel: P) {
        if (panel in detached) place(panel)
        detached.remove(panel)
        for ((dock, list) in tabs) {
            if (!list.remove(panel)) continue
            if (active[dock] == panel) list.firstOrNull()?.let { active[dock] = it } ?: active.remove(dock)
        }
    }

    init {
        layDefaults()
    }

    /** Every panel back where it docks by default ([defaults]), at the default sizes, and the panes closed that start so ([closedPanes]). */
    open fun reset() = layDefaults()

    private fun layDefaults() {
        detached.clear()
        home.clear()
        homeIndex.clear()
        floatingAt.clear()
        places.clear()
        hidden.clear()
        hidden += closedPanes
        opened.clear()
        folded.clear()
        tabs.values.forEach { it.clear() }
        active.clear()
        for ((dock, panels) in defaults) {
            tabs.getValue(dock) += panels
            panels.firstOrNull()?.let { active[dock] = it }
        }
        dragged = null
    }

    /**
     * Lays the panels beside the documents out as [text] ([save]) has them, or by default where null: the docks, sizes,
     * splits, hidden panes and floating panels. The documents' own tabs in the middle, and those floating, stay as they are.
     */
    internal fun layBeside(text: String?) {
        val documents = tabs.getValue(Dock.CENTER).toList()
        val front = active[Dock.CENTER]
        val floating = detached.filter { it.document }.map { Triple(it, floatingAt[it], homeIndex[it]) }
        for ((panel) in floating) place(panel)
        val stood = places.filterKeys { it.document }
        if (text == null) layDefaults() else load(text)
        for (panel in documents + floating.map { it.first }) remove(panel)
        tabs.getValue(Dock.CENTER) += documents
        if (front != null && front in documents) active[Dock.CENTER] = front else active.remove(Dock.CENTER)
        for ((panel, at, index) in floating) {
            detached += panel
            home[panel] = Dock.CENTER
            if (index != null) homeIndex[panel] = index
            if (at != null) floatingAt[panel] = at
        }
        places += stood
    }

    /** The layout as text: its version, one line per dock, then the floating panels, the sizes, the splits and the floating panels' places. */
    fun save(): String = buildString {
        for (panel in detached) place(panel)
        append("layout ").append(VERSION).append('\n')
        for (dock in Dock.entries) {
            append("dock ").append(dock.name).append(' ').append(active[dock]?.name ?: "-")
            for (panel in tabs.getValue(dock)) append(' ').append(panel.name)
            append('\n')
        }
        append("detached")
        for (panel in detached) append(' ').append(panel.name).append(':').append(home[panel]?.name ?: defaultDock(panel).name)
        append('\n')
        append(dragged)
        // Only what the person chose: one closed from the start goes by [closedPanes] in the next run too.
        val hid = hidden - closedPanes
        if (hid.isNotEmpty()) append("hidden ").append(hid.joinToString(" ") { it.name }).append('\n')
        if (opened.isNotEmpty()) append("opened ").append(opened.joinToString(" ") { it.name }).append('\n')
        if (folded.isNotEmpty()) append("folded ").append(folded.joinToString(" ") { it.name }).append('\n')
        for ((panel, at) in places) {
            append("place ").append(panel.name)
            for (value in listOf(at.x, at.y, at.width, at.height)) append(' ').append(value)
            if (at.maximised) append(' ').append(MAXIMISED)
            append('\n')
        }
    }

    /**
     * Restores a layout [save] wrote; anything unreadable, or of another [VERSION], leaves the default, and every panel
     * ends up somewhere.
     */
    fun load(text: String) {
        layDefaults()
        val version = text.lines().firstNotNullOfOrNull { line -> line.trim().takeIf { it.startsWith("layout ") }?.removePrefix("layout ")?.toIntOrNull() }
        if (version != VERSION) return
        val placed = HashSet<P>()
        val docks = HashMap<Dock, Pair<P?, List<P>>>()
        val floating = ArrayList<Pair<P, Dock>>()
        var hiddenPanes: List<Pane> = emptyList()
        var openedPanes: List<Pane> = emptyList()
        var foldedDocks: List<Dock> = emptyList()
        val stood = HashMap<P, FloatingPlace>()
        for (line in text.lines()) {
            val words = line.trim().split(' ').filter { it.isNotEmpty() }
            when (words.firstOrNull()) {
                "dock" -> {
                    val dock = words.getOrNull(1)?.let { name -> Dock.entries.firstOrNull { it.name == name } } ?: continue
                    val panels = words.drop(3).mapNotNull(named).filter { it.document == (dock == Dock.CENTER) && placed.add(it) }
                    docks[dock] = named(words.getOrElse(2) { "-" }) to panels
                }
                "detached" -> for (word in words.drop(1)) {
                    val panel = named(word.substringBefore(':')) ?: continue
                    val dock = Dock.entries.firstOrNull { it.name == word.substringAfter(':') }?.takeIf { panel.document == (it == Dock.CENTER) } ?: defaultDock(panel)
                    if (placed.add(panel)) floating += panel to dock
                }
                "place" -> {
                    val panel = words.getOrNull(1)?.let(named) ?: continue
                    val at = words.drop(2).take(4).mapNotNull { it.toIntOrNull() }
                    if (at.size == 4 && at[2] > 0 && at[3] > 0) stood[panel] = FloatingPlace(at[0], at[1], at[2], at[3], words.getOrNull(6) == MAXIMISED)
                }
                "folded" -> foldedDocks = words.drop(1).mapNotNull { name -> Dock.entries.firstOrNull { it.name == name && it != Dock.CENTER } }
                "hidden" -> hiddenPanes = panesOf(words.drop(1))
                "opened" -> openedPanes = panesOf(words.drop(1))
            }
        }
        if (placed.isEmpty()) return
        places += stood
        tabs.values.forEach { it.clear() }
        active.clear()
        for ((dock, entry) in docks) {
            tabs.getValue(dock) += entry.second
            (entry.first?.takeIf { it in entry.second } ?: entry.second.firstOrNull())?.let { active[dock] = it }
        }
        for ((panel, dock) in floating) {
            detached += panel
            home[panel] = dock
        }
        // A panel missing from the saved layout (added since) goes to its default dock, right after its default
        // predecessor if that panel is there.
        for ((dock, panels) in defaults) for ((i, panel) in panels.withIndex()) {
            if (panel !in placed) {
                val list = tabs.getValue(dock)
                val after = panels.getOrNull(i - 1)?.let(list::indexOf) ?: -1
                list.add(if (after >= 0) after + 1 else list.size, panel)
                if (active[dock] == null) active[dock] = panel
            }
        }
        dragged = text
        opened += openedPanes - hiddenPanes.toSet()
        hidden -= opened
        hidden += hiddenPanes.distinct() - hidden
        folded += foldedDocks.distinct()
    }

    private fun panesOf(names: List<String>): List<Pane> = names.mapNotNull { name -> Pane.entries.firstOrNull { it.name == name && it != Pane.CENTER } }

    /** Where [panel] docks by default: as [defaults] say, else the middle for a document, the right for a panel. */
    fun defaultDock(panel: P): Dock = defaults.firstOrNull { panel in it.second }?.first ?: if (panel.document) Dock.CENTER else Dock.RIGHT

    companion object {
        val DEFAULT_LEFT = 320.dp
        val DEFAULT_RIGHT = 370.dp
        val DEFAULT_BOTTOM = 230.dp
        const val DEFAULT_SPLIT = 0.5f

        /** The right pane's upper part, the smaller. */
        const val DEFAULT_RIGHT_SPLIT = 0.36f

        /** How far a split may move: neither half less than this share of its pane. */
        val SPLITS = 0.12f..0.88f

        /** The share of a pane, its far part, that a tab dropped on splits it. */
        private const val SPLIT_ZONE = 0.35f

        /** Ends the line of saved sizes that holds only those the person dragged, `-` for the others. */
        private const val DRAGGED = "dragged"

        /** The sizes every layout began with before a program could choose them: these stay as they were, whatever the defaults become. */
        private val FIRST_SIZES = listOf(320f, 370f, 230f)

        /** The same for the splits. */
        private val FIRST_SPLITS = listOf(0.5f, 0.36f, 0.5f)

        /** What a saved place says of a window that was maximised. */
        private const val MAXIMISED = "maximised"

        /** The layout's version; a layout of another gives way to the default. */
        const val VERSION = 4
    }
}

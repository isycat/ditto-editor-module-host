package com.isycat.editormodule.host

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.extension.PanelSide
import toolkit.files.Preferences

/**
 * Where a panel drawn over the documents is, and how it shows: the edge it docks at ([PanelSide.LEFT] or
 * [PanelSide.RIGHT]), in the stack at that edge's top or, where [bottom], the one at its bottom; or [at] where it floats
 * over the documents instead, from their top left; whether it is folded to its title; and its width.
 */
data class OverPlace(val side: PanelSide, val collapsed: Boolean, val width: Dp, val at: DpOffset? = null, val bottom: Boolean = false) {
    init {
        require(side != PanelSide.BOTTOM) { "a panel over the documents docks at their left or right" }
    }

    /** As kept in the preferences: `left,open,272`, at the bottom `left:bottom,open,272`, floating `left,open,272,480,120`. */
    fun written(): String = listOfNotNull(
        side.name.lowercase() + if (bottom) ":$BOTTOM" else "",
        if (collapsed) COLLAPSED else OPEN,
        width.value.toInt(),
        at?.let { "${it.x.value.toInt()},${it.y.value.toInt()}" },
    ).joinToString(",")

    companion object {
        private const val COLLAPSED = "collapsed"
        private const val OPEN = "open"
        private const val BOTTOM = "bottom"

        /** How wide a panel can be made. */
        val WIDTHS = 200.dp..560.dp

        // Where a floating panel's place begins in what is kept.
        private const val FLOATS_FROM = 3

        /** A place as [written] writes it, or null for anything else. */
        fun read(text: String): OverPlace? {
            val parts = text.split(',')
            val (edge, stack) = parts.getOrNull(0).orEmpty().split(':').let { it.first() to it.getOrNull(1) }
            val side = listOf(PanelSide.LEFT, PanelSide.RIGHT).firstOrNull { it.name.lowercase() == edge }
            val collapsed = mapOf(COLLAPSED to true, OPEN to false)[parts.getOrNull(1)]
            val width = parts.getOrNull(2)?.toIntOrNull()?.dp?.takeIf { it in WIDTHS }
            val at = parts.drop(FLOATS_FROM).mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 }?.let { (x, y) -> DpOffset(x.dp, y.dp) }
            val whole = parts.size == FLOATS_FROM || (parts.size == FLOATS_FROM + 2 && at != null)
            val known = side != null && collapsed != null && width != null && (stack == null || stack == BOTTOM)
            return if (known && whole) OverPlace(side, collapsed, width, at, bottom = stack == BOTTOM) else null
        }
    }
}

/** A panel a program draws over its documents ([OverPanels]): [id] names it in what is kept, and [place] is where it starts. */
class OverPanel(val id: String, val title: () -> String, val icon: ImageVector, val place: OverPlace)

/** Where a panel carried over the documents would dock if let go now: the edge, the stack at its top or bottom, and how wide it is. */
data class OverDocking(val side: PanelSide, val bottom: Boolean, val width: Dp)

/**
 * The panels a program draws over its documents rather than beside them, the documents keeping their whole room as they
 * open, fold, float and move: where each is, kept in [read] and [write] as it changes, the order they stack in, and the
 * one being carried, which every panel's frame and the documents' layout read alike. The host lists them in its menu;
 * the document in front draws them, among what it keeps at its edges' ends.
 */
class OverPanels(
    val panels: List<OverPanel>,
    private val read: (String) -> String?,
    private val write: (String, String) -> Unit,
) {
    /** Kept in [store]; with none, as in tests, for the session. */
    constructor(panels: List<OverPanel>, store: Preferences?) : this(panels, { store?.read(it) }, { key, value -> store?.write(key, value) })

    // Read from the store once: what is drawn every frame never reads it.
    private val places = mutableStateMapOf<String, OverPlace>().apply {
        for (panel in panels) read(key(panel))?.let(OverPlace::read)?.let { put(panel.id, it) }
    }

    /** The panel [id] names, or null for none. */
    fun panel(id: String): OverPanel? = panels.firstOrNull { it.id == id }

    /** The panels in the order they stand in, top to bottom, where they dock together; kept as it changes. */
    var order: List<OverPanel> by mutableStateOf(
        read(ORDER)?.split(',')?.mapNotNull(::panel)?.distinct()?.let { it + (panels - it.toSet()) } ?: panels,
    )
        private set

    operator fun get(panel: OverPanel): OverPlace = places[panel.id] ?: panel.place

    operator fun set(panel: OverPanel, place: OverPlace) {
        places[panel.id] = place
        write(key(panel), place.written())
    }

    /** Puts [panel] just before [before] in the order, or last where that is null. */
    fun move(panel: OverPanel, before: OverPanel?) {
        val rest = order - panel
        val at = before?.let { rest.indexOf(it) }?.takeIf { it >= 0 } ?: rest.size
        order = rest.take(at) + panel + rest.drop(at)
        write(ORDER, order.joinToString(",") { it.id })
    }

    /** Opens [panel] where it is folded to its title, as a click on its title does. */
    fun unfold(panel: OverPanel) {
        this[panel].takeIf { it.collapsed }?.let { this[panel] = it.copy(collapsed = false) }
    }

    /** Folds [panel] to its title, or opens it, as a click on its title does. */
    fun fold(panel: OverPanel) {
        this[panel] = this[panel].let { it.copy(collapsed = !it.collapsed) }
    }

    /** Puts every panel back where it starts, in the order they were given, keeping nothing for any. */
    fun reset() {
        panels.forEach { panel ->
            places -= panel.id
            write(key(panel), "")
        }
        order = panels
        write(ORDER, "")
    }

    /**
     * Where they all stand, as compose-lib's `PanelPlaces` takes it for `saved`: for a program that goes over to the shared
     * panels, so that nobody's own layout is lost. An edge has one width there, that of its first panel. Those of a stack at an
     * edge's bottom stand at its foot there too; in a compose-lib that has no such stack yet, last at that edge.
     * Null where nothing was ever kept, and the program's own first places hold.
     */
    fun forPanelPlaces(): String? {
        if (read(ORDER).isNullOrEmpty() && panels.all { read(key(it)).isNullOrEmpty() }) return null
        val placed = order.sortedBy { this[it].bottom }.map { it to this[it] }
        val widths = listOf(PanelSide.LEFT, PanelSide.RIGHT).mapNotNull { side ->
            val first = placed.firstOrNull { (_, place) -> place.side == side && place.at == null } ?: return@mapNotNull null
            "width|${side.shared}|${first.second.width.value}"
        }
        return (placed.map { (panel, place) ->
            "${place.side.shared}|${place.at?.x?.value ?: ""}|${place.at?.y?.value ?: ""}|${place.collapsed}||${panel.id}|${panel.id}"
        } + placed.filter { (_, place) -> place.bottom }.map { (panel, _) -> "low|${panel.id}" } + widths).joinToString("\n")
    }

    /** What the shared panels call this edge. */
    private val PanelSide.shared: String get() = name.lowercase().replaceFirstChar(Char::uppercase)

    /** The panel being carried by its title, if one is. */
    var moving: OverPanel? by mutableStateOf(null)

    /** While a panel is carried near an edge, where it would dock if let go now. */
    var docking: OverDocking? by mutableStateOf(null)

    /** While a panel is carried to an edge with other panels, the height in the window it would go in among them. */
    var slot: Float? by mutableStateOf(null)

    /** Where each panel is drawn in the window, as it last stood still. */
    val bounds = mutableStateMapOf<OverPanel, Rect>()

    private fun key(panel: OverPanel) = "panel.${panel.id}"

    private companion object {
        const val ORDER = "panel.order"
    }
}

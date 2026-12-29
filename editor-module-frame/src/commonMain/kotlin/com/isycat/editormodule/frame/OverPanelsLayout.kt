package com.isycat.editormodule.frame

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.middleScroll
import com.isycat.editormodule.extension.PanelSide
import com.isycat.editormodule.host.OverPanel
import com.isycat.editormodule.host.OverPanels
import kotlin.math.roundToInt

/**
 * The panels docked over the documents at one [side] that [shows], sharing the height between them, [gap] apart: [top]
 * first, then the stack docked at the top, and packed against the bottom the stack docked there, then [bottom], where
 * there is one. A panel shorter than its share leaves the rest to the others, and none that asks for more has less than
 * its heading and three rows: where that doesn't fit either, the panels scroll as one.
 *
 * At the right, [bottom] is what stands in the view's corner, such as the button of its menu: once the panels ask for
 * more height than there is above it, it stands [gap] beside them instead, and they go down to the column's end. At the
 * left it is what the panels always end above, such as a status text. Each [panel] draws as one element.
 */
@Composable
fun OverPanelColumn(
    side: PanelSide,
    panels: OverPanels,
    gap: Dp,
    modifier: Modifier = Modifier,
    shows: (OverPanel) -> Boolean = { true },
    top: @Composable () -> Unit = {},
    bottom: (@Composable () -> Unit)? = null,
    panel: @Composable ColumnScope.(OverPanel) -> Unit,
) {
    val (low, high) = panels.order.filter { panels[it].side == side && panels[it].at == null && shows(it) }.partition { panels[it].bottom }
    val align = if (side == PanelSide.LEFT) Alignment.Start else Alignment.End
    val shares = remember { Shares() }
    Layout(
        {
            Column(horizontalAlignment = align) { top() }
            // On the panels alone, so what is under the rest of the column still hears the wheel and the middle button.
            val scrolls = if (shares.over > 0) Modifier.scrollable(shares.scroll, Orientation.Vertical) else Modifier
            (high + low).forEach {
                key(it.id) {
                    val middle = Modifier.middleScroll(shares, { shares.over > 0 }, vertical = true, horizontal = false) { by -> shares.scroll.scrollBy(-by.y) }
                    Column(scrolls.then(middle), horizontalAlignment = align) { panel(it) }
                }
            }
            Column(horizontalAlignment = align) { bottom?.invoke() }
        },
        modifier.fillMaxHeight().drawWithContent {
            // Cut off above and below only, so the panels keep their shadows; and not while one is carried out of here.
            if (shares.over == 0 || panels.moving != null) drawContent() else clipRect(-size.width, 0f, size.width * 2, size.height) { this@drawWithContent.drawContent() }
        },
    ) { measurables, constraints ->
        val between = gap.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val head = measurables.first().measure(loose)
        val foot = measurables.last().measure(loose)
        val shown = high + low
        // At the right the panels are measured for the whole height, whether or not the corner is theirs: what they ask
        // for decides that, and does not change with the answer.
        val under = if (side == PanelSide.LEFT) foot.height + between else 0
        val room = if (constraints.hasBoundedHeight) (constraints.maxHeight - head.height - under - between * shown.size).coerceAtLeast(0) else Constraints.Infinity
        val placed = shares.measure(shown.map { it.id }, measurables.subList(1, measurables.size - 1), loose, room, LEAST_HEIGHT.roundToPx())
        val taken = head.height + placed.sumOf { it.height + between }
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else taken + between + foot.height
        val beside = side == PanelSide.RIGHT && shown.isNotEmpty() && foot.height > 0 && taken + between + foot.height > height
        val lane = maxOf(head.width, placed.maxOfOrNull { it.width } ?: 0)
        val width = constraints.constrainWidth(if (beside) lane + between + foot.width else maxOf(lane, foot.width))
        shares.over = if (room == Constraints.Infinity) 0 else (placed.sumOf { it.height } - room).coerceAtLeast(0)
        layout(width, height) {
            fun place(what: Placeable, y: Int, z: Float = 0f) = what.place(if (side == PanelSide.LEFT) 0 else width - what.width, y, z)
            // One carried by its title is drawn over the others.
            fun over(at: Int) = if (panels.moving == shown[at]) 1f else 0f
            place(head, 0)
            var y = head.height + between
            // Panels that scroll leave no room between the two stacks.
            val scrolled = shares.over > 0
            if (scrolled) y -= shares.gone.coerceAtMost(shares.over.toFloat()).roundToInt()
            for (at in if (scrolled) shown.indices else high.indices) {
                place(placed[at], y, over(at))
                y += placed[at].height + between
            }
            y = height
            if (beside) foot.place((width - lane - between - foot.width).coerceAtLeast(0), height - foot.height) else {
                place(foot, height - foot.height)
                y -= foot.height + between
            }
            if (!scrolled) for (at in shown.indices.reversed().take(low.size)) {
                y -= placed[at].height
                place(placed[at], y, over(at))
                y -= between
            }
        }
    }
}

/**
 * Shares a height out, the same to each that asks for more than there is. What one asks for is known only once it is
 * measured, and it is measured once: so those that took least the last time go first, and what they leave goes to the rest.
 */
private class Shares {
    private var order: List<String> by mutableStateOf(emptyList())

    /** How much higher than their room the panels are at their least heights, and how far of that they are scrolled. */
    var over: Int by mutableIntStateOf(0)
    var gone: Float by mutableFloatStateOf(0f)
        private set

    val scroll = ScrollableState { by ->
        val from = gone.coerceAtMost(over.toFloat())
        gone = (from - by).coerceIn(0f, over.toFloat())
        from - gone
    }

    fun measure(ids: List<String>, measurables: List<Measurable>, constraints: Constraints, room: Int, least: Int): List<Placeable> {
        val turns = order.filter { it in ids } + ids.filter { it !in order }
        val measured = mutableMapOf<String, Placeable>()
        var left = room
        turns.forEachIndexed { turn, id ->
            val most = if (room == Constraints.Infinity) room else (left / (turns.size - turn)).coerceAtLeast(least)
            val placeable = measurables[ids.indexOf(id)].measure(constraints.copy(maxHeight = most))
            measured[id] = placeable
            if (room != Constraints.Infinity) left = (left - placeable.height).coerceAtLeast(0)
        }
        val next = turns.sortedBy { measured.getValue(it).height }
        // Measures once more where it changes.
        if (next != order) order = next
        return ids.map { measured.getValue(it) }
    }
}

/** A panel's heading and three rows. */
private val LEAST_HEIGHT = 132.dp

/** How the place a carried panel would dock at shows: its [fill] and [edge] colours, its [shape] and its [line]'s thickness. */
class DockPreview(val fill: Color, val edge: Color, val line: Color, val shape: Shape, val lineWidth: Dp = 3.dp)

/**
 * The panels that float over the documents, each where it was let go, kept within [width] by [height] of room and
 * [gap] clear of its edges; and, while a panel is carried near an edge, where it would dock there, as [preview] shows
 * it: only where docked panels go, clear of what is [anchored] at that edge's top and bottom. [origin] is where the
 * room's top is in the window, as the carried panel's slot is given.
 */
@Composable
fun OverPanelsFloating(
    panels: OverPanels,
    width: Dp,
    height: Dp,
    gap: Dp,
    header: Dp,
    origin: () -> Float,
    preview: DockPreview,
    anchored: (side: PanelSide, top: Boolean) -> Dp,
    shows: (OverPanel) -> Boolean = { true },
    panel: @Composable ColumnScope.(OverPanel) -> Unit,
) {
    panels.docking?.let { (side, bottom, wide) ->
        // The half of the edge whose stack it would join.
        Column(Modifier.fillMaxHeight().width(width).padding(gap)) {
            if (bottom) Spacer(Modifier.weight(1f))
            Box(
                Modifier.align(if (side == PanelSide.LEFT) Alignment.Start else Alignment.End)
                    .padding(top = if (bottom) gap / 2 else anchored(side, true), bottom = if (bottom) anchored(side, false) else gap / 2)
                    .width(wide).weight(1f)
                    .testTag(DOCK_PLACE)
                    .background(preview.fill, preview.shape)
                    .border(1.dp, preview.edge, preview.shape),
            )
            if (!bottom) Spacer(Modifier.weight(1f))
        }
        // Among the panels there, the gap it would go in.
        panels.slot?.let { slot ->
            Canvas(Modifier.fillMaxHeight().width(width)) {
                val (inset, across) = gap.toPx() to wide.toPx()
                val left = if (side == PanelSide.LEFT) inset else size.width - inset - across
                val y = slot - origin()
                drawLine(preview.line, Offset(left, y), Offset(left + across, y), preview.lineWidth.toPx(), StrokeCap.Round)
            }
        }
    }
    panels.panels.filter(shows).forEach { floating ->
        val place = panels[floating]
        val at = place.at ?: return@forEach
        val x = at.x.coerceIn(0.dp, (width - place.width).coerceAtLeast(0.dp))
        val y = at.y.coerceIn(0.dp, (height - gap).coerceAtLeast(0.dp))
        Column(Modifier.offset(x, y).heightIn(max = (height - y - gap).coerceAtLeast(header))) { panel(floating) }
    }
}

/** Marks where a carried panel would dock if let go now. */
const val DOCK_PLACE = "dock-place"

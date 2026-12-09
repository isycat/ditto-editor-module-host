package com.isycat.editormodule.frame

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.extension.PanelSide
import com.isycat.editormodule.host.OverPanel
import com.isycat.editormodule.host.OverPanels

/**
 * The panels docked over the documents at one [side] that [shows], sharing the height between them, [gap] apart: [top]
 * first, then the stack docked at the top, and packed against the bottom the stack docked there, then [bottom], where
 * there is one. Each panel draws as one element ([panel]), so the arrangement knows where the bottom's begin.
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
    val arrangement = remember(high.size, gap) { TopAndBottom(1 + high.size, gap) }
    Column(modifier.fillMaxHeight(), horizontalAlignment = align, verticalArrangement = arrangement) {
        Column(horizontalAlignment = align) { top() }
        high.forEach { panel(it) }
        low.forEach { panel(it) }
        Column(horizontalAlignment = align) { bottom?.invoke() }
    }
}

/** Spaced by [spacing], the first [upper] from the top and the rest packed against the bottom. */
private class TopAndBottom(private val upper: Int, override val spacing: Dp) : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        val gap = spacing.roundToPx()
        var y = 0
        sizes.indices.take(upper).forEach { index ->
            outPositions[index] = y
            y += sizes[index] + gap
        }
        y = totalSize
        sizes.indices.drop(upper).reversed().forEach { index ->
            y -= sizes[index]
            outPositions[index] = y
            y -= gap
        }
    }
}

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

package com.isycat.editormodule.ui

import toolkit.ui.popupShadow
import toolkit.ui.EditorPopup
import toolkit.ui.Icon
import toolkit.ui.Label
import toolkit.ui.Shape
import toolkit.ui.Theme
import toolkit.ui.windowDensity
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.awt.LocalAwtWindow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import com.isycat.editormodule.Dragged
import com.isycat.editormodule.EditorDropTarget
import java.awt.Point

/** What is dragged across the editor the composition shows in, and where it may drop; null outside an editor. */
val LocalDragAndDrop = staticCompositionLocalOf<com.isycat.editormodule.DragAndDrop?> { null }

/**
 * Makes this element a place to drop what is dragged across the editor, while it is on
 * screen: [accepts] says which, [describe] what dropping one does, and [onDrop] takes one with where it was let go, as
 * a share of the element's width and height from its top left. While a drag would drop on it, it shows so, edged in
 * the accent colour; of targets one inside another, the innermost takes it.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun Modifier.dropTarget(accepts: (Dragged) -> Boolean, describe: ((Dragged) -> String?)? = null, onDrop: (Dragged, Offset) -> Unit): Modifier {
    val session = LocalDragAndDrop.current ?: return this
    val window = LocalAwtWindow.current ?: return this
    val density = windowDensity().density
    val accept = rememberUpdatedState(accepts)
    val drop = rememberUpdatedState(onDrop)
    val says = rememberUpdatedState(describe)
    val target = remember {
        object : EditorDropTarget {
            /**
             * Where it shows, clipped by what holds it, in its root's pixels, and that root: kept as it is laid out,
             * asking nothing of the window, whose place on the screen Windows answers through its own thread; the
             * pointer is brought into the root only while something is dragged.
             */
            var bounds = Rect.Zero
            var root: LayoutCoordinates? = null

            /** Screen [point] in its root's pixels, or null while it is not laid out on a showing window. */
            fun local(point: Point): Offset? {
                val root = root?.takeIf { it.isAttached } ?: return null
                if (!window.isShowing || bounds.isEmpty) return null
                // The pointer is in screen units; Compose lays out in pixels.
                return root.screenToLocal(Offset(point.x * density, point.y * density))
            }

            override fun contains(point: Point): Boolean = local(point)?.let(bounds::contains) == true

            override fun accepts(what: Dragged) = accept.value(what)

            override fun drop(what: Dragged, point: Point) {
                val at = local(point) ?: return
                drop.value(what, Offset((at.x - bounds.left) / bounds.width, (at.y - bounds.top) / bounds.height))
            }

            override fun describe(what: Dragged): String? = says.value?.invoke(what)
        }
    }
    DisposableEffect(session, target) {
        session.dropTargets += target
        onDispose { session.dropTargets -= target }
    }
    // Only the target the drop would reach lights, so the innermost of nested ones, as a row in a panel.
    val over by remember(session, target) { derivedStateOf { session.dropTargetUnderDrag === target } }
    val edge = Theme.colors.accent
    val placed = onGloballyPositioned {
        target.bounds = it.boundsInRoot()
        target.root = it.findRootCoordinates()
    }
    if (!over) return placed
    // An edge alone, apart from a selection's fill, so "will take it" never reads as "is selected".
    return placed.drawWithContent {
        drawContent()
        val width = 2.dp.toPx()
        drawRect(edge, topLeft = androidx.compose.ui.geometry.Offset(width / 2, width / 2), size = androidx.compose.ui.geometry.Size(size.width - width, size.height - width), style = Stroke(width))
    }
}

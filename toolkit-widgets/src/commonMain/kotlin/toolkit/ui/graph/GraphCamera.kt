@file:Suppress("DEPRECATION")

package toolkit.ui.graph

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import kotlin.math.min

/**
 * A canvas's view of its graph, as every node editor's: where the graph's origin is on the screen ([pan], pixels) and
 * how near it is ([zoom], 1 at 100%), canvas units being dp at 100%. The wheel zooms about the pointer
 * ([zoomAbout]); the middle or right button dragged pans ([panCamera]); F frames ([frame]).
 */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
@Stable
class GraphCamera(private val least: Float = MIN_ZOOM, private val most: Float = MAX_ZOOM) {
    var pan by mutableStateOf(Offset(40f, 40f))
    var zoom by mutableStateOf(1f)

    fun toCanvas(screen: Offset, density: Float): Offset = (screen - pan) / (zoom * density)

    fun toScreen(canvas: Offset, density: Float): Offset = canvas * (zoom * density) + pan

    /** Zooms by [factor] about [screen], the point under it staying put. */
    fun zoomAbout(screen: Offset, factor: Float, density: Float) {
        val before = toCanvas(screen, density)
        zoom = (zoom * factor).coerceIn(least, most)
        pan = screen - before * (zoom * density)
    }

    /** Fits [bounds] (canvas units) into a view [size] pixels big, no nearer than 100%. */
    fun frame(bounds: Rect?, size: Size, density: Float) {
        if (bounds == null || size.width <= 0f) return
        val margin = 48f
        zoom = min(1f, min((size.width / density - margin * 2) / bounds.width, (size.height / density - margin * 2) / bounds.height)).coerceIn(least, most)
        pan = Offset(size.width / 2, size.height / 2) - bounds.center * (zoom * density)
    }

    companion object {
        const val MIN_ZOOM = 0.15f
        const val MAX_ZOOM = 2.5f

        /** How far a mouse moves, dp, before a right press is a drag that pans rather than a click that opens a menu. */
        const val MOUSE_SLOP = 3f
    }
}

/**
 * Pans [camera] as pointer [id] drags, from the first move, or once it has gone further than [slop] pixels; whether it
 * panned at all before the pointer was let go.
 */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
suspend fun AwaitPointerEventScope.panCamera(camera: GraphCamera, id: PointerId, slop: Float): Boolean {
    var moved = slop == 0f
    var travelled = Offset.Zero
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val change = event.changes.firstOrNull { it.id == id } ?: return moved
        if (!change.pressed) {
            change.consume()
            return moved
        }
        val by = change.position - change.previousPosition
        travelled += by
        if (!moved && travelled.getDistance() > slop) {
            moved = true
            camera.pan += travelled
        } else if (moved) {
            camera.pan += by
        }
        change.consume()
    }
}

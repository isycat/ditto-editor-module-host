@file:Suppress("DEPRECATION")

package toolkit.ui.graph

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import toolkit.ui.Icon
import toolkit.ui.Label
import toolkit.ui.Theme
import kotlin.math.abs
import kotlin.math.max

/**
 * What every node graph's canvas is made of, the sound graph's and the material graph's alike, so the two look and
 * behave as one: a card's measures, its frame and its header; the grid behind the cards; a wire's curve; how wires
 * light up round what is picked; and the layer that pans and zooms them. Each graph keeps only what is its own: what
 * its rows hold and what flows along its wires.
 */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
object GraphCards {
    /** A card's width, its header's height and the height of a row holding a field, in the canvas's units (dp at 100%). */
    const val WIDTH = 236f
    const val HEADER = 30f
    const val ROW = 32f

    /** A row holding only a socket and its name, as an output's: shorter, having no field to fit. */
    const val SOCKET_ROW = 22f

    /** Where a row's field starts, after its name. */
    const val FIELD_START = 100f

    /** The grid's lines: a thin one each [MINOR] units, a stronger one each [MAJOR]. Ctrl snaps to the thin ones. */
    const val MINOR = 20f
    const val MAJOR = 100f

    /** How far a wire leaves its ends level before it bends, at least. */
    const val BEND = 40f

    /** How faint a wire is drawn that does not touch what is picked, while something is: its picked ones stand out. */
    const val UNLIT_ALPHA = 0.22f

    val Shape = RoundedCornerShape(6.dp)
    val HeaderShape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)

    /** How far a wire from [from] to [to] leaves each end level before it bends. */
    fun bend(from: Offset, to: Offset): Float = max(BEND, abs(to.x - from.x) / 2)

    /** The point [t] of the way along the wire from [from] to [to], as it is drawn: a cubic leaving and entering level. */
    fun wirePoint(from: Offset, to: Offset, t: Float): Offset {
        val b = bend(from, to)
        val u = 1 - t
        val p0 = u * u * u
        val p1 = 3 * u * u * t
        val p2 = 3 * u * t * t
        val p3 = t * t * t
        return Offset(
            p0 * from.x + p1 * (from.x + b) + p2 * (to.x - b) + p3 * to.x,
            p0 * from.y + p1 * from.y + p2 * to.y + p3 * to.y,
        )
    }

    /**
     * How a wire from node [from] to node [to] is drawn while [picked] are picked: lit where it touches one of them,
     * unlit where something is picked and it touches none, as a picked node's wires are isolated in Unreal's and
     * Blender's node editors; plain where nothing is.
     */
    fun <T> light(from: T, to: T, picked: Collection<T>): WireLight = when {
        picked.isEmpty() -> WireLight.PLAIN
        from in picked || to in picked -> WireLight.LIT
        else -> WireLight.UNLIT
    }
}

/** How a wire is drawn round what is picked: see [GraphCards.light]. */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
enum class WireLight(val alpha: Float, val width: Float) {
    PLAIN(0.8f, 1f), LIT(1f, 1.5f), UNLIT(GraphCards.UNLIT_ALPHA, 1f)
}

/**
 * A wire from [from] to [to], in the pixels drawn in: level as it leaves and as it arrives. [scale] is how many pixels
 * a canvas unit is, so a wire bends as far whatever the zoom; dashed where it is held and may not be let go there.
 */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
fun DrawScope.graphWire(from: Offset, to: Offset, colour: Color, width: Float, scale: Float, dashed: Boolean = false) {
    val bend = GraphCards.bend(from / scale, to / scale) * scale
    val path = Path().apply {
        moveTo(from.x, from.y)
        cubicTo(from.x + bend, from.y, to.x - bend, to.y, to.x, to.y)
    }
    drawPath(path, colour, style = Stroke(width, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6f * scale, 5f * scale)) else null))
}

/** A node's card: its frame, ringed in the focus colour where [picked], in the warning colour where it has a [problem]. */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
@Composable
fun GraphCard(picked: Boolean, problem: Boolean, modifier: Modifier = Modifier, ring: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = Theme.colors
    Column(
        modifier.width(GraphCards.WIDTH.dp).background(colors.panelRaised, GraphCards.Shape)
            .border(if (picked || ring != null) 2.dp else 1.dp, ring ?: if (picked) colors.focus else if (problem) colors.warning else colors.border, GraphCards.Shape),
        content = content,
    )
}

/**
 * A card's header: its kind's [icon] in [tint], the colour of what it makes; its [title]; and, dimmer at its right, its
 * [kind]. [trailing] holds what acts on the node from its header, as a bypass switch.
 */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
@Composable
fun GraphCardHeader(icon: ImageVector, tint: Color, title: String, kind: String?, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) =
    GraphCardHeader(icon, tint, modifier) {
        Label(title, Modifier.weight(1f), style = Theme.type.label)
        if (kind != null) Label(kind, color = Theme.colors.textMuted, style = Theme.type.small)
        trailing()
    }

/** A card's header with its own [content] after its kind's [icon], as a name being typed over. */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
@Composable
fun GraphCardHeader(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().height(GraphCards.HEADER.dp).background(Theme.colors.header, GraphCards.HeaderShape).padding(start = 9.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, size = 15.dp, tint = tint)
        Spacer(Modifier.width(7.dp))
        content()
    }
}

/**
 * The grid behind a canvas's cards: a thin line each [GraphCards.MINOR] units and a stronger one each
 * [GraphCards.MAJOR], so distances read at a glance. Its lines are two paths, made again only as the zoom or the
 * view's size changes, and slid under the pan by its layer, so a pan moves it without drawing it again. Zoomed out
 * until the thin lines crowd together, they fade away and the strong ones stay.
 */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
@Composable
fun GraphGrid(pan: () -> Offset, scale: () -> Float, modifier: Modifier = Modifier) {
    val colors = Theme.colors
    val minorColour = colors.border.copy(alpha = 0.3f)
    val majorColour = colors.border.copy(alpha = 0.85f)
    Box(
        modifier.fillMaxSize().graphicsLayer {
            val major = GraphCards.MAJOR * scale()
            translationX = pan().x % major
            translationY = pan().y % major
        }.drawWithCache {
            val s = scale()
            val minor = GraphCards.MINOR * s
            val major = GraphCards.MAJOR * s
            fun lines(step: Float, every: Int, skip: Boolean) = Path().apply {
                var i = -every
                var x = -major
                while (x <= size.width + major) {
                    if (!skip || i % every != 0) { moveTo(x, -major); lineTo(x, size.height + major) }
                    x += step; i++
                }
                i = -every
                var y = -major
                while (y <= size.height + major) {
                    if (!skip || i % every != 0) { moveTo(-major, y); lineTo(size.width + major, y) }
                    y += step; i++
                }
            }
            val each = (GraphCards.MAJOR / GraphCards.MINOR).toInt()
            // The thin lines fade out as they come nearer than 12 pixels apart, and are gone at 6.
            val fade = ((minor - 6f) / 6f).coerceIn(0f, 1f)
            val thin = if (fade > 0f) lines(minor, each, skip = true) else null
            val strong = if (major >= 8f) lines(major, 1, skip = false) else null
            onDrawBehind {
                thin?.let { drawPath(it, minorColour.copy(alpha = minorColour.alpha * fade), style = Stroke(1f)) }
                strong?.let { drawPath(it, majorColour, style = Stroke(1f)) }
            }
        },
    )
}

/**
 * A canvas's layer: its content laid out at 100% from the canvas's origin, each as large as it asks, and the whole
 * moved by [pan] (pixels) and scaled by [zoom] as it is drawn, so panning and zooming lay out nothing again.
 */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
@Composable
fun GraphLayer(pan: () -> Offset, zoom: () -> Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(
        content,
        modifier.graphicsLayer {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = zoom()
            scaleY = zoom()
            translationX = pan().x
            translationY = pan().y
        },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints()) }
        layout(constraints.maxWidth, constraints.maxHeight) { placeables.forEach { it.place(0, 0) } }
    }
}

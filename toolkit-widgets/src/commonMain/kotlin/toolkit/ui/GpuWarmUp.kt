package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntSize

/**
 * Drawings made once, off screen, so that the GPU has built its programs for them before the interface needs them. The
 * GPU builds a program for each way of drawing a shape the first time it is drawn, which can hold that frame for a
 * tenth of a second on a phone: a canvas's first zoom, for instance, draws shapes at sizes and cut by edges the opened
 * view never draws. A view names such drawings with [WarmUp]; the host that draws the window draws each once, on an
 * offscreen surface of its own GPU context, before the window's next frame, and never again in that process.
 *
 * A drawing is made in parts, and the host sends each part to the GPU alone, as a frame would: the GPU picks its way of
 * drawing a shape by what else is sent with it (a link alone in a frame is drawn by another program than one among
 * many), so one part holds what one frame could draw, not every sample at once.
 *
 * A host that has no such surface provides none ([LocalGpuWarmUp] null), and the drawings are not made.
 */
@Stable
class GpuWarmUp {
    /** A drawing on a surface of [size] pixels, named [key], in [parts] each sent alone: one drawing a key in a process. */
    class Drawing(val key: String, val size: IntSize, val parts: List<DrawScope.() -> Unit>)

    private val asked = HashSet<String>()
    private val waiting = ArrayList<Drawing>()

    /** Asks for [drawing] to be made, unless a drawing of its key was asked for already. */
    fun ask(drawing: Drawing) {
        if (asked.add(drawing.key)) waiting += drawing
    }

    /** The drawings asked for and not yet made; the host makes each and does not see them again. */
    fun take(): List<Drawing> {
        if (waiting.isEmpty()) return emptyList()
        return waiting.toList().also { waiting.clear() }
    }
}

/** The window's host's warm-up, where it can make one. */
val LocalGpuWarmUp = staticCompositionLocalOf<GpuWarmUp?> { null }

/** Asks the host for [parts], each sent alone, on an offscreen surface of [size] pixels, once a process ([GpuWarmUp]). */
@Composable
fun WarmUp(key: String, size: IntSize, parts: () -> List<DrawScope.() -> Unit>) {
    val warmUp = LocalGpuWarmUp.current ?: return
    DisposableEffect(warmUp, key) {
        warmUp.ask(GpuWarmUp.Drawing(key, size, parts()))
        onDispose { }
    }
}

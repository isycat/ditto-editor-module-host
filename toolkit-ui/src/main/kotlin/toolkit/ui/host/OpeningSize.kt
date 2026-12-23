package toolkit.ui.host

import androidx.compose.ui.unit.IntSize
import toolkit.ui.CustomTitleBar
import toolkit.ui.WindowFrames
import java.awt.Frame
import kotlin.math.roundToInt

/**
 * The size, in device pixels, [canvas] will have once [window], made and not yet shown, opens: the size it has where the
 * window opens as it stands; where it opens [maximised], what its screen leaves free for windows, less the window's own
 * frame. AWT gives a component whole logical pixels, so the size is one of those in device pixels. Where the system
 * then gives the window another, its content is laid out again. On AWT's event thread.
 */
internal fun openingSize(window: java.awt.Window, canvas: java.awt.Canvas, maximised: Boolean): IntSize {
    val scale = canvas.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
    fun device(width: Int, height: Int) = IntSize((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
    // Where nothing maximises windows (X11 without a window manager), it opens as it stands.
    if (!maximised || !window.toolkit.isFrameStateSupported(Frame.MAXIMIZED_BOTH)) {
        window.validate()
        return device(canvas.width, canvas.height)
    }
    val edges = window.insets
    WindowFrames.workArea(window)?.let { work ->
        // Maximised, a window's sides and bottom lie past the screen's edges; its caption, where it keeps it, does not.
        val caption = if (CustomTitleBar.has(window)) 0 else edges.top - edges.bottom
        return device((work.width / scale).roundToInt(), (work.height / scale).roundToInt() - caption)
    }
    val screen = window.graphicsConfiguration
    val taken = window.toolkit.getScreenInsets(screen)
    return device(
        screen.bounds.width - taken.left - taken.right - edges.left - edges.right,
        screen.bounds.height - taken.top - taken.bottom - edges.top - edges.bottom,
    )
}

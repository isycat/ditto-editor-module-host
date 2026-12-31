package toolkit.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import kotlin.math.ln

/**
 * How far a mouse wheel or trackpad turned in a scroll event, in a wheel's notches, as a desktop counts them: one notch
 * of a stepping wheel is 1, down and to the right positive, a trackpad's glide a fraction of one per event. What reads
 * a scroll itself (zooming a view, panning a graph) reads it here rather than from `scrollDelta`, which is notches on a
 * desktop but on a page the browser's own deltas: a hundred pixels a notch, or three lines.
 */
expect fun PointerEvent.wheelNotches(): Offset

/**
 * Lines of text [notches] of this wheel event scroll a view that scrolls by its lines (a code editor), as the system
 * the person set it on has it: its lines a notch (Windows' mouse setting), or a [page] of lines where the system turns
 * a notch into one. Three lines a notch where the event came from no window (a test's).
 */
expect fun PointerEvent.wheelLines(notches: Float, page: Float): Float

/** A browser's wheel deltas as notches ([wheelNotches]), for each axis on its own. */
object WheelDeltas {
    /** `WheelEvent.DOM_DELTA_PIXEL`, `DOM_DELTA_LINE` and `DOM_DELTA_PAGE`. */
    const val PIXEL = 0
    const val LINE = 1
    const val PAGE = 2

    /** Lines a notch scrolls, as browsers count them in line mode (Firefox's): three. */
    const val LINES_PER_NOTCH = 3.0

    /**
     * The legacy `wheelDelta` of a notch, which Chromium and WebKit report beside the pixel delta, whatever pixels the
     * system makes a notch: 120, Windows' WHEEL_DELTA, opposite in sign to the delta.
     */
    const val LEGACY_PER_NOTCH = 120.0

    /** Pixels a notch scrolls where a browser gives no legacy delta: Chromium's on Windows and Linux. */
    const val PIXELS_PER_NOTCH = 100.0

    /**
     * Notches for [delta] in [mode], with [legacy] the event's `wheelDelta` on the same axis, 0 where the browser gives
     * none. A page in page mode counts as a notch.
     */
    fun notches(mode: Int, delta: Double, legacy: Double): Double = when (mode) {
        LINE -> delta / LINES_PER_NOTCH
        PAGE -> delta
        else -> if (legacy != 0.0 && delta != 0.0 && legacy * delta < 0.0) -legacy / LEGACY_PER_NOTCH else delta / PIXELS_PER_NOTCH
    }

    /**
     * The notches that zoom a view [zoom] times larger, as a touchpad's pinch does, where a notch zooms it by about an
     * eighth ([ZOOM_PER_NOTCH]) as every ditto app's view does. Never by the pinch's legacy `wheelDelta`: Chromium gives
     * each of its events, however small, a whole notch's.
     */
    internal fun ofPinch(zoom: Float): Float = ln(1f / zoom) / ZOOM_PER_NOTCH

    /** The natural logarithm of how much further away a notch takes a view. */
    private const val ZOOM_PER_NOTCH = 0.12f
}

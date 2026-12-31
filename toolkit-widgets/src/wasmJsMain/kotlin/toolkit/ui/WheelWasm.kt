@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package toolkit.ui

import androidx.compose.ui.dom.domEventOrNull
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import com.isycat.compose.ditto.touchpadZoom
import org.w3c.dom.events.WheelEvent

/**
 * The browser's wheel event's deltas as notches ([WheelDeltas]): each axis by its mode, by its legacy `wheelDelta` where
 * Chromium or WebKit gives one. With Shift held and no sideways delta the turn is sideways, as Compose turns it.
 * A touchpad's pinch is as many notches as zoom a view as far as the fingers went ([WheelDeltas.ofPinch]).
 */
actual fun PointerEvent.wheelNotches(): Offset {
    val pinched = touchpadZoom()
    if (pinched != 1f) return Offset(0f, WheelDeltas.ofPinch(pinched))
    val wheel = domEventOrNull as? WheelEvent ?: run {
        var sum = Offset.Zero
        for (change in changes) sum += change.scrollDelta
        return sum
    }
    var x = wheel.deltaX
    var y = wheel.deltaY
    var legacyX = legacyDeltaX(wheel)
    var legacyY = legacyDeltaY(wheel)
    if (wheel.shiftKey && x == 0.0) {
        x = y
        y = 0.0
        legacyX = legacyY
        legacyY = 0.0
    }
    val mode = wheel.deltaMode
    return Offset(WheelDeltas.notches(mode, x, legacyX).toFloat(), WheelDeltas.notches(mode, y, legacyY).toFloat())
}

private fun legacyDeltaX(event: WheelEvent): Double = js("(typeof event.wheelDeltaX === 'number') ? event.wheelDeltaX : 0")

private fun legacyDeltaY(event: WheelEvent): Double = js("(typeof event.wheelDeltaY === 'number') ? event.wheelDeltaY : 0")

// A page's wheel events say no lines a notch of their own: three, as browsers count them in line mode.
actual fun PointerEvent.wheelLines(notches: Float, page: Float): Float = notches * WheelDeltas.LINES_PER_NOTCH.toFloat()

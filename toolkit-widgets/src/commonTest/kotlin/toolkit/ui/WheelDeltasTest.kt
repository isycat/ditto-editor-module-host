package toolkit.ui

import kotlin.test.Test
import kotlin.test.assertEquals

/** A browser's wheel deltas, as each browser reports a notch and a trackpad's glide, counted as a desktop's notches. */
class WheelDeltasTest {
    @Test
    fun aNotchIsOneWhateverPixelsTheSystemMakesIt() {
        // Chromium on Windows and Linux: 100 pixels, legacy 120.
        assertEquals(1.0, WheelDeltas.notches(WheelDeltas.PIXEL, 100.0, -120.0))
        assertEquals(-1.0, WheelDeltas.notches(WheelDeltas.PIXEL, -100.0, 120.0))
        // A system scrolling more a notch (a Windows setting, a scaled screen): still one notch by its legacy delta.
        assertEquals(1.0, WheelDeltas.notches(WheelDeltas.PIXEL, 150.0, -120.0))
        // No legacy delta (Firefox in pixel mode): Chromium's pixels a notch.
        assertEquals(1.0, WheelDeltas.notches(WheelDeltas.PIXEL, 100.0, 0.0))
    }

    @Test
    fun linesAreThreeANotchAndAPageIsOne() {
        assertEquals(1.0, WheelDeltas.notches(WheelDeltas.LINE, 3.0, 0.0))
        assertEquals(-2.0, WheelDeltas.notches(WheelDeltas.LINE, -6.0, 0.0))
        assertEquals(1.0, WheelDeltas.notches(WheelDeltas.PAGE, 1.0, 0.0))
    }

    @Test
    fun aTrackpadsGlideIsAFractionOfANotchEachEvent() {
        // Chromium's trackpad: fractional pixels, the legacy delta in proportion.
        assertEquals(0.035, WheelDeltas.notches(WheelDeltas.PIXEL, 3.5, -4.2), 1e-9)
        assertEquals(0.025, WheelDeltas.notches(WheelDeltas.PIXEL, 2.5, 0.0), 1e-9)
        // A legacy delta of the wrong sign (an event a page made itself) is not a wheel's: pixels count.
        assertEquals(0.5, WheelDeltas.notches(WheelDeltas.PIXEL, 50.0, 60.0))
    }

    @Test
    fun aPinchIsTheNotchesThatZoomAsFarAsTheFingersWent() {
        assertEquals(0f, WheelDeltas.ofPinch(1f))
        assertEquals(2f, kotlin.math.exp(-0.12f * WheelDeltas.ofPinch(2f)), 1e-4f)
        // However many events a pinch comes in, it zooms as far.
        assertEquals(WheelDeltas.ofPinch(2f), WheelDeltas.ofPinch(1.25f) + WheelDeltas.ofPinch(1.6f), 1e-4f)
    }
}

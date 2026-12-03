package toolkit.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A window's rounded corners on X11 are cut from outlines in whole pixels, as its frame is rounded (WindowFrames.round). */
class WindowOutlinesTest {
    @Test
    fun aRoundedRectanglesOutlineIsOneWholePixelPolygonOverItAlone() {
        val rounded = outlinesOf(java.awt.geom.RoundRectangle2D.Double(2.0, 2.0, 200.0, 86.0, 8.0, 8.0))
        assertEquals(1, rounded.size, "a rounded window is one outline")
        val xs = rounded.single().filterIndexed { i, _ -> i % 2 == 0 }
        val ys = rounded.single().filterIndexed { i, _ -> i % 2 == 1 }
        assertEquals(2 to 202, xs.min() to xs.max(), "across the window alone")
        assertEquals(2 to 88, ys.min() to ys.max(), "down the window alone")
        assertTrue(rounded.single().size / 2 > 8, "its corners round, in more than four corners' points")
    }

    @Test
    fun aShapeWithAHoleIsItsEdgeAndTheHole() {
        val frame = java.awt.geom.Area(java.awt.geom.Rectangle2D.Double(2.0, 2.0, 300.0, 200.0)).apply {
            subtract(java.awt.geom.Area(java.awt.geom.Rectangle2D.Double(5.0, 5.0, 294.0, 194.0)))
        }
        assertEquals(2, outlinesOf(frame).size)
    }
}

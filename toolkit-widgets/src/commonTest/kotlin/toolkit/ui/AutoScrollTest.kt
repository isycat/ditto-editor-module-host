package toolkit.ui

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoScrollTest {
    private val density = 2f
    private fun dp(value: Float) = value * density

    @Test
    fun nothingScrollsWithinTheStillCircle() {
        val scroll = AutoScroll(density).apply { start(Offset(100f, 100f), held = true) }
        scroll.move(Offset(100f + dp(AutoScroll.STILL_DP), 100f - dp(AutoScroll.STILL_DP)))
        assertEquals(Offset.Zero, scroll.notches(1f))
    }

    @Test
    fun scrollsTowardsThePointerFasterFurtherAway() {
        val scroll = AutoScroll(density).apply { start(Offset(100f, 100f), held = true) }
        scroll.move(Offset(100f, 100f + dp(AutoScroll.STILL_DP + AutoScroll.SPEED_DP)))
        val near = scroll.notches(0.5f)
        assertEquals(0f, near.x)
        assertEquals(AutoScroll.NOTCHES_A_SECOND / 2, near.y, 1e-4f)
        scroll.move(Offset(100f, 100f + dp(AutoScroll.STILL_DP + 2 * AutoScroll.SPEED_DP)))
        assertTrue(scroll.notches(0.5f).y > 2 * near.y, "faster than the distance grows")
        scroll.move(Offset(100f - dp(AutoScroll.STILL_DP + AutoScroll.SPEED_DP), 100f))
        assertEquals(Offset(-AutoScroll.NOTCHES_A_SECOND, 0f), scroll.notches(1f))
    }

    @Test
    fun aClickKeepsItOnUntilTheNextPress() {
        val scroll = AutoScroll(density).apply { start(Offset(10f, 10f), held = true) }
        scroll.move(Offset(11f, 12f))
        scroll.release()
        assertTrue(scroll.active, "let go where it was pressed, it goes on")
        scroll.move(Offset(10f, 300f))
        assertTrue(scroll.notches(1f).y > 0f)
        scroll.release()
        assertTrue(scroll.active, "a release with no press of its own is no end")
        scroll.stop()
        assertFalse(scroll.active)
        assertEquals(Offset.Zero, scroll.notches(1f))
    }

    @Test
    fun lettingGoAfterMovingAwayStopsIt() {
        val scroll = AutoScroll(density).apply { start(Offset(10f, 10f), held = true) }
        scroll.move(Offset(10f, 200f))
        scroll.move(Offset(10f, 12f))
        scroll.release()
        assertFalse(scroll.active, "it left the origin while held, back or not")
    }

    @Test
    fun startedByAClickItGoesOnUntilStopped() {
        val scroll = AutoScroll(density).apply { start(Offset(10f, 10f)) }
        scroll.move(Offset(10f, 200f))
        scroll.release()
        assertTrue(scroll.active)
    }
}

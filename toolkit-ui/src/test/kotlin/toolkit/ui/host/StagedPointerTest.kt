package toolkit.ui.host

import java.awt.Rectangle
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A run off the screen holds a pointer of its own: moved and confined as the system's would be, the mouse's motion
 * what is fed to it, and nothing of the system's touched.
 */
class StagedPointerTest {
    private val before = System.getProperty(OFF_SCREEN)

    @AfterTest
    fun restore() {
        if (before == null) System.clearProperty(OFF_SCREEN) else System.setProperty(OFF_SCREEN, before)
        StagedPointer.free()
    }

    @Test
    fun aRunOffTheScreenHoldsTheStagedPointerNeverTheSystems() {
        System.setProperty(OFF_SCREEN, "true")
        assertSame(StagedPointer, PointerSystem.current)
    }

    @Test
    fun itMovesWithinWhereItIsConfinedUntilFreed() {
        assertTrue(StagedPointer.confine(Rectangle(100, 50, 200, 100)))
        assertTrue(StagedPointer.moveTo(500, 10))
        assertEquals(java.awt.Point(299, 50), StagedPointer.at, "kept within its rectangle")
        StagedPointer.free()
        assertNull(StagedPointer.confined)
        StagedPointer.moveTo(500, 10)
        assertEquals(java.awt.Point(500, 10), StagedPointer.at, "free, it goes where it is sent")
    }

    @Test
    fun theMotionFedGoesToEveryViewFollowingItUntilItStops() {
        val heard = mutableListOf<Pair<Int, Int>>()
        val following = StagedPointer.rawMotion(java.awt.Canvas()) { dx, dy -> heard += dx to dy }
        assertTrue(StagedPointer.feed(12, -3))
        following.close()
        assertFalse(StagedPointer.feed(5, 5), "no view follows it once stopped")
        assertEquals(listOf(12 to -3), heard)
    }

    private companion object {
        const val OFF_SCREEN = "toolkit.offScreen"
    }
}

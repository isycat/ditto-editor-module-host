package toolkit.ui.host

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** A frame's parts are timed only where asked, and each is handed over once ([InterfacePhases]). */
class InterfacePhasesTest {
    @Test
    fun aFrameNotMeasuredReadsNoClock() {
        var reads = 0
        val times = PhaseTimes(measured = false) { reads++; 0L }
        times.composed(); times.laid(); times.drawn(); times.end()
        assertEquals(0, reads)
        val taken = LongArray(3) { 9L }
        InterfacePhases.take(taken)
        assertContentEquals(longArrayOf(0L, 0L, 0L), taken)
    }

    @Test
    fun aFramesPartsAddUpAndAreTakenOnce() {
        var now = 100L
        val clock = { now }
        // Composed and laid out twice, as where layout wrote state, then drawn.
        val first = PhaseTimes(measured = true, clock)
        now += 7; first.composed()
        now += 3; first.laid()
        now += 2; first.composed()
        now += 1; first.laid()
        now += 20; first.drawn()
        first.end()
        // A second frame before anything takes them: both are in what is taken.
        val second = PhaseTimes(measured = true, clock)
        now += 5; second.composed()
        second.end()
        val taken = LongArray(3)
        InterfacePhases.take(taken)
        assertContentEquals(longArrayOf(14L, 4L, 20L), taken)
        InterfacePhases.take(taken)
        assertContentEquals(longArrayOf(0L, 0L, 0L), taken)
    }
}

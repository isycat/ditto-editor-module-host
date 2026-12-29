package toolkit.ui.host

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UntilTakenTest {
    @Test fun whatIsTakenAtOnceIsAskedOnce() {
        var asked = 0
        assertTrue(untilTaken { asked++; true })
        assertEquals(1, asked)
    }

    @Test fun aRefusalThatPassesIsAskedPast() {
        var asked = 0
        assertTrue(untilTaken { ++asked == 3 })
        assertEquals(3, asked)
    }

    @Test fun oneThatStaysIsGivenUpOn() {
        val from = System.nanoTime()
        assertFalse(untilTaken { false })
        assertTrue(System.nanoTime() - from >= REFUSED_FOR_GOOD_NANOS)
    }
}

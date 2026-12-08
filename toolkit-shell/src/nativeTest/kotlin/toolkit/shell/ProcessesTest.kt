package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** This process has an id and a start, the same each time it is asked; an id no process has, none. */
class ProcessesTest {
    @Test
    fun thisProcessStartedOnceAndAnIdNoProcessHasDidNot() {
        assertTrue(Processes.own > 0)
        val started = assertNotNull(Processes.started(Processes.own), "this process's start")
        assertEquals(started, Processes.started(Processes.own))
        // Past every system's largest process id (Linux's is under 2^22, Windows' are multiples of 4 under 2^32).
        assertNull(Processes.started(0x7FFF_FFF1L))
    }
}

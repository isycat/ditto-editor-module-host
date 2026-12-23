package toolkit.crash

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The code a report says called exit, whatever the shutdown is doing as it is looked at. */
class ExitCallerTest {
    private fun frame(name: String, method: String) = StackTraceElement(name, method, null, -1)

    private val exit = listOf(frame("java.lang.Shutdown", "exit"), frame("java.lang.Runtime", "exit"), frame("java.lang.System", "exit"))

    @Test
    fun theShutdownsOwnWorkIsNotTheCaller() {
        val program = listOf(frame("kotlin.system.ProcessKt", "exitProcess"), frame("sample.Editor", "leave"), frame("sample.Editor", "main"))
        // Between two of its hooks, as seen on a build machine (12-23), and as it waits for one.
        val between = listOf(frame("java.util.IdentityHashMap", "unmaskNull"), frame("java.lang.ApplicationShutdownHooks", "runHooks"))
        val waiting = listOf(frame("java.lang.Object", "wait0"), frame("java.lang.Thread", "join"), frame("java.lang.ApplicationShutdownHooks", "runHooks"))
        for (work in listOf(between, waiting)) assertEquals(program[1], Crashes.exitCaller(work + exit + program))
    }

    @Test
    fun anExitNoCodeCalledHasNone() = assertNull(Crashes.exitCaller(listOf(frame("java.util.IdentityHashMap", "unmaskNull"), frame("java.lang.Shutdown", "exit"))))
}

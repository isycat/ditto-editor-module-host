package toolkit.ui.host

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import toolkit.ui.OffScreen
import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.deleteIfExists
import kotlin.system.exitProcess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A failure in a window's effect, which ends the composition of every window, ends the application with it: the program
 * can say what happened and exit, in place of its windows standing open and answering nothing. Each in a process of its
 * own, whose composition it ends.
 */
class FailedEffectTest {
    private fun endsWithItsFailure(how: String, code: Int = FailingEffect.ENDED) {
        val windows = System.getProperty("os.name").lowercase().startsWith("windows")
        val java = Path.of(System.getProperty("java.home"), "bin", if (windows) "java.exe" else "java").toString()
        val said = Files.createTempFile("failed-effect", ".log")
        try {
            val options = ManagementFactory.getRuntimeMXBean().inputArguments.filter { it.startsWith("-D") || it.startsWith("--") }
            val process = ProcessBuilder(listOf(java) + options + listOf("-cp", System.getProperty("java.class.path"), FailingEffect::class.java.name, how))
                .redirectErrorStream(true).redirectOutput(said.toFile()).start()
            val ended = process.waitFor(HUNG_SECONDS, TimeUnit.SECONDS)
            if (!ended) process.destroyForcibly().waitFor()
            assertTrue(ended, "the application ran on after its composition had failed:\n${Files.readString(said)}")
            assertEquals(code, process.exitValue(), Files.readString(said))
        } finally {
            said.deleteIfExists()
        }
    }

    @Test
    fun anErrorInAFrameOfAnEffectEndsTheApplication() = endsWithItsFailure("frame")

    @Test
    fun aFailureOnAnotherThreadOfWorkAWindowStartedEndsTheApplication() = endsWithItsFailure("work")

    @Test
    fun aMainThatDoesNotCatchTheFailureEndsTheProcess() = endsWithItsFailure("uncaught", code = 1)

    @Test
    fun aFailureThatEndsOnlyItsOwnWorkLeavesTheApplicationRunning() = endsWithItsFailure("supervised", code = 0)

    private companion object {
        const val HUNG_SECONDS = 60L
    }
}

/** An application of one window whose effect fails as it is told, exiting with [ENDED] once it ends with that failure. */
object FailingEffect {
    const val ENDED = 7

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            runApplication {
                AppWindow(
                    onCloseRequest = ::exitApplication,
                    state = WindowState(position = OffScreen.position(WindowPosition.PlatformDefault), size = DpSize(300.dp, 200.dp)),
                    title = "failing effect",
                ) {
                    val scope = rememberCoroutineScope()
                    LaunchedEffect(Unit) {
                        repeat(3) { withFrameNanos { } }
                        when (args[0]) {
                            "work" -> scope.launch(Dispatchers.Default) { throw StackOverflowError("the effect failed") }
                            "supervised" -> {
                                CoroutineScope(scope.coroutineContext + SupervisorJob()).launch { throw StackOverflowError("the effect failed") }.join()
                                // The window goes on drawing after it, and closes as it is asked.
                                repeat(3) { withFrameNanos { } }
                                exitApplication()
                            }
                            else -> withFrameNanos { throw StackOverflowError("the effect failed") }
                        }
                    }
                }
            }
        } catch (failure: StackOverflowError) {
            if (args[0] == "uncaught") throw failure
            check(failure.message == "the effect failed")
            exitProcess(ENDED)
        }
    }
}

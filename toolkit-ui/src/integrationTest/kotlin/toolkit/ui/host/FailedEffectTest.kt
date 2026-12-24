package toolkit.ui.host

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import toolkit.ui.OffScreen
import java.awt.Canvas
import java.awt.Container
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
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

    @Test
    fun aDrawingThatGoesOnFailingEndsTheApplication() = endsWithItsFailure("drawing")

    @Test
    fun aLayoutThatFailsEndsTheApplication() = endsWithItsFailure("layout")

    /** The failure itself, not what the next frame says of the layout it broke. */
    @Test
    fun aLayoutThatFailsAsThePointerMovesEndsTheApplicationWithThatFailure() = endsWithItsFailure("pointer")

    @Test
    fun aLayoutThatFailsAsAKeyIsPressedEndsTheApplicationWithThatFailure() = endsWithItsFailure("key")

    @Test
    fun aLayoutThatDoesNotNameItselfIsStillTheFailureToldAsTheWindowIsNextLaidOut() = endsWithItsFailure("nameless")

    @Test
    fun aDrawingThatFailsForAMomentIsDrawnOnceItPasses() = endsWithItsFailure("passing", code = 0)

    private companion object {
        const val HUNG_SECONDS = 60L
    }
}

/** An application of one window whose effect fails as it is told, exiting with [ENDED] once it ends with that failure. */
object FailingEffect {
    const val ENDED = 7

    /** Whether what failed has passed: no state of the interface's, so that nothing but the window itself asks for a frame. */
    private var passed = false

    private fun canvasIn(container: Container): Canvas? =
        container.components.firstNotNullOfOrNull { it as? Canvas ?: (it as? Container)?.let(::canvasIn) }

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
                    var failing by remember { mutableStateOf(false) }
                    Spacer(
                        Modifier.fillMaxSize().layout { measurable, constraints ->
                            if (failing && args[0] != "drawing" && args[0] != "passing") {
                                throw StackOverflowError("the effect failed").apply { if (args[0] == "nameless") stackTrace = emptyArray() }
                            }
                            val placed = measurable.measure(constraints)
                            layout(placed.width, placed.height) { placed.place(0, 0) }
                        }.drawBehind {
                            if (failing && !passed && (args[0] == "drawing" || args[0] == "passing")) withTransform({ translate(5000f, 5000f) }) { throw StackOverflowError("the effect failed") }
                            drawRect(Color.Red)
                        },
                    )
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
                            "drawing", "layout" -> failing = true
                            // In one task of AWT's thread, so that no frame lays it out before the event does.
                            "pointer", "key", "nameless" -> SwingUtilities.invokeLater {
                                val canvas = checkNotNull(canvasIn(window))
                                failing = true
                                Snapshot.sendApplyNotifications()
                                val now = System.currentTimeMillis()
                                canvas.dispatchEvent(
                                    if (args[0] == "key") KeyEvent(canvas, KeyEvent.KEY_PRESSED, now, 0, KeyEvent.VK_A, 'a')
                                    else MouseEvent(canvas, MouseEvent.MOUSE_MOVED, now, 0, 20, 20, 0, false),
                                )
                            }.also {
                                // Laid out whole again, whatever it takes for laid out already.
                                if (args[0] == "nameless") SwingUtilities.invokeLater { window.setSize(400, 300) }
                            }
                            "passing" -> {
                                val drawn = InterfaceFrames.frames
                                failing = true
                                delay(1_000)
                                check(InterfaceFrames.frames == drawn) { "it drew while its drawing failed" }
                                // Nothing it draws from changes: it tries again by itself.
                                passed = true
                                delay(1_500)
                                check(InterfaceFrames.frames > drawn) { "it draws no more" }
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

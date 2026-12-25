package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assume
import toolkit.files.FilePath
import toolkit.ui.OffScreen
import toolkit.ui.host.LocalSceneWindow
import toolkit.ui.host.SceneWindow
import toolkit.ui.host.runApplication
import java.awt.EventQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A program's window made ahead ([HostWindows] not visible): what it holds is composed and laid out at the size the
 * window opens at while the system has no window to show, and the same composition shows, laid out no other way, once it
 * is asked for; opening where it stands, and maximised.
 */
class HostWindowsAheadTest {
    private fun <T> awt(block: () -> T): T = FutureTask(block).also { EventQueue.invokeLater(it) }.get(60, TimeUnit.SECONDS)

    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    @Test
    fun aWindowMadeAheadShowsWhatItHasOnceAsked() = opens(WindowPlacement.Floating)

    @Test
    fun aWindowMadeAheadOpensMaximisedAsItWasLaidOut() {
        // Off a private display a maximised window would stand on the screen of whoever uses the machine.
        Assume.assumeTrue("a private display", OffScreen.privateDisplay)
        Assume.assumeTrue("a window manager", awt { java.awt.Toolkit.getDefaultToolkit().isFrameStateSupported(java.awt.Frame.MAXIMIZED_BOTH) })
        opens(WindowPlacement.Maximized)
    }

    private fun opens(placement: WindowPlacement) {
        val documents = HostDocuments("Ahead", HostExtensions.of(emptyList()), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        OffScreen.position(WindowPosition.PlatformDefault)
        val state = WindowState(placement, position = WindowPosition(OffScreen.spot.dp, OffScreen.spot.dp), size = DpSize(700.dp, 500.dp))
        var visible by mutableStateOf(false)
        val program = EditorProgram("ahead", "Ahead", start = {})
        val compositions = AtomicInteger()
        val runs = AtomicInteger()
        val sizes = CopyOnWriteArrayList<IntSize>()
        val scene = AtomicReference<SceneWindow>()
        val exit = AtomicReference<() -> Unit>()
        val seen = CompletableFuture<IntSize>()
        val shownEarly = AtomicInteger()
        // One lambda, as is the program: another in each composition would run again whatever the host does.
        val around: @Composable (content: @Composable () -> Unit) -> Unit = { content ->
            runs.incrementAndGet()
            scene.set(LocalSceneWindow.current)
            remember { compositions.incrementAndGet() }
            Box(Modifier.layout { measurable, constraints ->
                sizes += IntSize(constraints.maxWidth, constraints.maxHeight)
                val placed = measurable.measure(constraints)
                layout(placed.width, placed.height) { placed.place(0, 0) }
            }) { content() }
        }
        val application = Thread {
            runApplication {
                exit.set(::exitApplication)
                HostWindows(
                    documents, program, state, icon = null,
                    around = around,
                    visible = visible,
                    onSeen = { seen.complete(scene.get().surfaceSize!!.let { IntSize(it.first, it.second) }) },
                ) { if (LocalWindowLaidOut.current && !visible) shownEarly.incrementAndGet() }
            }
        }.apply { isDaemon = true; start() }
        try {
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
            while (sizes.isEmpty()) {
                check(System.nanoTime() < until) { "what the window holds was never laid out" }
                Thread.sleep(10)
            }
            // What it asks for of its own as it is first composed (its effects' frames) comes in the frames after.
            Thread.sleep(SETTLE_MS)
            awt {
                assertFalse(scene.get().window.isShowing, "nothing of it is on the screen")
                assertEquals(0L, scene.get().frames, "nor any frame")
            }
            assertEquals(0, shownEarly.get(), "nothing in it is told that it stands where it opens")
            // macOS zooms it over a time of its own, and it is laid out from the last steps of that, which are a few pixels
            // short ([SceneWindow.givenItsSize]): on a busy machine one of those may come first.
            val steps = if (System.getProperty("os.name").startsWith("Mac") && placement == WindowPlacement.Maximized) ZOOM_STEP else 0
            assertTrue(sizes.all { abs(it.width - sizes[0].width) <= steps && abs(it.height - sizes[0].height) <= steps }, "laid out at one size: ${sizes.distinct()}")
            val ran = runs.get()
            val asked = System.nanoTime()
            awt { visible = true }
            val at = seen.get(60, TimeUnit.SECONDS)
            println("$placement: seen ${(System.nanoTime() - asked) / 1_000_000} ms after it was asked for")
            awt {
                assertTrue(scene.get().window.isShowing)
                assertEquals(at, scene.get().laidOut)
                assertEquals(placement, state.placement)
            }
            assertEquals(1, compositions.get(), "the same composition")
            assertEquals(ran, runs.get(), "which is not composed again as it shows")
            assertTrue(sizes.all { abs(it.width - at.width) <= steps && abs(it.height - at.height) <= steps }, "laid out as it opened, $at, never at another size: ${sizes.distinct()}")
        } finally {
            awt { exit.get()?.invoke() }
            application.join(TimeUnit.SECONDS.toMillis(60))
        }
        assertFalse(application.isAlive)
    }

    private companion object {
        const val SETTLE_MS = 300L

        /** How near its size, in pixels, a window macOS zooms is taken to have it. */
        const val ZOOM_STEP = 8
    }
}

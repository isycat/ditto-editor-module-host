@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package toolkit.ui.host

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberDialogState
import org.junit.Assume
import toolkit.ui.OffScreen
import java.awt.EventQueue
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowEvent
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The applications' windows on the one-window host: an application's window stands where its state says and its state
 * follows it, a dialog opens over it in a window of its own drawn the same way, closing a window asks the application,
 * and the application ends once it exits, its windows gone. Off every screen.
 */
class AppWindowsTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(HUNG_SECONDS, TimeUnit.SECONDS)
    }

    /**
     * Made ahead, a window opens with what it shows once it is asked for, never with what it held before nor blank: red
     * while it is hidden and dark from then on, no read of its opening is light. On Windows, which hides it until it has a
     * frame, that is a picture drawn before it showed.
     */
    @Test
    fun aWindowMadeAheadOpensWithWhatItShowsOnceAskedFor() {
        val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")
        Assume.assumeTrue("a display whose windows are read", windows || OffScreen.privateDisplay && X11WindowPixels.available)
        // As a program's start does: AWT then paints no background of its own over the window's first frame (Windows).
        toolkit.ui.InterfaceSetup.prepare()
        OffScreen.position(WindowPosition.PlatformDefault)
        var visible by mutableStateOf(false)
        val scene = AtomicReference<SceneWindow>()
        val exit = AtomicReference<() -> Unit>()
        val seen = CompletableFuture<Unit>()
        val pictures = java.nio.file.Files.createTempDirectory("opening-pixels")
        OpeningPixels.watch(pictures)
        val application = Thread {
            runApplication {
                exit.set(::exitApplication)
                AppWindow(
                    onCloseRequest = {}, state = WindowState(position = WindowPosition(OffScreen.spot.dp, OffScreen.spot.dp), size = DpSize(500.dp, 400.dp)),
                    title = "made ahead", undecorated = true, visible = visible, onSeen = { seen.complete(Unit) },
                ) {
                    scene.set(LocalSceneWindow.current)
                    Box(Modifier.fillMaxSize().background(if (visible) Color(0xFF14151A) else Color.Red))
                }
            }
        }.apply { isDaemon = true; start() }
        try {
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(HUNG_SECONDS)
            while (scene.get()?.let { onAwt { it.waits } } != true) {
                check(System.nanoTime() < until) { "the window was never made" }
                Thread.sleep(10)
            }
            Thread.sleep(300)
            assertEquals(false, onAwt { scene.get().window.isShowing })
            onAwt { visible = true }
            seen.get(HUNG_SECONDS, TimeUnit.SECONDS)
            assertEquals(windows, onAwt { scene.get().openedWithPicture }, "opened with the picture drawn before it showed")
            Thread.sleep(OpeningPixels.FOR_MS + 500)
            assertTrue(onAwt { scene.get().frames } > 0, "then draws its own frames")
            val line = OpeningPixels.lines().single { it.startsWith("made ahead:") }
            assertTrue(" reads in " in line, line)
            Thread.sleep(1000)
            val shown = pictures.toFile().listFiles().orEmpty().sorted().joinToString(" ") { it.name + "=" + java.util.Base64.getEncoder().encodeToString(it.readBytes()) }
            assertTrue(Regex("the lightest ([0-9.]+)% light").find(line)!!.groupValues[1].toDouble() < 1, "$line PICTURES $shown END")
        } finally {
            onAwt { exit.get()?.invoke() }
            application.join(TimeUnit.SECONDS.toMillis(HUNG_SECONDS))
        }
        assertEquals(false, application.isAlive)
    }

    @Test
    fun anApplicationsWindowsFollowTheirStateAskBeforeClosingAndEndWithIt() {
        // On the main screen of a private desktop or display, below a Mac's menu bar, which the system never clamps: moved, the
        // window stands exactly where it is put. macOS pulls a window with a title bar back from off every screen.
        val mac = System.getProperty("os.name").orEmpty().startsWith("Mac")
        Assume.assumeTrue("a private display", OffScreen.privateDisplay || !mac)
        OffScreen.position(WindowPosition.PlatformDefault)
        val place = if (OffScreen.privateDisplay) ON_SCREEN else OffScreen.spot
        val state = WindowState(position = WindowPosition(place.dp, place.dp), size = DpSize(500.dp, 400.dp))
        var dialogOpen by mutableStateOf(false)
        val closeAsked = CompletableFuture<Unit>()
        val window = AtomicReference<java.awt.Window>()
        val dialog = AtomicReference<java.awt.Window>()
        val exit = AtomicReference<() -> Unit>()
        try {
            val application = Thread {
                runApplication {
                    exit.set(::exitApplication)
                    AppWindow(onCloseRequest = { closeAsked.complete(Unit) }, state = state, title = "app window test") {
                        window.set(this.window)
                        Box(Modifier.fillMaxSize().background(Color.DarkGray))
                        if (dialogOpen) {
                            AppDialog(
                                onCloseRequest = { dialogOpen = false },
                                state = rememberDialogState(position = WindowPosition(place.dp, place.dp), size = DpSize(200.dp, 150.dp)),
                                title = "a dialog",
                            ) {
                                dialog.set(this.window)
                                Box(Modifier.fillMaxSize().background(Color.Gray))
                            }
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(HUNG_SECONDS)
            while (window.get()?.isShowing != true) {
                check(System.nanoTime() < until) { "the window never showed" }
                onAwt { InterfaceFrames.request() }
            }
            // On X11 AWT sizes the window by the frame's edges it guesses until the window manager says its frame's, then
            // puts it back at the size it was given (Placed): each resize the window has meanwhile, as AWT reports it, is
            // seen here after the state has had it, and the state never follows the size between. Measured once the
            // window is at its size.
            val framedAt = AtomicReference<DpSize>()
            val framing = AtomicBoolean(true)
            onAwt {
                window.get().addComponentListener(object : ComponentAdapter() {
                    override fun componentResized(e: ComponentEvent) {
                        if (framing.get() && state.size != DpSize(500.dp, 400.dp)) framedAt.compareAndSet(null, state.size)
                    }
                })
            }
            while (!onAwt {
                    val w = window.get()
                    ((w.width to w.height) == (500 to 400)).also { sized ->
                        if (!sized) return@also
                        assertEquals(DpSize(500.dp, 400.dp), state.size, "the state kept the size it gave")
                        assertEquals(place to place, w.x to w.y, "where its state says")
                    }
                }) {
                check(System.nanoTime() < until) { "the window never stood at the size its state says: ${onAwt { window.get().size }}" }
                onAwt { InterfaceFrames.request() }
            }
            // Resized as a person would: its state follows.
            framing.set(false)
            assertEquals(null, framedAt.get(), "the state followed the size the window had as the window manager framed it")
            onAwt { window.get().setSize(520, 410) }
            val sized = System.nanoTime() + TimeUnit.SECONDS.toNanos(HUNG_SECONDS)
            while (onAwt { state.size } != DpSize(520.dp, 410.dp)) check(System.nanoTime() < sized) { "the state never followed: ${state.size}" }
            // With no window manager (CI's private display has none) AWT reports a resize or a move at once, before the X
            // server answers it, and takes the place each answer gives as where the window is: an answer to this resize, at
            // the old place, handled after the moves below put the window back there (seen 12-14 on CI's Linux, x 0 for 20).
            // The robot waits until the X server has answered everything asked of it and AWT has handled the answers.
            val robot = java.awt.Robot()
            robot.waitForIdle()
            // Dragged as the system drags it: the window moves before AWT reports the move, so a frame can compose the
            // state one move behind it. The window stays where it was put. Each move is waited for until the window system
            // has answered it, as a drag's own moves are: on X11 a window manager moves a window asynchronously and AWT
            // reports a shown window's move (componentMoved) only from its answer, which also sets where AWT says the window
            // is. A frame can have the state follow before that answer, and an answer to the first move that came after
            // the second put the window back for a moment (seen 12-10, about 1 run in 10).
            val moved = java.util.concurrent.LinkedBlockingQueue<java.awt.Point>()
            onAwt { window.get().addComponentListener(object : ComponentAdapter() { override fun componentMoved(e: ComponentEvent) { moved.add(e.component.location) } }) }
            val from = onAwt { window.get().location }
            onAwt { window.get().setLocation(from.x + 10, from.y) }
            val dragged = System.nanoTime() + TimeUnit.SECONDS.toNanos(HUNG_SECONDS)
            while (moved.poll(10, TimeUnit.MILLISECONDS) != java.awt.Point(from.x + 10, from.y)) check(System.nanoTime() < dragged) { "the window system never answered the move" }
            while (onAwt { state.position } != WindowPosition((from.x + 10).dp, from.y.dp)) check(System.nanoTime() < dragged) { "the state never followed the move: ${state.position}" }
            robot.waitForIdle()
            onAwt {
                val w = window.get()
                w.setLocation(from.x + 20, from.y)
                Snapshot.sendApplyNotifications()
                InterfaceFrames.recomposer.performFrame(System.nanoTime())
                assertEquals(from.x + 20, w.x, "a frame left the window where it was dragged to")
            }
            // Maximised and put back as its title bar's button does, through its state alone: the window follows. On X11
            // a window manager maximises a window: a private display has one where Openbox is installed (cloud-native-setup.sh
            // installs it); with none AWT says no frame state is supported and nothing could maximise it, so that part is left out.
            val maximises = onAwt { java.awt.Toolkit.getDefaultToolkit().isFrameStateSupported(java.awt.Frame.MAXIMIZED_BOTH) }
            // Where the build gave the test a private display and Openbox is installed for it, the window manager is
            // there, and what it maximises is not to be skipped.
            val manager = System.getenv("PATH").orEmpty().split(java.io.File.pathSeparator).any { java.io.File(it, "openbox").canExecute() }
            if (OffScreen.privateDisplay && manager) assertTrue(maximises, "the private display's window manager maximises a window")
            if (maximises) {
                // What the window manager says the window is, as AWT tells it: the frame's own extendedState is what was
                // asked of it the moment it was asked, before the window manager has done it.
                val told = java.util.concurrent.atomic.AtomicInteger(java.awt.Frame.NORMAL)
                onAwt { (window.get() as java.awt.Frame).addWindowStateListener { told.set(it.newState) } }
                onAwt { state.placement = WindowPlacement.Maximized }
                val maximised = System.nanoTime() + TimeUnit.SECONDS.toNanos(HUNG_SECONDS)
                while (told.get() and java.awt.Frame.MAXIMIZED_BOTH != java.awt.Frame.MAXIMIZED_BOTH) {
                    check(System.nanoTime() < maximised) { "the window never maximised" }
                    onAwt { InterfaceFrames.request() }
                }
                // Put back only once the window manager has maximised it: asked before, AWT, finding the window not yet
                // maximised, asks nothing of it, and the maximising that comes after holds (with the state following it).
                while (onAwt { state.placement } != WindowPlacement.Maximized) check(System.nanoTime() < maximised) { "the state never followed the maximising" }
                onAwt { state.placement = WindowPlacement.Floating }
                while (told.get() and java.awt.Frame.MAXIMIZED_BOTH != 0 || onAwt { (window.get() as java.awt.Frame).extendedState and java.awt.Frame.MAXIMIZED_BOTH } != 0) {
                    check(System.nanoTime() < maximised) { "the window was never put back" }
                    onAwt { InterfaceFrames.request() }
                }
            }
            // A dialog over it, drawn by the same host, in a window of its own owned by the application's.
            onAwt { dialogOpen = true }
            while (dialog.get()?.isShowing != true) check(System.nanoTime() < until) { "the dialog never showed" }
            onAwt { assertTrue(dialog.get().owner === window.get(), "the dialog stands over the window it opened from") }
            onAwt { dialog.get().dispatchEvent(WindowEvent(dialog.get(), WindowEvent.WINDOW_CLOSING)) }
            while (onAwt { dialog.get().isDisplayable }) check(System.nanoTime() < until) { "the dialog never closed" }
            // Closing the window asks the application, which decides.
            onAwt { window.get().dispatchEvent(WindowEvent(window.get(), WindowEvent.WINDOW_CLOSING)) }
            closeAsked.get(HUNG_SECONDS, TimeUnit.SECONDS)
            assertTrue(onAwt { window.get().isShowing }, "asked, not closed")
            onAwt { exit.get()() }
            application.join(TimeUnit.SECONDS.toMillis(HUNG_SECONDS))
            assertTrue(!application.isAlive, "the application ends once it exits")
            assertTrue(onAwt { !window.get().isDisplayable }, "its window gone with it")
        } finally {
        }
    }

    /** Opened as the host's dialogs are where a person runs it, centred: over its window, wherever that stands. */
    @Test
    fun aDialogOpensInTheMiddleOfItsWindowWholeOnItsScreen() {
        Assume.assumeTrue("a private display", OffScreen.privateDisplay)
        val screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.bounds
        for ((x, wholeAt) in listOf(200 to 300, screen.width - 250 to screen.width - 400)) {
            val state = WindowState(position = WindowPosition(100.dp, 100.dp), size = DpSize(600.dp, 400.dp))
            val window = AtomicReference<java.awt.Window>()
            val dialog = AtomicReference<java.awt.Window>()
            val exit = AtomicReference<() -> Unit>()
            var open by mutableStateOf(false)
            val application = Thread {
                runApplication {
                    exit.set(::exitApplication)
                    AppWindow(onCloseRequest = {}, state = state, title = "owner") {
                        window.set(this.window)
                        Box(Modifier.fillMaxSize().background(Color.DarkGray))
                        if (open) AppDialog(
                            onCloseRequest = {}, title = "in the middle",
                            state = rememberDialogState(position = WindowPosition(androidx.compose.ui.Alignment.Center), size = DpSize(400.dp, 200.dp)),
                        ) {
                            dialog.set(this.window)
                            Box(Modifier.fillMaxSize().background(Color.Gray))
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(HUNG_SECONDS)
            while (window.get()?.isShowing != true) {
                check(System.nanoTime() < until) { "the window never showed" }
                onAwt { InterfaceFrames.request() }
            }
            // Moved there as a person would: a window manager keeps one that opens on the screen.
            java.awt.Robot().waitForIdle()
            onAwt { window.get().setLocation(x, 150) }
            while (onAwt { kotlin.math.abs(window.get().x - x) > NEAR }) check(System.nanoTime() < until) { "the window never moved" }
            java.awt.Robot().waitForIdle()
            onAwt { open = true }
            while (dialog.get()?.isShowing != true) {
                check(System.nanoTime() < until) { "the dialog never showed" }
                onAwt { InterfaceFrames.request() }
            }
            java.awt.Robot().waitForIdle()
            val over = onAwt { window.get().bounds }
            val at = onAwt { dialog.get().bounds }
            onAwt { exit.get()() }
            application.join(TimeUnit.SECONDS.toMillis(HUNG_SECONDS))
            assertTrue(kotlin.math.abs(at.x - wholeAt) <= NEAR, "$at over $over")
            assertTrue(kotlin.math.abs(at.y - 250) <= NEAR, "$at over $over")
        }
    }

    private companion object {
        /** How far the frame a window manager puts around a window may move it. */
        const val NEAR = 30
        const val HUNG_SECONDS = 120L
        const val ON_SCREEN = 60
    }
}

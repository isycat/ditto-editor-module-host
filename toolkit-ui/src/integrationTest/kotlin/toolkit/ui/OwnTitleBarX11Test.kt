package toolkit.ui

import org.junit.Assume
import org.lwjgl.system.linux.LinuxLibrary
import toolkit.lwjgl.Xlib
import toolkit.lwjgl.NativeFunction
import java.awt.EventQueue
import java.awt.Frame
import java.awt.Rectangle
import java.awt.Robot
import javax.swing.JFrame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A window with a title bar of its own on X11: made without the window manager's frame, it is still moved by the window
 * manager from its title bar and resized from its edges and corners, and while maximised it has no edges. Needs a
 * window manager (one offering _NET_WM_MOVERESIZE) on a private display the build started, as the mouse is pressed
 * and moved; skipped elsewhere.
 */
class OwnTitleBarX11Test {
    private fun ready() {
        Assume.assumeTrue("X11", System.getProperty("os.name").orEmpty().startsWith("Linux") && System.getenv("DISPLAY") != null)
        Assume.assumeTrue("a private display", System.getenv("TOOLKIT_PRIVATE_DISPLAY") == "1")
        Assume.assumeTrue("a window manager that moves windows for programs", CustomTitleBar.supported && CustomTitleBar.undecorates)
    }

    /** XTest's mouse: presses, releases, and moves as a real mouse moves. */
    private object Mouse {
        private val display = Xlib.openDisplay()
        private val library = LinuxLibrary("libXtst.so.6")
        private val button = NativeFunction(library.getFunctionAddress("XTestFakeButtonEvent"), NativeFunction.Type.INT, NativeFunction.Type.POINTER, NativeFunction.Type.UINT, NativeFunction.Type.INT, NativeFunction.Type.ULONG)
        private val relative = NativeFunction(library.getFunctionAddress("XTestFakeRelativeMotionEvent"), NativeFunction.Type.INT, NativeFunction.Type.POINTER, NativeFunction.Type.INT, NativeFunction.Type.INT, NativeFunction.Type.ULONG)
        private val sync = NativeFunction(Xlib.library.getFunctionAddress("XSync"), NativeFunction.Type.INT, NativeFunction.Type.POINTER, NativeFunction.Type.INT)

        fun press(down: Boolean) {
            button.call(display, 1, if (down) 1 else 0, 0)
            sync.call(display, 0)
        }

        /** Moves by ([dx], [dy]) in small steps, as a hand does. */
        fun move(dx: Int, dy: Int) {
            val steps = 10
            repeat(steps) {
                relative.call(display, (dx / steps).toLong(), (dy / steps).toLong(), 0)
                sync.call(display, 0)
                Thread.sleep(15)
            }
        }
    }

    private fun window(): JFrame {
        lateinit var frame: JFrame
        EventQueue.invokeAndWait {
            frame = JFrame("own title bar")
            frame.isUndecorated = true
            frame.setBounds(300, 200, 600, 400)
            frame.isVisible = true
        }
        settle()
        // On the screen, where the pointer reaches its corners: tests run with windows put off it as they open.
        EventQueue.invokeAndWait { frame.setLocation(300, 200) }
        settle()
        EventQueue.invokeAndWait { assertTrue(CustomTitleBar.install(frame), "edges given") }
        settle()
        return frame
    }

    private fun settle() {
        Robot().waitForIdle()
        Thread.sleep(400)
        Robot().waitForIdle()
    }

    private fun bounds(frame: JFrame): Rectangle {
        var bounds: Rectangle? = null
        EventQueue.invokeAndWait { bounds = Rectangle(frame.locationOnScreen, frame.size) }
        return bounds!!
    }

    @Test
    fun theTitleBarMovesTheWindow() {
        ready()
        val frame = window()
        try {
            val before = bounds(frame)
            Robot().mouseMove(before.x + 200, before.y + 10)
            settle()
            Mouse.press(true)
            settle()
            EventQueue.invokeAndWait { CustomTitleBar.drag(frame) }
            settle()
            Mouse.move(150, 100)
            Mouse.press(false)
            settle()
            val after = bounds(frame)
            assertEquals(before.size, after.size)
            assertTrue(after.x > before.x + 100 && after.y > before.y + 60, "moved from $before to $after")
        } finally {
            EventQueue.invokeAndWait {
                CustomTitleBar.remove(frame)
                frame.dispose()
            }
        }
    }

    @Test
    fun anEdgeAndACornerResizeTheWindow() {
        ready()
        val frame = window()
        try {
            val before = bounds(frame)
            // The right edge, halfway down.
            Robot().mouseMove(before.x + before.width - 2, before.y + before.height / 2)
            settle()
            Mouse.press(true)
            Mouse.move(120, 0)
            Mouse.press(false)
            settle()
            val wider = bounds(frame)
            assertTrue(wider.width > before.width + 80 && wider.height == before.height && wider.x == before.x, "from $before to $wider")
            // The top-left corner.
            Robot().mouseMove(wider.x + 2, wider.y + 2)
            settle()
            Mouse.press(true)
            Mouse.move(-60, -50)
            Mouse.press(false)
            settle()
            val larger = bounds(frame)
            assertTrue(larger.x < wider.x - 30 && larger.y < wider.y - 30 && larger.width > wider.width + 30 && larger.height > wider.height + 30, "from $wider to $larger")
        } finally {
            EventQueue.invokeAndWait {
                CustomTitleBar.remove(frame)
                frame.dispose()
            }
        }
    }

    @Test
    fun aMaximisedWindowHasNoEdges() {
        ready()
        val frame = window()
        try {
            EventQueue.invokeAndWait { frame.extendedState = Frame.MAXIMIZED_BOTH }
            settle()
            val maximised = bounds(frame)
            Robot().mouseMove(maximised.x + maximised.width - 2, maximised.y + maximised.height / 2)
            settle()
            Mouse.press(true)
            Mouse.move(-120, 0)
            Mouse.press(false)
            settle()
            assertEquals(maximised, bounds(frame))
        } finally {
            EventQueue.invokeAndWait {
                CustomTitleBar.remove(frame)
                frame.dispose()
            }
        }
    }

    /** As a desktop's own title bars: it goes back to the size it had, under the pointer that drags it. */
    @Test
    fun aMaximisedWindowComesOffAsItsTitleBarIsDragged() {
        ready()
        val frame = window()
        try {
            val before = bounds(frame)
            EventQueue.invokeAndWait { frame.extendedState = Frame.MAXIMIZED_BOTH }
            settle()
            val maximised = bounds(frame)
            assertTrue(maximised.width > 1000, "maximised to $maximised")
            Robot().mouseMove(maximised.x + 1500, maximised.y + 10)
            settle()
            Mouse.press(true)
            settle()
            Mouse.move(0, 10)
            EventQueue.invokeAndWait { CustomTitleBar.drag(frame) }
            settle()
            Mouse.move(100, 200)
            settle()
            Mouse.press(false)
            settle()
            val dragged = bounds(frame)
            val pointer = java.awt.MouseInfo.getPointerInfo().location
            assertEquals(before.size, dragged.size)
            assertEquals(Frame.NORMAL, frame.extendedState)
            assertTrue(pointer.x in dragged.x until dragged.x + dragged.width && pointer.y in dragged.y until dragged.y + 60, "$dragged under $pointer")
        } finally {
            EventQueue.invokeAndWait {
                CustomTitleBar.remove(frame)
                frame.dispose()
            }
        }
    }

    /** The windows the window manager manages: a program's own, and none of what lies in them. */
    private fun managed(): Set<String> = Regex("0x[0-9a-f]+").findAll(said("xprop", "-root", "_NET_CLIENT_LIST")).map { it.value }.toSet()

    private fun said(vararg command: String): String = ProcessBuilder(*command).redirectErrorStream(true).start().inputStream.bufferedReader().readText()

    private fun hasTools() = System.getenv("PATH").orEmpty().split(java.io.File.pathSeparator).any { java.io.File(it, "xprop").canExecute() && java.io.File(it, "xwininfo").canExecute() }

    /**
     * Edges given while the window manager has the window in a frame of its own and has not yet said that it manages it (WM_STATE):
     * they lie in the window all the same. In the window manager's frame each would be taken for a window of the program's.
     */
    @Test
    fun edgesGivenAsTheWindowIsOnlyJustTakenUpAreNoWindowsOfTheirOwn() {
        ready()
        Assume.assumeTrue("xprop and xwininfo, to read the window's properties", hasTools())
        lateinit var frame: JFrame
        EventQueue.invokeAndWait {
            frame = JFrame("only just taken up")
            frame.isUndecorated = true
            frame.setBounds(300, 200, 600, 400)
            frame.isVisible = true
        }
        settle()
        try {
            val before = managed()
            var id = 0L
            EventQueue.invokeAndWait { id = toolkit.ui.host.NativeWindow.of(frame) }
            generateSequence(id) { parentOf(it) }.take(6).forEach { said("xprop", "-id", "0x" + java.lang.Long.toHexString(it), "-remove", "WM_STATE") }
            EventQueue.invokeAndWait { assertTrue(CustomTitleBar.install(frame), "edges given") }
            settle()
            assertEquals(before, managed(), "the window manager manages the window alone")
        } finally {
            EventQueue.invokeAndWait {
                CustomTitleBar.remove(frame)
                frame.dispose()
            }
        }
    }

    /** As programs do it: edges asked for at once as the window shows, whatever the window manager is at. */
    @Test
    fun edgesGivenAsWindowsOpenAreNoWindowsOfTheirOwn() {
        ready()
        Assume.assumeTrue("xprop and xwininfo, to read the window's properties", hasTools())
        val before = managed()
        val frames = ArrayList<JFrame>()
        try {
            repeat(WINDOWS) {
                EventQueue.invokeAndWait {
                    frames += JFrame("window $it").apply {
                        isUndecorated = true
                        setBounds(100 + 20 * it, 100 + 20 * it, 400, 300)
                        isVisible = true
                        assertTrue(CustomTitleBar.install(this), "edges given")
                    }
                }
                Thread.sleep(it % 5L)
            }
            settle()
            assertEquals(WINDOWS, (managed() - before).size, "the window manager manages the program's windows alone")
        } finally {
            EventQueue.invokeAndWait {
                for (frame in frames) {
                    CustomTitleBar.remove(frame)
                    frame.dispose()
                }
            }
        }
    }

    @Test
    fun aDarkCaptionAsksForTheDesktopsDarkFrame() {
        Assume.assumeTrue("X11", System.getProperty("os.name").orEmpty().startsWith("Linux") && System.getenv("DISPLAY") != null)
        val xprop = System.getenv("PATH").orEmpty().split(java.io.File.pathSeparator).map { java.io.File(it, "xprop") }.firstOrNull { it.canExecute() }
        Assume.assumeTrue("xprop, to read the window's properties", xprop != null)
        lateinit var frame: JFrame
        EventQueue.invokeAndWait {
            frame = JFrame("dark frame")
            frame.focusableWindowState = false
            frame.setBounds(100, 100, 300, 200)
            frame.isVisible = true
        }
        settle()
        try {
            EventQueue.invokeAndWait { WindowFrames.colour(frame, androidx.compose.ui.graphics.Color(0xFF1E1F22), androidx.compose.ui.graphics.Color.White, androidx.compose.ui.graphics.Color.Gray) }
            settle()
            var id = 0L
            EventQueue.invokeAndWait { id = toolkit.ui.host.NativeWindow.of(frame) }
            // The window AWT draws in, or the shell holding it, carries it: read up from the first.
            val tree = generateSequence(id) { parentOf(it) }.take(6).toList()
            val read = tree.map { window ->
                ProcessBuilder(xprop!!.absolutePath, "-id", "0x" + java.lang.Long.toHexString(window), "_GTK_THEME_VARIANT").redirectErrorStream(true).start().inputStream.bufferedReader().readText()
            }
            assertTrue(read.any { "\"dark\"" in it }, read.joinToString("\n"))
        } finally {
            EventQueue.invokeAndWait { frame.dispose() }
        }
    }

    private fun parentOf(window: Long): Long? {
        val out = ProcessBuilder("xwininfo", "-children", "-id", "0x" + java.lang.Long.toHexString(window)).redirectErrorStream(true).start().inputStream.bufferedReader().readText()
        val parent = Regex("""Parent window id: (0x[0-9a-f]+)""").find(out)?.groupValues?.get(1) ?: return null
        val root = Regex("""Root window id: (0x[0-9a-f]+)""").find(out)?.groupValues?.get(1)
        return if (parent == root) null else java.lang.Long.decode(parent)
    }

    private companion object {
        const val WINDOWS = 20
    }
}

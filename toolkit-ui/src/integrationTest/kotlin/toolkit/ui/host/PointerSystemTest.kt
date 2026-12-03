package toolkit.ui.host

import org.junit.Assume
import org.lwjgl.system.linux.LinuxLibrary
import org.lwjgl.system.linux.X11
import toolkit.lwjgl.NativeFunction
import java.awt.Canvas
import java.awt.EventQueue
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Rectangle
import java.awt.Robot
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.JWindow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The system's pointer as a view holding it uses it, on X11: where a window lies in the system's pixels, the pointer
 * moved there, kept within a rectangle however far the mouse pushes it, and the mouse's own motion. The tests move the
 * pointer, so they run only on a private display the build started ([TOOLKIT_PRIVATE_DISPLAY]), never on the screen
 * of whoever uses the machine; the mouse is XTest's, which moves as a real one does.
 */
class PointerSystemTest {
    private fun system(): PointerSystem {
        Assume.assumeTrue("X11", System.getProperty("os.name").orEmpty().startsWith("Linux") && System.getenv("DISPLAY") != null)
        Assume.assumeTrue("a private display", System.getenv("TOOLKIT_PRIVATE_DISPLAY") == "1")
        return assertNotNull(PointerSystem.system)
    }

    /** The mouse moved by ([dx], [dy]), as a real mouse moves, through XTest. */
    private object Mouse {
        private val display = X11.XOpenDisplay(null as CharSequence?)
        private val library = LinuxLibrary("libXtst.so.6")
        private val relative = NativeFunction(
            library.getFunctionAddress("XTestFakeRelativeMotionEvent"), NativeFunction.Type.INT,
            NativeFunction.Type.POINTER, NativeFunction.Type.INT, NativeFunction.Type.INT, NativeFunction.Type.ULONG,
        )
        private val sync = NativeFunction(X11.getLibrary().getFunctionAddress("XSync"), NativeFunction.Type.INT, NativeFunction.Type.POINTER, NativeFunction.Type.INT)

        fun move(dx: Int, dy: Int) {
            relative.call(display, dx.toLong(), dy.toLong(), 0)
            sync.call(display, 0)
        }
    }

    private fun pointer(): Point = MouseInfo.getPointerInfo().location

    @Test
    fun aWindowLiesWhereItIsAndThePointerMovesWhereAsked() {
        val system = system()
        lateinit var window: JWindow
        lateinit var canvas: Canvas
        EventQueue.invokeAndWait {
            window = JWindow()
            canvas = Canvas()
            window.contentPane.add(canvas)
            window.setBounds(120, 90, 300, 200)
            window.focusableWindowState = false
            window.isVisible = true
        }
        Robot().waitForIdle()
        try {
            val at = assertNotNull(onUi { system.screenPixels(canvas) })
            val (where, scale) = onUi { canvas.locationOnScreen to canvas.graphicsConfiguration.defaultTransform.scaleX }
            assertEquals(Rectangle((where.x * scale).toInt(), (where.y * scale).toInt(), (300 * scale).toInt(), (200 * scale).toInt()), at)
            assertTrue(onUi { system.moveTo(340, 260) })
            Robot().waitForIdle()
            assertEquals(Point((340 / scale).toInt(), (260 / scale).toInt()), pointer())
        } finally {
            EventQueue.invokeAndWait { window.dispose() }
        }
    }

    @Test
    fun aPointerMovedIsThereAsTheMoveReturns() {
        val system = system()
        // Seen from another client, as the mouse's motion comes: before the moves waited for the server, a quarter of
        // them were not yet done as they returned.
        val late = (0 until 400).count { i ->
            val x = 100 + (i % 2) * 700
            onUi { system.moveTo(x, 300) }
            pointer().x != x
        }
        assertEquals(0, late, "moves not yet done as they returned")
    }

    @Test
    fun aConfinedPointerStaysInItsRectangleAndGoesFreeAfter() {
        val system = system()
        val area = Rectangle(200, 150, 400, 300)
        onUi { system.moveTo(300, 250) }
        try {
            assertTrue(onUi { system.confine(area) })
            // As a mouse reports: one move each, however big along one axis, or many smaller ones along both. (One
            // report taking it past two edges at once passes the server's barriers at their corner; raw motion puts
            // the pointer back where it rests.)
            for ((dx, dy) in listOf(1200 to 0, -1200 to 0, 0 to 900, 0 to -900, 150 to 150, 40 to 5)) {
                onUi { system.moveTo(300, 250) }
                repeat(if (dx != 0 && dy != 0) 20 else 1) { Mouse.move(dx, dy) }
                Robot().waitForIdle()
                val at = pointer()
                assertTrue(area.contains(at), "pushed by ($dx, $dy), it went to $at, out of $area")
            }
        } finally {
            onUi { system.free() }
        }
        onUi { system.moveTo(300, 250) }
        Mouse.move(1200, 0)
        Robot().waitForIdle()
        assertTrue(pointer().x >= area.x + area.width, "freed, it stayed at ${pointer()}")
    }

    @Test
    fun theMousesOwnMotionComesHoweverFarAndThePointerRests() {
        val system = system()
        lateinit var window: JWindow
        lateinit var canvas: Canvas
        EventQueue.invokeAndWait {
            window = JWindow()
            canvas = Canvas()
            window.contentPane.add(canvas)
            window.setBounds(100, 100, 400, 300)
            window.focusableWindowState = false
            window.isVisible = true
        }
        Robot().waitForIdle()
        val movedX = AtomicInteger()
        val movedY = AtomicInteger()
        onUi { system.moveTo(1900, 500) }
        val motion = assertNotNull(onUi { system.rawMotion(canvas) { dx, dy -> movedX.addAndGet(dx); movedY.addAndGet(dy) } }, "raw motion")
        try {
            Thread.sleep(200)
            // Near the screen's edge: the mouse's motion goes on past it, the pointer stays.
            Mouse.move(60, -25)
            Mouse.move(40, 0)
            val until = System.nanoTime() + 5_000_000_000L
            while ((movedX.get() < 100 || movedY.get() > -25) && System.nanoTime() < until) Thread.sleep(20)
            Thread.sleep(200)
            assertEquals(100 to -25, movedX.get() to movedY.get())
            // Back where it rested as the motion began.
            assertEquals(1900, pointer().x)
        } finally {
            motion.close()
            EventQueue.invokeAndWait { window.dispose() }
        }
    }

    private fun <T> onUi(work: () -> T): T {
        var result: Result<T>? = null
        EventQueue.invokeAndWait { result = runCatching(work) }
        return result!!.getOrThrow()
    }
}

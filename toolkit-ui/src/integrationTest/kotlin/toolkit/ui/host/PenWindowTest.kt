package toolkit.ui.host

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import org.junit.Assume
import org.lwjgl.system.Library
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.linux.LinuxLibrary
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type
import toolkit.lwjgl.Xlib
import java.awt.EventQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A pen drawing on a real window, through the system: a stroke reaches the interface once, as a stylus's, and a mouse
 * stays a mouse. The pen is one the test makes (Windows' synthetic pen, or XTest's pointer taken for a pen on X11),
 * which moves the system's pointer, so it runs only on a private display, as the build starts on Linux and the build machine is, never on
 * the screen of whoever uses the machine.
 */
class PenWindowTest {
    /** One pointer event as the interface had it. */
    private data class Had(val type: PointerEventType, val whose: PointerType, val pressure: Float, val samples: Int?)

    private fun <T> onAwt(block: () -> T): T {
        val done = java.util.concurrent.CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(HUNG_SECONDS, TimeUnit.SECONDS)
    }

    /** Opens a window, runs [test] with what its interface hears and a place in it on the screen; [pressed] runs at each press. */
    private fun withWindow(pressed: (java.awt.Window) -> Unit = {}, test: (had: MutableList<Had>, x: Int, y: Int, window: java.awt.Window) -> Unit) {
        val had = CopyOnWriteArrayList<Had>()
        lateinit var frame: java.awt.Window
        val window = onAwt {
            SceneWindow("pen test", java.awt.datatransfer.Clipboard("pen test")) {
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.first()
                                had += Had(event.type, change.type, change.pressure, samples(event))
                                if (event.type == PointerEventType.Press) pressed(frame)
                            }
                        }
                    },
                )
            }.also {
                frame = it.window
                it.window.isAlwaysOnTop = true
                it.show(java.awt.Rectangle(100, 100, 640, 480))
            }
        }
        try {
            onAwt { window.capture() }.get(HUNG_SECONDS, TimeUnit.SECONDS)
            val at = onAwt { window.canvas.locationOnScreen }
            val scale = onAwt { window.canvas.graphicsConfiguration.defaultTransform.scaleX }
            test(had, (at.x * scale).toInt() + 100, (at.y * scale).toInt() + 100, window.window)
        } finally {
            onAwt { window.close() }
        }
    }

    private fun waitFor(what: String, had: List<Had>, ready: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(HUNG_SECONDS)
        while (!ready()) {
            check(System.nanoTime() < end) { "no $what in $HUNG_SECONDS s; the interface had $had" }
            Thread.sleep(10)
        }
    }

    /** What follows the last thing waited for, were anything sent twice. */
    private fun settle() = Thread.sleep(300)

    private fun checkStroke(heard: List<Had>) {
        // As it is now: the interface may still hear of the pen as it goes.
        val had = heard.toList()
        val presses = had.filter { it.type == PointerEventType.Press }
        assertEquals(1, presses.size, "one press of one touch: $had")
        assertEquals(PointerType.Stylus, presses.single().whose)
        assertEquals(1, had.count { it.type == PointerEventType.Release }, "one release: $had")
        val stroke = had.subList(had.indexOfFirst { it.type == PointerEventType.Press }, had.indexOfFirst { it.type == PointerEventType.Release } + 1)
        assertTrue(stroke.all { it.whose == PointerType.Stylus }, "the stroke is a stylus's alone: $stroke")
        assertTrue(stroke.all { it.samples != null }, "each says every reading: $stroke")
    }

    /** The pen in the air, told of again and again, as a real one is: Windows takes one it hears no more of for gone. */
    private fun comes(pen: WindowsPen, had: List<Had>, x: Int, y: Int) = waitFor("pen in the air", had) {
        pen.say(x, y, touches = false)
        had.any { it.samples != null }
    }

    @Test
    fun aSyntheticPenDrawsOnWindows() {
        Assume.assumeTrue("Windows", System.getProperty("os.name").orEmpty().startsWith("Windows"))
        Assume.assumeTrue("a private display", System.getenv("TOOLKIT_PRIVATE_DISPLAY") == "1")
        WindowsPen().use { pen ->
            withWindow { had, x, y, _ ->
                comes(pen, had, x, y)
                pen.say(x, y, touches = true, pressure = 256)
                for (step in 1..10) {
                    pen.say(x + step * 5, y + step * 3, touches = true, pressure = 256 + step * 64)
                    Thread.sleep(8)
                }
                pen.say(x + 50, y + 30, touches = false)
                waitFor("release", had) { had.any { it.type == PointerEventType.Release } }
                settle()
                checkStroke(had)
                assertEquals(0.25f, had.first { it.type == PointerEventType.Press }.pressure)
                assertEquals(896 / 1024f, had.filter { it.whose == PointerType.Stylus }.maxOf { it.pressure })
            }
        }
    }

    /** A press on the tab bar's empty part has the system move the window, which it does by the mouse it makes of the pen. */
    @Test
    fun aSyntheticPenMovesAWindowByItsOwnTitleBarOnWindows() {
        Assume.assumeTrue("Windows", System.getProperty("os.name").orEmpty().startsWith("Windows"))
        Assume.assumeTrue("a private display", System.getenv("TOOLKIT_PRIVATE_DISPLAY") == "1")
        WindowsPen().use { pen ->
            withWindow(pressed = { toolkit.ui.CustomTitleBar.drag(it) }) { had, x, y, window ->
                assertTrue(onAwt { toolkit.ui.CustomTitleBar.install(window) })
                try {
                    val before = onAwt { window.location }
                    comes(pen, had, x, y)
                    pen.say(x, y, touches = true, pressure = 512)
                    waitFor("press", had) { had.any { it.type == PointerEventType.Press } }
                    // Held a while where it landed, still told of: Windows may press the mouse only as the pen moves.
                    repeat(40) {
                        pen.say(x, y, touches = true, pressure = 512)
                        Thread.sleep(16)
                    }
                    for (step in 1..20) {
                        pen.say(x + step * 5, y + step * 3, touches = true, pressure = 512)
                        Thread.sleep(16)
                    }
                    pen.say(x + 100, y + 60, touches = false)
                    waitFor("release", had) { had.any { it.type == PointerEventType.Release } }
                    settle()
                    val moved = onAwt { window.location }
                    assertTrue(moved.x - before.x > 50 && moved.y - before.y > 30, "moved from $before to $moved")
                    // The system's move is over: the next touch is a touch.
                    had.clear()
                    comes(pen, had, x + 100, y + 60)
                    pen.say(x + 100, y + 60, touches = true, pressure = 512)
                    waitFor("second press", had) { had.count { it.type == PointerEventType.Press } == 1 }
                    pen.say(x + 100, y + 60, touches = false)
                    waitFor("second release", had) { had.count { it.type == PointerEventType.Release } == 1 }
                } finally {
                    onAwt { toolkit.ui.CustomTitleBar.remove(window) }
                }
            }
        }
    }

    @Test
    fun aPenDrawsOnX11AndTheMouseStaysAMouse() {
        Assume.assumeTrue("X11", System.getProperty("os.name").orEmpty().startsWith("Linux") && System.getenv("DISPLAY") != null)
        Assume.assumeTrue("a private display", System.getenv("TOOLKIT_PRIVATE_DISPLAY") == "1")
        X11Pens.testPen = true
        try {
            withWindow { had, x, y, _ ->
                // The server tells of the pen from when it was asked to, on another thread.
                waitFor("pen in the air", had) {
                    X11Mouse.move(x, y)
                    X11Mouse.move(x + 1, y)
                    Thread.sleep(20)
                    had.any { it.samples != null }
                }
                X11Mouse.button(true)
                for (step in 1..10) X11Mouse.move(x + step * 5, y + step * 3)
                X11Mouse.button(false)
                waitFor("release", had) { had.any { it.type == PointerEventType.Release } }
                settle()
                checkStroke(had)
                X11Pens.testPen = false
                Thread.sleep(200)
                had.clear()
                X11Mouse.move(x, y)
                X11Mouse.button(true)
                X11Mouse.move(x + 20, y + 20)
                X11Mouse.button(false)
                waitFor("mouse's release", had) { had.any { it.type == PointerEventType.Release } }
                settle()
                assertTrue(had.all { it.whose == PointerType.Mouse && it.samples == null || it.type == PointerEventType.Exit }, "a mouse is a mouse: $had")
                assertEquals(1, had.count { it.type == PointerEventType.Press })
            }
        } finally {
            X11Pens.testPen = false
        }
    }

    private companion object {
        const val HUNG_SECONDS = 30L

        fun samples(event: androidx.compose.ui.input.pointer.PointerEvent): Int? =
            @OptIn(androidx.compose.ui.InternalComposeUiApi::class) (event.nativeEvent as? PenSamples)?.samples?.size
    }

    /** XTest's pointer. */
    private object X11Mouse {
        private val display = Xlib.openDisplay()
        private val library = LinuxLibrary("libXtst.so.6")
        private val motion = NativeFunction(library.getFunctionAddress("XTestFakeMotionEvent"), Type.INT, Type.POINTER, Type.INT, Type.INT, Type.INT, Type.ULONG)
        private val button = NativeFunction(library.getFunctionAddress("XTestFakeButtonEvent"), Type.INT, Type.POINTER, Type.UINT, Type.INT, Type.ULONG)
        private val sync = NativeFunction(Xlib.library.getFunctionAddress("XSync"), Type.INT, Type.POINTER, Type.INT)

        fun move(x: Int, y: Int) {
            motion.call(display, -1, x.toLong(), y.toLong(), 0)
            sync.call(display, 0)
        }

        fun button(down: Boolean) {
            button.call(display, 1, if (down) 1 else 0, 0)
            sync.call(display, 0)
        }
    }

    /** A pen of Windows' own making (CreateSyntheticPointerDevice, Windows 10 1809). */
    private class WindowsPen : AutoCloseable {
        private val user32 = LwjglSetup.ensure().let { Library.loadNative(PenWindowTest::class.java, "org.lwjgl", "user32") }
        private val create = NativeFunction(user32.getFunctionAddress("CreateSyntheticPointerDevice"), Type.POINTER, Type.INT, Type.UINT, Type.INT)
        private val inject = NativeFunction(user32.getFunctionAddress("InjectSyntheticPointerInput"), Type.INT, Type.POINTER, Type.POINTER, Type.UINT)
        private val device = create.call(PT_PEN, 1, FEEDBACK_NONE).also { check(it != 0L) { "Windows makes no synthetic pen" } }
        private val destroy = NativeFunction(user32.getFunctionAddress("DestroySyntheticPointerDevice"), Type.POINTER, Type.POINTER)
        private var touched = false

        override fun close() {
            destroy.call(device)
        }

        fun say(x: Int, y: Int, touches: Boolean, pressure: Int = 0) {
            // POINTER_TYPE_INFO: its type, then a POINTER_PEN_INFO.
            val typed = MemoryUtil.nmemCalloc(1, 8 + Win32Pens.INFO_SIZE.toLong() + 32)
            try {
                val info = typed + 8
                MemoryUtil.memPutInt(typed, PT_PEN.toInt())
                MemoryUtil.memPutInt(info, PT_PEN.toInt())
                val flags = IN_RANGE or (if (touches) IN_CONTACT else 0) or when {
                    touches && !touched -> DOWN
                    !touches && touched -> UP
                    else -> UPDATE
                }
                touched = touches
                MemoryUtil.memPutInt(info + 12, flags)
                MemoryUtil.memPutInt(info + 32, x)
                MemoryUtil.memPutInt(info + 36, y)
                MemoryUtil.memPutInt(info + 100, 1)
                MemoryUtil.memPutInt(info + 104, pressure)
                check(inject.call(device, typed, 1) != 0L) { "Windows took no synthetic pen's input" }
            } finally {
                MemoryUtil.nmemFree(typed)
            }
        }

        private companion object {
            const val PT_PEN = 3L
            const val FEEDBACK_NONE = 3L
            const val IN_RANGE = 0x2
            const val IN_CONTACT = 0x4
            const val DOWN = 0x10000
            const val UPDATE = 0x20000
            const val UP = 0x40000
        }
    }
}

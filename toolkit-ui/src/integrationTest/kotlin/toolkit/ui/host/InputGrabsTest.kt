package toolkit.ui.host

import org.junit.Assume
import org.lwjgl.system.linux.LinuxLibrary
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import toolkit.lwjgl.NativeFunction.Type.ULONG
import toolkit.lwjgl.Xlib
import toolkit.ui.OffScreen
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** On X11 (elsewhere it is skipped), another client's taking the keyboard or a click is told while the window keeps the focus. */
class InputGrabsTest {
    @Test
    fun aGrabIsToldOnceAndNoneAfterTheWatch() {
        Assume.assumeTrue("a private X display", OffScreen.privateDisplay && System.getProperty("os.name").orEmpty().startsWith("Linux"))
        LwjglSetup.ensure()
        fun x(name: String, vararg arguments: NativeFunction.Type) = NativeFunction(Xlib.library.getFunctionAddress(name), INT, *arguments)
        val map = x("XMapWindow", POINTER, ULONG)
        val focus = x("XSetInputFocus", POINTER, ULONG, INT, ULONG)
        val sync = x("XSync", POINTER, INT)
        val grab = x("XGrabKeyboard", POINTER, ULONG, INT, INT, INT, ULONG)
        val ungrab = x("XUngrabKeyboard", POINTER, ULONG)
        val pointer = x("XGrabPointer", POINTER, ULONG, INT, UINT, INT, INT, ULONG, ULONG, ULONG)
        val release = x("XUngrabPointer", POINTER, ULONG)
        val mine = Xlib.openDisplay()
        val other = Xlib.openDisplay()
        check(mine != 0L && other != 0L) { "no connection to ${System.getenv("DISPLAY")}" }
        val window = Xlib.createWindow(mine, Xlib.rootWindow(mine, Xlib.defaultScreen(mine)), 0, 0, 20, 20, 0, 0, Xlib.INPUT_OUTPUT, 0, 0, 0)
        try {
            map.call(mine, window)
            sync.call(mine, 0)
            // Mapped by the window manager, which the server refuses the keyboard before.
            Thread.sleep(500)
            focus.call(mine, window, 1, 0)
            sync.call(mine, 0)
            fun grabs() {
                grab.call(other, Xlib.rootWindow(other, Xlib.defaultScreen(other)), 0, 1, 1, 0)
                sync.call(other, 0)
            }
            val told = CountDownLatch(1)
            val pressed = CountDownLatch(1)
            val button = NativeFunction(LinuxLibrary("libXtst.so.6").getFunctionAddress("XTestFakeButtonEvent"), INT, POINTER, UINT, INT, ULONG)
            fun click() {
                for (down in listOf(1L, 0L)) button.call(other, 1, down, 0)
                sync.call(other, 0)
            }
            InputGrabs.watch({ pressed.countDown() }) { told.countDown() }.use {
                assertFalse(told.await(500, TimeUnit.MILLISECONDS), "nothing took it yet")
                // As a window manager has it that moves a window by Alt.
                pointer.call(other, Xlib.rootWindow(other, Xlib.defaultScreen(other)), 0, 4, 1, 1, 0, 0, 0)
                click()
                assertTrue(pressed.await(10, TimeUnit.SECONDS), "a press another client takes is told")
                release.call(other, 0)
                grabs()
                assertTrue(told.await(10, TimeUnit.SECONDS), "the grab is told")
            }
            ungrab.call(other, 0)
            sync.call(other, 0)
            val after = CountDownLatch(1)
            InputGrabs.watch({}) { after.countDown() }.close()
            grabs()
            assertFalse(after.await(500, TimeUnit.MILLISECONDS), "the watch was over")
            ungrab.call(other, 0)
            sync.call(other, 0)
            // Whichever window the pointer is in, as with no window manager.
            focus.call(mine, 1, 1, 0)
            sync.call(mine, 0)
            val following = CountDownLatch(1)
            InputGrabs.watch({}) { following.countDown() }.use {
                assertFalse(following.await(500, TimeUnit.MILLISECONDS), "nothing took it yet, with the keyboard where the pointer is")
                grabs()
                assertTrue(following.await(10, TimeUnit.SECONDS), "the grab is told, with the keyboard where the pointer is")
            }
        } finally {
            Xlib.closeDisplay(other)
            Xlib.destroyWindow(mine, window)
            Xlib.closeDisplay(mine)
        }
    }
}

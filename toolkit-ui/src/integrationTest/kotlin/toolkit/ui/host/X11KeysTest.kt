package toolkit.ui.host

import org.junit.Assume
import org.lwjgl.system.linux.X11
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.BYTE
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import toolkit.lwjgl.NativeFunction.Type.ULONG
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * On X11 (elsewhere it is skipped), a chord another client grabs on the root window is one the system keeps, and one
 * nobody grabs is not: as a window manager keeps Alt+Space for its window menu. Asking leaves both as they were.
 */
class X11KeysTest {
    @Test
    fun aChordAnotherClientGrabsIsHeldAndAFreeOneIsNot() {
        Assume.assumeTrue("an X server", System.getProperty("os.name").orEmpty().startsWith("Linux") && !System.getenv("DISPLAY").isNullOrEmpty())
        LwjglSetup.ensure()
        val xlib = X11.getLibrary()
        fun f(name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type) = NativeFunction(xlib.getFunctionAddress(name), returns, *arguments)
        val keycode = f("XKeysymToKeycode", BYTE, POINTER, ULONG)
        val grab = f("XGrabKey", INT, POINTER, INT, UINT, ULONG, INT, INT, INT)
        val ungrab = f("XUngrabKey", INT, POINTER, INT, UINT, ULONG)
        val sync = f("XSync", INT, POINTER, INT)
        // Chords no window manager binds: Ctrl+Shift+Alt and F9, or F10.
        val other = X11.XOpenDisplay(null as CharSequence?)
        check(other != 0L) { "no connection to ${System.getenv("DISPLAY")}" }
        try {
            val root = X11.XRootWindow(other, X11.XDefaultScreen(other))
            val f9 = keycode.call(other, 0xFFC6L) and 0xFF
            val all = 1L or 4L or 8L
            grab.call(other, f9, all, root, 0, 1, 1)
            sync.call(other, 0)
            val grabbed = SystemChord(KeyEvent.VK_F9, control = true, shift = true, alt = true)
            val free = SystemChord(KeyEvent.VK_F10, control = true, shift = true, alt = true)
            assertEquals(mapOf(grabbed to "the desktop"), X11Keys.held(listOf(grabbed, free)))
            assertEquals(mapOf(grabbed to "the desktop"), X11Keys.held(listOf(grabbed, free)), "asking took nothing and left nothing grabbed")
            ungrab.call(other, f9, all, root)
            sync.call(other, 0)
            assertEquals(emptyMap(), X11Keys.held(listOf(grabbed, free)), "let go, it is free")
        } finally {
            X11.XCloseDisplay(other)
        }
    }

    @Test
    fun openboxKeepsAltSpaceForItsWindowMenuAndLeavesCtrlSpace() {
        // The build's private display runs Openbox where it is installed, with its shipped keys: Alt+Space its window menu.
        val openbox = System.getenv("PATH").orEmpty().split(java.io.File.pathSeparator).any { java.io.File(it, "openbox").canExecute() }
        Assume.assumeTrue("a private display with Openbox", toolkit.ui.OffScreen.privateDisplay && openbox)
        val altSpace = SystemChord(KeyEvent.VK_SPACE, alt = true)
        val ctrlSpace = SystemChord(KeyEvent.VK_SPACE, control = true)
        assertEquals(mapOf(altSpace to "the desktop"), X11Keys.held(listOf(altSpace, ctrlSpace)))
    }
}

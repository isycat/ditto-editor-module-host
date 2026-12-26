package toolkit.ui.host

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.dp
import org.junit.Assume
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.windows.User32
import toolkit.lwjgl.NativeFunction
import toolkit.ui.CustomTitleBar
import toolkit.ui.OffScreen
import java.awt.EventQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * On Windows itself (elsewhere it is skipped), Alt+Space as Windows delivers it: WM_SYSKEYDOWN, posted to the window
 * that has the keyboard (AWT's focus proxy, the frame; no input sent to the system), then the WM_SYSCHAR the message
 * loop makes of it. A frame with its own title bar opens no window menu while Alt+Space runs a command
 * ([CustomTitleBar.keepsWindowMenuKey]), and opens it otherwise, which shows the check sees the menu (UX-05). Taking the
 * key in Java is not enough: AWT hands the character to the system whatever Java does with the press, as the window
 * here takes every space bar press. Off every screen, on the run's private desktop.
 */
class WindowsWindowMenuTest {
    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")

    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(30, TimeUnit.SECONDS)
    }

    private val user32 = lazy { User32.getLibrary() }
    private val threadOf = lazy { NativeFunction(user32.value.getFunctionAddress("GetWindowThreadProcessId"), NativeFunction.Type.UINT, NativeFunction.Type.POINTER, NativeFunction.Type.POINTER) }
    private val guiInfo = lazy { NativeFunction(user32.value.getFunctionAddress("GetGUIThreadInfo"), NativeFunction.Type.INT, NativeFunction.Type.UINT, NativeFunction.Type.POINTER) }

    /** The thread [thread]'s GUITHREADINFO: its flags and the window with the keyboard (hwndFocus), 0 for none. */
    private fun guiThread(thread: Long): Pair<Int, Long> = MemoryStack.stackPush().use { stack ->
        val info = stack.ncalloc(8, 1, GUI_THREAD_INFO_SIZE)
        MemoryUtil.memPutInt(info, GUI_THREAD_INFO_SIZE)
        if (guiInfo.value.call(thread, info) == 0L) 0 to 0L else MemoryUtil.memGetInt(info + 4) to MemoryUtil.memGetAddress(info + 16)
    }

    /** Whether [thread] is in a menu's loop: GUI_INMENUMODE or GUI_SYSTEMMENUMODE. */
    private fun inMenu(thread: Long): Boolean = guiThread(thread).first and (GUI_INMENUMODE or GUI_SYSTEMMENUMODE) != 0

    /** Posts Alt+Space's press to [to] and says whether a menu opened on [thread] within half a second, then shuts it. */
    private fun altSpaceOpensAMenu(to: Long, frame: Long, thread: Long): Boolean {
        // lParam: one press, the space bar's scan code, and the context bit (Alt held) that makes it a system key.
        val lParam = 1L or (SPACE_SCAN_CODE shl 16) or (1L shl 29)
        User32.PostMessage(null, to, WM_SYSKEYDOWN, VK_SPACE, lParam)
        return aMenuOpens(frame, thread)
    }

    /** Posts Alt's press and its letting go to [to], nothing between, and says as [altSpaceOpensAMenu] whether a menu opened. */
    private fun altOpensAMenu(to: Long, frame: Long, thread: Long): Boolean {
        val key = 1L or (ALT_SCAN_CODE shl 16)
        User32.PostMessage(null, to, WM_SYSKEYDOWN, VK_MENU, key or (1L shl 29))
        // Up (the top bit), and down before it.
        User32.PostMessage(null, to, WM_SYSKEYUP, VK_MENU, key or (1L shl 30) or (1L shl 31))
        return aMenuOpens(frame, thread)
    }

    private fun aMenuOpens(frame: Long, thread: Long): Boolean {
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500)
        while (System.nanoTime() < until) {
            if (inMenu(thread)) {
                // Ends the menu's loop, as clicking elsewhere would.
                User32.SendMessage(null, frame, WM_CANCELMODE, 0L, 0L)
                return true
            }
            Thread.onSpinWait()
        }
        return false
    }

    @Test
    fun altSpaceRunningACommandOpensNoWindowMenuAndOtherwiseOpensIt() {
        Assume.assumeTrue("Windows' window menu", windows)
        val keeping = AtomicBoolean(true)
        val keeps = CustomTitleBar.keepsWindowMenuKey
        // As the editor says while Alt+Space runs a command.
        CustomTitleBar.keepsWindowMenuKey = { keeping.get() }
        val heard = java.util.Collections.synchronizedList(ArrayList<String>())
        val window = onAwt {
            SceneWindow("window menu test", java.awt.datatransfer.Clipboard("window menu test")) {
                Box(Modifier.size(100.dp).background(Color.DarkGray))
            }.also {
                it.onPreviewKeyEvent = { event -> (event.key == Key.Spacebar).also { taken -> if (taken) heard += "press taken" } }
                it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 320, 240))
            }
        }
        try {
            onAwt {
                check(CustomTitleBar.install(window.window)) { "the caption did not come off" }
                window.window.toFront()
                window.canvas.requestFocus()
            }
            val frame = onAwt { NativeWindow.of(window.window) }
            val thread = threadOf.value.call(frame, 0L)
            val focused = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (System.nanoTime() < focused && guiThread(thread).second == 0L) Thread.sleep(10)
            // The window with the keyboard, as real keys go to it; the frame, AWT's focus proxy, where none has it yet.
            val to = guiThread(thread).second.takeIf { it != 0L } ?: frame
            val where = "posted to ${if (to == frame) "the frame" else "window $to"}"
            val kept = altSpaceOpensAMenu(to, frame, thread)
            val heardKept = heard.toList()
            heard.clear()
            keeping.set(false)
            val left = altSpaceOpensAMenu(to, frame, thread)
            val report = "$where; kept: menu $kept, heard $heardKept; left: menu $left, heard ${heard.toList()}"
            assertFalse(kept, "Alt+Space running a command opens no window menu ($report)")
            assertTrue(left, "Alt+Space running none opens the window menu, so the check sees one ($report)")
        } finally {
            onAwt {
                CustomTitleBar.remove(window.window)
                window.close()
            }
            CustomTitleBar.keepsWindowMenuKey = keeps
        }
    }

    @Test
    fun altAloneTakenByTheProgramOpensNoMenuAndOtherwiseOpensIt() {
        Assume.assumeTrue("Windows' window menu", windows)
        val taking = AtomicBoolean(true)
        val heard = java.util.Collections.synchronizedList(ArrayList<String>())
        // As the host's window takes its keys, before anything else hears them.
        val dispatcher = java.awt.KeyEventDispatcher { key ->
            heard += "${key.id} ${key.keyCode}"
            taking.get() && key.keyCode == java.awt.event.KeyEvent.VK_ALT
        }
        val window = onAwt {
            java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(dispatcher)
            SceneWindow("lone alt test", java.awt.datatransfer.Clipboard("lone alt test")) {
                Box(Modifier.size(100.dp).background(Color.DarkGray))
            }.also { it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 320, 240)) }
        }
        try {
            onAwt {
                check(CustomTitleBar.install(window.window)) { "the caption did not come off" }
                window.window.toFront()
                window.canvas.requestFocus()
            }
            val frame = onAwt { NativeWindow.of(window.window) }
            val thread = threadOf.value.call(frame, 0L)
            val focused = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (System.nanoTime() < focused && guiThread(thread).second == 0L) Thread.sleep(10)
            val to = guiThread(thread).second.takeIf { it != 0L } ?: frame
            val taken = altOpensAMenu(to, frame, thread)
            val heardTaken = heard.toList()
            heard.clear()
            taking.set(false)
            val left = altOpensAMenu(to, frame, thread)
            val report = "taken: menu $taken, heard $heardTaken; left: menu $left, heard ${heard.toList()}"
            assertFalse(taken, "Alt taken by the program opens no menu ($report)")
            assertTrue(left, "Alt left to the system opens the window menu, so the check sees one ($report)")
        } finally {
            onAwt {
                java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(dispatcher)
                CustomTitleBar.remove(window.window)
                window.close()
            }
        }
    }

    private companion object {
        const val WM_SYSKEYDOWN = 0x0104
        const val WM_SYSKEYUP = 0x0105
        const val WM_CANCELMODE = 0x001F
        const val VK_SPACE = 0x20L
        const val SPACE_SCAN_CODE = 0x39L
        const val VK_MENU = 0x12L
        const val ALT_SCAN_CODE = 0x38L
        const val GUI_INMENUMODE = 0x4
        const val GUI_SYSTEMMENUMODE = 0x8

        /** GUITHREADINFO on 64-bit Windows: cbSize, flags, then hwndActive and hwndFocus (at 16), four more handles, a RECT. */
        const val GUI_THREAD_INFO_SIZE = 72
    }
}

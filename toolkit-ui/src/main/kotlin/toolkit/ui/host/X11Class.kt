package toolkit.ui.host

import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil.NULL
import org.lwjgl.system.MemoryUtil.memAddress
import org.lwjgl.system.MemoryUtil.memGetAddress
import org.lwjgl.system.linux.X11

/**
 * A window's class on X11 (WM_CLASS), which Linux desktops group windows by in their docks and taskbars and match to the
 * app's desktop entry (its StartupWMClass): Linux's counterpart of Windows' app id ([TaskbarEntry]). Set on the
 * window's top-level X window before it is mapped, as window managers read it then; through a connection of its own to
 * the X server, never AWT's.
 */
internal object X11Class {
    private class Calls {
        val display: Long = X11.XOpenDisplay(null as CharSequence?)
        private val library = X11.getLibrary()
        val setClassHint = library.getFunctionAddress("XSetClassHint")
        val queryTree = library.getFunctionAddress("XQueryTree")
        val free = library.getFunctionAddress("XFree")
        val flush = library.getFunctionAddress("XFlush")
        val getClassHint = library.getFunctionAddress("XGetClassHint")
        val usable get() = display != NULL && setClassHint != NULL && queryTree != NULL && free != NULL && flush != NULL && getClassHint != NULL
    }

    private val calls: Calls? by lazy { runCatching { Calls().takeIf { it.usable } }.getOrNull() }

    /** Gives [window]'s top-level X window the class [name]; whether it could. On AWT's event thread, once it is displayable. */
    fun set(window: java.awt.Window, name: String): Boolean {
        val calls = calls ?: return false
        val shell = topLevel(calls, runCatching { NativeWindow.of(window) }.getOrNull() ?: return false) ?: return false
        MemoryStack.stackPush().use { stack ->
            // XClassHint: res_name, then res_class; the same for both, as the desktop entry names one.
            val text = memAddress(stack.UTF8(name))
            val hint = stack.mallocPointer(2).put(0, text).put(1, text)
            JNI.callPPPI(calls.display, shell, memAddress(hint), calls.setClassHint)
        }
        JNI.callPI(calls.display, calls.flush)
        return true
    }

    /** [window]'s class as the X server holds it (res_class), for tests; null if it has none or cannot be read. */
    internal fun read(window: java.awt.Window): String? {
        val calls = calls ?: return null
        val shell = topLevel(calls, runCatching { NativeWindow.of(window) }.getOrNull() ?: return null) ?: return null
        return MemoryStack.stackPush().use { stack ->
            val hint = stack.callocPointer(2)
            if (JNI.callPPPI(calls.display, shell, memAddress(hint), calls.getClassHint) == 0) return@use null
            val name = hint.get(0)
            val type = hint.get(1)
            val read = if (type != NULL) org.lwjgl.system.MemoryUtil.memUTF8(type) else null
            if (name != NULL) JNI.callPI(name, calls.free)
            if (type != NULL) JNI.callPI(type, calls.free)
            read
        }
    }

    /**
     * The top-level X window holding [window], AWT's drawing window inside a frame: the last before the root, going up.
     * Before the window manager takes the window in, that is AWT's own shell window, which carries the class.
     */
    private fun topLevel(calls: Calls, window: Long): Long? = MemoryStack.stackPush().use { stack ->
        val root = stack.mallocPointer(1)
        val parent = stack.mallocPointer(1)
        val children = stack.mallocPointer(1)
        val count = stack.mallocInt(1)
        var at = window
        repeat(MAX_DEPTH) {
            if (JNI.callPPPPPPI(calls.display, at, memAddress(root), memAddress(parent), memAddress(children), memAddress(count), calls.queryTree) == 0) return null
            memGetAddress(memAddress(children)).takeIf { it != NULL }?.let { JNI.callPI(it, calls.free) }
            if (parent.get(0) == root.get(0) || parent.get(0) == NULL) return at
            at = parent.get(0)
        }
        null
    }

    private const val MAX_DEPTH = 16
}

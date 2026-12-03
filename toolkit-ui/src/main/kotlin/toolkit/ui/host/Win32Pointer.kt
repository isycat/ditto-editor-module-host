package toolkit.ui.host

import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.windows.RECT
import org.lwjgl.system.windows.User32
import org.lwjgl.system.windows.WindowProc
import toolkit.lwjgl.LwjglSetup
import java.awt.Component
import java.awt.Rectangle

/**
 * Windows' pointer ([PointerSystem]): windows' rectangles as the system gives them (GetWindowRect), the pointer moved
 * there (SetCursorPos) and confined (ClipCursor), and the mouse's raw input (WM_INPUT) taken through the window's own
 * procedure. The system frees a confined pointer as another window comes in front; an editor that ends holding it
 * frees it too.
 */
internal object Win32Pointer : PointerSystem {
    override fun screenPixels(component: Component): Rectangle? {
        if (!component.isShowing) return null
        val window = runCatching { NativeWindow.of(component) }.getOrNull()?.takeIf { it != 0L } ?: return null
        return MemoryStack.stackPush().use { stack ->
            val rect = RECT.malloc(stack)
            if (!User32.GetWindowRect(null, window, rect)) null
            else Rectangle(rect.left(), rect.top(), rect.right() - rect.left(), rect.bottom() - rect.top())
        }
    }

    override fun moveTo(x: Int, y: Int): Boolean = User32.SetCursorPos(x, y)

    override fun confine(area: Rectangle): Boolean = MemoryStack.stackPush().use { stack ->
        val rect = RECT.malloc(stack).left(area.x).top(area.y).right(area.x + area.width).bottom(area.y + area.height)
        freeOnExit()
        User32.ClipCursor(rect)
    }

    override fun free() {
        User32.ClipCursor(null)
    }

    private var freesOnExit = false

    /** The confinement is the system's, not the program's: one that ends holding it lets it go. */
    private fun freeOnExit() {
        if (freesOnExit) return
        freesOnExit = true
        Runtime.getRuntime().addShutdownHook(Thread({ User32.ClipCursor(null) }, "pointer free"))
    }

    override fun rawMotion(component: Component, take: (dx: Int, dy: Int) -> Unit): AutoCloseable? {
        if (registerRawInputDevices == 0L || getRawInputData == 0L) return null
        val hwnd = runCatching { NativeWindow.of(component) }.getOrNull()?.takeIf { it != 0L } ?: return null
        return RawInput(hwnd, take).takeIf { it.start() }
    }

    /** The mouse's raw input to [hwnd], through its procedure, while started. */
    private class RawInput(private val hwnd: Long, private val take: (dx: Int, dy: Int) -> Unit) : AutoCloseable {
        private var previous = 0L
        private var procedure: WindowProc? = null

        /** Where the last absolute move put the pointer, in screen pixels, as remote desktops and robots report it; none yet. */
        private var lastAbsoluteX = Int.MIN_VALUE
        private var lastAbsoluteY = 0

        fun start(): Boolean {
            val before = User32.GetWindowLongPtr(null, hwnd, GWLP_WNDPROC)
            if (before == 0L) return false
            val ours = WindowProc.create { handle, message, wParam, lParam ->
                if (message == WM_INPUT) read(lParam)
                User32.nCallWindowProc(before, handle, message, wParam, lParam)
            }
            User32.SetWindowLongPtr(null, hwnd, GWLP_WNDPROC, ours.address())
            previous = before
            procedure = ours
            if (!register(hwnd, flags = 0)) {
                close()
                return false
            }
            return true
        }

        override fun close() {
            val ours = procedure ?: return
            register(0L, flags = RIDEV_REMOVE)
            // Ours is taken out only if nothing put another in front of it since; otherwise it stays, passing everything on.
            if (User32.GetWindowLongPtr(null, hwnd, GWLP_WNDPROC) == ours.address()) {
                User32.SetWindowLongPtr(null, hwnd, GWLP_WNDPROC, previous)
                ours.free()
            }
            procedure = null
        }

        /** Registers the mouse's raw input for [hwnd], or removes it, as [flags] says. */
        private fun register(hwnd: Long, flags: Int): Boolean = MemoryStack.stackPush().use { stack ->
            // RAWINPUTDEVICE: usUsagePage, usUsage, dwFlags, hwndTarget.
            val device = stack.ncalloc(8, 1, RAWINPUTDEVICE_SIZE)
            MemoryUtil.memPutShort(device, USAGE_PAGE_GENERIC)
            MemoryUtil.memPutShort(device + 2, USAGE_MOUSE)
            MemoryUtil.memPutInt(device + 4, flags)
            MemoryUtil.memPutAddress(device + 8, hwnd)
            JNI.callPI(device, 1, RAWINPUTDEVICE_SIZE, registerRawInputDevices) != 0
        }

        /** Reads one WM_INPUT's motion, on the window's thread. */
        private fun read(input: Long) {
            MemoryStack.stackPush().use { stack ->
                val size = stack.ints(RAWINPUT_SIZE)
                val data = stack.ncalloc(8, 1, RAWINPUT_SIZE)
                val read = JNI.callPPPI(input, RID_INPUT, data, MemoryUtil.memAddress(size), RAWINPUTHEADER_SIZE, getRawInputData)
                if (read <= 0 || MemoryUtil.memGetInt(data) != RIM_TYPEMOUSE) return
                val mouse = data + RAWINPUTHEADER_SIZE
                val flags = MemoryUtil.memGetShort(mouse).toInt() and 0xFFFF
                val x = MemoryUtil.memGetInt(mouse + 12)
                val y = MemoryUtil.memGetInt(mouse + 16)
                var dx = x
                var dy = y
                if (flags and MOUSE_MOVE_ABSOLUTE != 0) {
                    // Where the pointer is, out of 65535 across the screen or the whole desktop: its move from the last.
                    val virtual = flags and MOUSE_VIRTUAL_DESKTOP != 0
                    val left = if (virtual) User32.GetSystemMetrics(SM_XVIRTUALSCREEN) else 0
                    val top = if (virtual) User32.GetSystemMetrics(SM_YVIRTUALSCREEN) else 0
                    val width = User32.GetSystemMetrics(if (virtual) SM_CXVIRTUALSCREEN else SM_CXSCREEN)
                    val height = User32.GetSystemMetrics(if (virtual) SM_CYVIRTUALSCREEN else SM_CYSCREEN)
                    val atX = left + (x.toLong() * width / 65535).toInt()
                    val atY = top + (y.toLong() * height / 65535).toInt()
                    if (lastAbsoluteX == Int.MIN_VALUE) {
                        dx = 0
                        dy = 0
                    } else {
                        dx = atX - lastAbsoluteX
                        dy = atY - lastAbsoluteY
                    }
                    lastAbsoluteX = atX
                    lastAbsoluteY = atY
                }
                if (dx != 0 || dy != 0) take(dx, dy)
            }
        }
    }

    private const val GWLP_WNDPROC = -4
    private const val WM_INPUT = 0x00FF
    private const val RID_INPUT = 0x10000003
    private const val RIM_TYPEMOUSE = 0
    private const val RIDEV_REMOVE = 0x00000001
    private const val MOUSE_MOVE_ABSOLUTE = 0x01
    private const val MOUSE_VIRTUAL_DESKTOP = 0x02
    private const val SM_CXSCREEN = 0
    private const val SM_CYSCREEN = 1
    private const val SM_XVIRTUALSCREEN = 76
    private const val SM_YVIRTUALSCREEN = 77
    private const val SM_CXVIRTUALSCREEN = 78
    private const val SM_CYVIRTUALSCREEN = 79
    private const val USAGE_PAGE_GENERIC: Short = 0x01
    private const val USAGE_MOUSE: Short = 0x02

    /** RAWINPUTDEVICE, RAWINPUTHEADER and RAWINPUT as a 64-bit process lays them out. */
    private const val RAWINPUTDEVICE_SIZE = 16
    private const val RAWINPUTHEADER_SIZE = 24
    private const val RAWINPUT_SIZE = 48

    private val registerRawInputDevices: Long by lazy { function("RegisterRawInputDevices") }
    private val getRawInputData: Long by lazy { function("GetRawInputData") }

    private fun function(name: String): Long = runCatching {
        LwjglSetup.ensure()
        org.lwjgl.system.Library.loadNative(Win32Pointer::class.java, "org.lwjgl", "user32").getFunctionAddress(name)
    }.getOrDefault(0L)
}

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import kotlinx.cinterop.*
import platform.windows.*

internal actual val systemPointer: SystemPointer get() = Win32Pointer

/**
 * Windows': the pointer hidden (ShowCursor) and confined to the pixel it rests on (ClipCursor), and the mouse's raw input
 * (WM_INPUT) read in the window's own procedure, as toolkit.ui.host.Win32Pointer does for the JVM. A window is wrapped the
 * first time its pointer is held and stays so until it closes, as its procedure may be wrapped again after.
 */
internal object Win32Pointer : SystemPointer {
    /** The windows wrapped, by handle, with the procedure each had. */
    private val wrapped = HashMap<Long, WNDPROC>()

    private var hold: SystemHold? = null
    private var holder: HWND? = null

    /** The one pixel the pointer rests on, left and top. */
    private var restX = 0
    private var restY = 0

    /** Where the last absolute report put the pointer, as remote desktops and virtual machines give it; null before one. */
    private var last: Pair<Double, Double>? = null

    override fun contentOnScreen(window: Long): IntRect? = window.toCPointer<HWND__>()?.let(::content)

    private fun content(window: HWND): IntRect? = memScoped {
        val rect = alloc<RECT>()
        val corner = alloc<POINT>()
        if (GetClientRect(window, rect.ptr) == 0 || ClientToScreen(window, corner.ptr) == 0) return null
        IntRect(corner.x, corner.y, corner.x + rect.right, corner.y + rect.bottom)
    }

    override fun pointer(): IntOffset? = memScoped {
        val point = alloc<POINT>()
        if (GetCursorPos(point.ptr) == 0) null else IntOffset(point.x, point.y)
    }

    override fun pixels(window: Long): Double = 1.0

    override fun hold(window: Long, at: Offset?, hold: SystemHold): (() -> Unit)? {
        val hwnd = window.toCPointer<HWND__>() ?: return null
        if (IsIconic(hwnd) != 0 || !hasKeyboard(hwnd)) return null
        // Another window's of this program.
        this.hold?.lost()
        val area = content(hwnd)?.takeIf { it.width > 0 && it.height > 0 } ?: return null
        val home = pointer() ?: return null
        if (!wrap(hwnd) || !register(hwnd, 0)) return null
        val rest = area.rest(at, home)
        restX = rest.x
        restY = rest.y
        last = null
        this.hold = hold
        holder = hwnd
        ShowCursor(0)
        if (rest != home) SetCursorPos(restX, restY)
        confine()
        return {
            this.hold = null
            holder = null
            register(null, RIDEV_REMOVE)
            ClipCursor(null)
            SetCursorPos(home.x, home.y)
            ShowCursor(1)
        }
    }

    /** Whether [window] has the keyboard, or takes it with the press that is under way. */
    private fun hasKeyboard(window: HWND): Boolean {
        if (GetForegroundWindow() == window) return true
        val pressed = listOf(VK_LBUTTON, VK_RBUTTON, VK_MBUTTON).any { GetAsyncKeyState(it).toInt() and 0x8000 != 0 }
        return pressed && SetForegroundWindow(window) != 0 && GetForegroundWindow() == window
    }

    private fun confine() = memScoped {
        val rect = alloc<RECT>()
        // Windows frees it of its own accord, as when a window's place changes.
        if (GetClipCursor(rect.ptr) != 0 && rect.left == restX && rect.top == restY && rect.right == restX + 1 && rect.bottom == restY + 1) return@memScoped
        rect.left = restX
        rect.top = restY
        rect.right = restX + 1
        rect.bottom = restY + 1
        ClipCursor(rect.ptr)
    }

    private fun wrap(window: HWND): Boolean {
        val key = window.rawValue.toLong()
        if (key in wrapped) return true
        val old = SetWindowLongPtrW(window, GWLP_WNDPROC, staticCFunction(::pointerProcedure).rawValue.toLong())
        wrapped[key] = old.toCPointer() ?: return false
        return true
    }

    /** Has the mouse's raw input come to [window], or no more, as [flags] says. */
    private fun register(window: HWND?, flags: Int): Boolean = memScoped {
        val device = alloc<RAWINPUTDEVICE>()
        device.usUsagePage = 1u
        device.usUsage = 2u
        device.dwFlags = flags.toUInt()
        device.hwndTarget = window
        RegisterRawInputDevices(device.ptr, 1u, sizeOf<RAWINPUTDEVICE>().toUInt()) != 0
    }

    fun handle(window: HWND?, message: UINT, wParam: WPARAM, lParam: LPARAM): LRESULT {
        val key = window.rawValue.toLong()
        val old = wrapped[key] ?: return DefWindowProcW(window, message, wParam, lParam)
        when (message.toInt()) {
            WM_INPUT -> if (window == holder) read(lParam)
            WM_KILLFOCUS, WM_DESTROY -> if (window == holder) hold?.lost()
            WM_SHOWWINDOW -> if (window == holder && wParam == 0uL) hold?.lost()
            WM_NCDESTROY -> wrapped.remove(key)
        }
        return CallWindowProcW(old, window, message, wParam, lParam)
    }

    /** Reads one report of the mouse's. */
    private fun read(input: LPARAM) = memScoped {
        val size = alloc<UIntVar>()
        size.value = RAWINPUT_SIZE.toUInt()
        val data = allocArray<LongVar>(RAWINPUT_SIZE / 8).reinterpret<ByteVar>()
        val got = GetRawInputData(input.toCPointer(), RID_INPUT.toUInt(), data, size.ptr, RAWINPUTHEADER_SIZE.toUInt())
        fun int(offset: Int) = (data + offset)!!.reinterpret<IntVar>().pointed.value
        // RAWINPUTHEADER's dwType; then RAWMOUSE's usFlags, lLastX and lLastY.
        if (got.toInt() <= 0 || int(0) != RIM_TYPEMOUSE) return@memScoped
        val flags = int(RAWINPUTHEADER_SIZE) and 0xffff
        val x = int(RAWINPUTHEADER_SIZE + 12)
        val y = int(RAWINPUTHEADER_SIZE + 16)
        confine()
        if (flags and MOUSE_MOVE_ABSOLUTE == 0) {
            hold?.moved(x.toDouble(), y.toDouble())
            return@memScoped
        }
        // Where the pointer would be, out of 65535 across the screen or the whole desktop: its way from the last.
        val desktop = flags and MOUSE_VIRTUAL_DESKTOP != 0
        val at = x / 65535.0 * GetSystemMetrics(if (desktop) SM_CXVIRTUALSCREEN else SM_CXSCREEN) to
            y / 65535.0 * GetSystemMetrics(if (desktop) SM_CYVIRTUALSCREEN else SM_CYSCREEN)
        last?.let { hold?.moved(at.first - it.first, at.second - it.second) }
        last = at
    }

    private const val RAWINPUTHEADER_SIZE = 24
    private const val RAWINPUT_SIZE = 48
    private const val MOUSE_MOVE_ABSOLUTE = 1
    private const val MOUSE_VIRTUAL_DESKTOP = 2
}

private fun pointerProcedure(window: HWND?, message: UINT, wParam: WPARAM, lParam: LPARAM): LRESULT = Win32Pointer.handle(window, message, wParam, lParam)

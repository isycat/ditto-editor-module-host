@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.unit.IntOffset
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cValue
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKStringFromUtf16
import platform.windows.CURSORINFO
import platform.windows.GA_ROOT
import platform.windows.GetAncestor
import platform.windows.GetClassNameW
import platform.windows.GetCursor
import platform.windows.GetCursorInfo
import platform.windows.GetCursorPos
import platform.windows.GetWindowTextW
import platform.windows.HWND
import platform.windows.HWND_TOPMOST
import platform.windows.IDC_SIZENS
import platform.windows.IDC_SIZEWE
import platform.windows.LoadCursorW
import platform.windows.MOUSEEVENTF_LEFTDOWN
import platform.windows.MOUSEEVENTF_LEFTUP
import platform.windows.MOUSEEVENTF_MOVE
import platform.windows.MOUSEEVENTF_RIGHTDOWN
import platform.windows.MOUSEEVENTF_RIGHTUP
import platform.windows.POINT
import platform.windows.SWP_NOACTIVATE
import platform.windows.SWP_NOMOVE
import platform.windows.SWP_NOSIZE
import platform.windows.SetCursorPos
import platform.windows.SetWindowPos
import platform.windows.WindowFromPoint
import platform.windows.mouse_event

internal actual object TestMouse {
    actual fun move(dx: Int, dy: Int) = mouse_event(MOUSEEVENTF_MOVE.convert(), dx.toUInt(), dy.toUInt(), 0u, 0u)

    actual fun right(down: Boolean) = mouse_event((if (down) MOUSEEVENTF_RIGHTDOWN else MOUSEEVENTF_RIGHTUP).convert(), 0u, 0u, 0u, 0u)

    actual fun left(down: Boolean) = mouse_event((if (down) MOUSEEVENTF_LEFTDOWN else MOUSEEVENTF_LEFTUP).convert(), 0u, 0u, 0u, 0u)

    actual fun drag(to: IntOffset) = put(to)

    actual fun put(at: IntOffset) {
        SetCursorPos(at.x, at.y)
    }

    actual fun pointer(): IntOffset = memScoped {
        val point = alloc<POINT>()
        GetCursorPos(point.ptr)
        IntOffset(point.x, point.y)
    }

    actual fun overOthers(at: IntOffset): String? = memScoped {
        val own: HWND = NativeDesktop.mainParent().toCPointer() ?: return null
        val point = cValue<POINT> { x = at.x; y = at.y }
        val there = GetAncestor(WindowFromPoint(point), GA_ROOT.convert())
        SetWindowPos(own, HWND_TOPMOST, 0, 0, 0, 0, (SWP_NOSIZE or SWP_NOMOVE or SWP_NOACTIVATE).toUInt())
        if (there == own) return null
        val text = allocArray<UShortVar>(256)
        GetClassNameW(there, text, 256)
        val name = text.toKStringFromUtf16()
        GetWindowTextW(there, text, 256)
        "$name \"${text.toKStringFromUtf16()}\""
    }

    private var said = ""

    actual fun sizes(): PointerSizes? = memScoped {
        val info = alloc<CURSORINFO>()
        info.cbSize = sizeOf<CURSORINFO>().convert()
        val told = GetCursorInfo(info.ptr) != 0
        val across = LoadCursorW(null, IDC_SIZEWE)
        val upDown = LoadCursorW(null, IDC_SIZENS)
        // What the window set last, on its own thread, where this runs; what the system shows may be a picture of it for the display's scaling.
        val set = GetCursor()
        "pointer: told $told, flags ${info.flags}, shown ${info.hCursor}, set $set, across $across, up and down $upDown".let { if (it != said) println(it); said = it }
        when {
            set == across || info.hCursor == across -> PointerSizes.ACROSS
            set == upDown || info.hCursor == upDown -> PointerSizes.UP_DOWN
            else -> PointerSizes.OTHER
        }
    }

    actual fun seen(): Boolean? = memScoped {
        val info = alloc<CURSORINFO>()
        info.cbSize = sizeOf<CURSORINFO>().convert()
        // CURSOR_SUPPRESSED (2): not drawn as a pen or a finger came last, whatever the program asked; CURSOR_SHOWING is 1.
        if (GetCursorInfo(info.ptr) == 0 || info.flags and 2u != 0u) null else info.flags and 1u != 0u
    }

    actual fun keyboardAway(): Boolean = false
}

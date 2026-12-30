@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.cinterop.*
import platform.windows.*
import toolkit.ui.WindowControls

/**
 * A window's caption taken off, its frame kept, so its tab bar stands in the title bar's place, as the JVM host's
 * windows on Windows (toolkit.ui.CustomTitleBar): its procedure wrapped to measure the frame without the caption
 * (WM_NCCALCSIZE) and to give the client area's top the window's top resize edge (WM_NCHITTEST). The system's move and
 * the window's buttons are posted to it, so they run from the event loop, never inside the press that asks for them,
 * whose handling their own message loops would enter again.
 */
internal class Win32TitleBar private constructor(private val hwnd: HWND) : WindowControls {
    /** Whether a pen or a finger touches the window: a move may wait for the button as long as it does. */
    private var touched = false
    private var previous: WNDPROC? = null

    /** A [TOGGLE] asked during a press: run once the window lets the pointer go. */
    private var toggleAfterPress = false

    override var maximised: Boolean by mutableStateOf(false)
        private set

    private var firstPainted: (() -> Unit)? = null

    /** Whether the caption is off: the system's stands on a window only wrapped ([wrap]). */
    private var own = false

    /** Where the bar's maximise button is, in the window's pixels. */
    private var maximiseButton: Rect? = null

    /** The pointer is on the maximise button, which the system then takes for a part of the frame: its messages are the frame's. */
    private var overMaximise = false

    override val offersPlaces: Boolean get() = windows11

    override fun maximiseButtonAt(area: Rect?) {
        maximiseButton = area
    }

    override fun minimise() {
        PostMessageW(hwnd, WM_SYSCOMMAND.toUInt(), SC_MINIMIZE.toULong(), 0)
    }

    override fun toggleMaximised() {
        PostMessageW(hwnd, TOGGLE.toUInt(), 0u, 0)
    }

    override fun move() {
        // The system's move follows its own pointer, which a staged press is not of.
        if (StagedHand.on) return
        PostMessageW(hwnd, DRAG.toUInt(), HTCAPTION.toULong(), 0)
    }

    /**
     * The system's move loop took the button's release: the window got the press, and never the release, so the
     * interface still holds the button down and its next press, the first click of the next double click, reads as no
     * press at all. The release is given it, from where the pointer is, as the system gives one without a loop; where
     * the button is still down (the move was cancelled with Esc) the real release is still to come.
     */
    private fun releaseAfterMove(window: HWND) {
        val buttonDown = (GetAsyncKeyState(VK_LBUTTON).toInt() and 0x8000) != 0
        val client = memScoped {
            val point = alloc<POINT>()
            if (GetCursorPos(point.ptr) == 0 || ScreenToClient(window, point.ptr) == 0) null else point.x to point.y
        }
        val at = releaseAt(buttonDown, client?.first, client?.second) ?: return
        PostMessageW(window, WM_LBUTTONUP.toUInt(), 0u, at)
    }

    private fun handle(window: HWND, message: UINT, wParam: WPARAM, lParam: LPARAM): LRESULT {
        val old = previous
        when (message.toInt()) {
            WM_NCCALCSIZE -> if (own && wParam != 0uL) {
                // The frame as the system measures it, but for the caption: the client area runs to the window's top,
                // and when maximised, which puts the frame past the screen's edges, from just inside it.
                val rect = lParam.toCPointer<RECT>()!!.pointed
                val left = rect.left
                val top = rect.top
                val result = CallWindowProcW(old, window, message, wParam, lParam)
                val frame = rect.left - left
                rect.top = top + if (IsZoomed(window) != 0) frame else 0
                return result
            }
            WM_NCHITTEST -> if (own) {
                // The frame's own sides and bottom stay the system's; along the client area's top, the top edge.
                val result = CallWindowProcW(old, window, message, wParam, lParam)
                if (result != HTCLIENT.toLong()) return result
                return (topEdge(window, lParam) ?: if (onMaximise(window, lParam)) HTMAXBUTTON else HTCLIENT).toLong()
            }
            // The maximise button is the system's by its place alone, for which Windows 11 shows its snap layouts there. What
            // the pointer does on it is still told to the interface, which draws the button and takes its click.
            WM_NCMOUSEMOVE -> if (own && wParam.toInt() == HTMAXBUTTON) {
                overMaximise = true
                CallWindowProcW(old, window, WM_MOUSEMOVE.toUInt(), 0u, inClient(window, lParam))
                // After the interface's own, which asks for the client area's.
                track(window, TME_LEAVE or TME_NONCLIENT)
            } else if (overMaximise) {
                leftMaximise(window)
            }
            WM_NCLBUTTONDOWN, WM_NCLBUTTONDBLCLK -> if (own && wParam.toInt() == HTMAXBUTTON) {
                return handle(window, WM_LBUTTONDOWN.toUInt(), MK_LBUTTON.toULong(), inClient(window, lParam))
            }
            WM_NCLBUTTONUP -> if (own && wParam.toInt() == HTMAXBUTTON) {
                return handle(window, WM_LBUTTONUP.toUInt(), 0u, inClient(window, lParam))
            }
            // The client area's, at once, as the pointer is on the button: the interface would take it for gone.
            WM_MOUSELEAVE -> if (overMaximise) return 0
            WM_NCMOUSELEAVE -> if (overMaximise && GetCapture() != window) leftMaximise(window)
            // Back from the button. A press on it holds the pointer: until its release it is still there.
            WM_MOUSEMOVE -> if (overMaximise && GetCapture() != window) {
                overMaximise = false
                track(window, TME_LEAVE)
            }
            WM_LBUTTONDOWN, WM_RBUTTONDOWN, WM_MBUTTONDOWN, WM_XBUTTONDOWN -> if (GetFocus() != window) {
                // Reclaim Win32 keyboard focus from any embedded child HWND when clicking the host window's own chrome.
                SetFocus(window)
            }
            WM_SIZE -> if (wParam.toInt() != SIZE_MINIMIZED) maximised = wParam.toInt() == SIZE_MAXIMIZED
            // The system does nothing with a maximise or restore while the window holds the pointer, as it does from a
            // press until its release: a double-click's second press asks during its press, so it runs after it.
            TOGGLE -> {
                if (GetCapture() == window) {
                    toggleAfterPress = true
                } else {
                    val command = if (IsZoomed(window) != 0) SC_RESTORE else SC_MAXIMIZE
                    DefWindowProcW(window, WM_SYSCOMMAND.toUInt(), command.toULong(), 0)
                }
                return 0
            }
            WM_CAPTURECHANGED -> if (toggleAfterPress) {
                toggleAfterPress = false
                PostMessageW(window, TOGGLE.toUInt(), 0u, 0)
            }
            WM_PAINT -> firstPainted?.let {
                firstPainted = null
                it()
            }
            WM_POINTERDOWN -> touched = true
            WM_POINTERUP, WM_POINTERLEAVE -> touched = false
            WM_TIMER -> if (wParam == DRAG_TIMER) {
                KillTimer(window, DRAG_TIMER)
                PostMessageW(window, DRAG.toUInt(), HTCAPTION.toULong(), 0)
                return 0
            }
            DRAG -> {
                if (GetKeyState(VK_LBUTTON) >= 0) {
                    if (touched) SetTimer(window, DRAG_TIMER, DRAG_TRY_MS.toUInt(), null)
                    return 0
                }
                ReleaseCapture()
                val cursor = nativeHeap.alloc<POINT>()
                GetCursorPos(cursor.ptr)
                val at = ((cursor.y.toLong() and 0xFFFF) shl 16) or (cursor.x.toLong() and 0xFFFF)
                nativeHeap.free(cursor)
                val result = DefWindowProcW(window, WM_NCLBUTTONDOWN.toUInt(), wParam, at)
                releaseAfterMove(window)
                return result
            }
        }
        return CallWindowProcW(old, window, message, wParam, lParam)
    }

    /** What the system takes the screen point in a WM_NCHITTEST's [lParam] to be along the client area's top: a resize edge, or null. */
    /** The pointer is off the maximise button: beside it in the client area, whose move may have come before this, or gone from there too. */
    private fun leftMaximise(window: HWND) {
        overMaximise = false
        val at = clientPointer(window)
        if (at == null) {
            CallWindowProcW(previous, window, WM_MOUSELEAVE.toUInt(), 0u, 0)
        } else {
            CallWindowProcW(previous, window, WM_MOUSEMOVE.toUInt(), 0u, at)
            track(window, TME_LEAVE)
        }
    }

    /** Has the system tell once the pointer leaves the area of [window] that [flags] names. */
    private fun track(window: HWND, flags: Int) = memScoped {
        val asked = alloc<TRACKMOUSEEVENT>()
        asked.cbSize = sizeOf<TRACKMOUSEEVENT>().convert()
        asked.dwFlags = flags.toUInt()
        asked.hwndTrack = window
        TrackMouseEvent(asked.ptr)
    }

    /** Where the pointer is in [window]'s client area, as its messages hold it; null where it is not on that. */
    private fun clientPointer(window: HWND): LPARAM? = memScoped {
        val point = alloc<POINT>()
        if (GetCursorPos(point.ptr) == 0 || WindowFromPoint(point.readValue()) != window) return null
        val at = ((point.y.toLong() and 0xFFFF) shl 16) or (point.x.toLong() and 0xFFFF)
        if (SendMessageW(window, WM_NCHITTEST.toUInt(), 0u, at) != HTCLIENT.toLong()) null else inClient(window, at)
    }

    /** The screen's place a frame's message holds in [lParam], as a client area's message holds it. */
    private fun inClient(window: HWND, lParam: LPARAM): LPARAM = memScoped {
        val point = alloc<POINT>()
        point.x = lParam.toShort().toInt()
        point.y = (lParam shr 16).toShort().toInt()
        ScreenToClient(window, point.ptr)
        ((point.y.toLong() and 0xFFFF) shl 16) or (point.x.toLong() and 0xFFFF)
    }

    private fun onMaximise(window: HWND, lParam: LPARAM): Boolean {
        val button = maximiseButton ?: return false
        val at = inClient(window, lParam)
        return button.contains(Offset(at.toShort().toFloat(), (at shr 16).toShort().toFloat()))
    }

    private fun topEdge(window: HWND, lParam: LPARAM): Int? = memScoped {
        if (IsZoomed(window) != 0) return null
        val point = alloc<POINT>()
        // Signed: on a screen left of or above the main one, the coordinates are negative.
        point.x = lParam.toShort().toInt()
        point.y = (lParam shr 16).toShort().toInt()
        val client = alloc<RECT>()
        if (ScreenToClient(window, point.ptr) == 0 || GetClientRect(window, client.ptr) == 0) return null
        val dpi = dpi(window)
        val edge = (EDGE * dpi + 48) / 96
        val corner = (CORNER * dpi + 48) / 96
        val width = client.right - client.left
        when {
            point.y !in 0 until edge -> null
            point.x < corner -> HTTOPLEFT
            point.x >= width - corner -> HTTOPRIGHT
            else -> HTTOP
        }
    }

    companion object {
        /** The windows wrapped, by handle. */
        private val bars = HashMap<Long, Win32TitleBar>()

        /** Asks the window to start the system's move from the pointer. */
        private const val DRAG = WM_APP + 0x31

        /**
         * How often a move asked for by a pen looks whether the button is down as the system has it: a pen's press is heard
         * before the press the system makes the mouse do for it, which may wait until the pen moves, and without which the
         * system's move ends at once.
         */
        private const val DRAG_TRY_MS = 10

        /** The timer of a move's next try. */
        private const val DRAG_TIMER = 0x31uL

        private const val WM_NCMOUSELEAVE = 0x02A2

        /** Windows 11, by the build it began with: GetVersion tells a program without a manifest for it an older one. */
        private val windows11: Boolean by lazy {
            memScoped {
                val version = alloc<OSVERSIONINFOW>()
                version.dwOSVersionInfoSize = sizeOf<OSVERSIONINFOW>().convert()
                val read = GetProcAddress(GetModuleHandleW("ntdll.dll"), "RtlGetVersion")?.reinterpret<CFunction<(CPointer<OSVERSIONINFOW>) -> Int>>()
                read != null && read(version.ptr) == 0 && version.dwBuildNumber >= 22000u
            }
        }

        private const val WM_POINTERDOWN = 0x0246
        private const val WM_POINTERUP = 0x0247
        private const val WM_POINTERLEAVE = 0x024A

        /** Asks the window to maximise, or to come back from maximised. */
        private const val TOGGLE = WM_APP + 0x32

        /** How deep the top resize edge is, and how wide its corners, in the window's pixels at 96 dpi. */
        private const val EDGE = 4
        private const val CORNER = 8

        /** Runs [act] once, as the system first asks [window] to paint: as it is shown, before its first frame. */
        fun asFirstPainted(window: HWND, act: () -> Unit) {
            wrap(window)?.firstPainted = act
        }

        /** Takes [window]'s caption off: its controls, once it has; null where it cannot. */
        fun install(window: HWND): WindowControls? {
            val bar = own(window) ?: return null
            // The frame measured again, without the caption.
            SetWindowPos(window, null, 0, 0, 0, 0, (SWP_FRAMECHANGED or SWP_NOMOVE or SWP_NOSIZE or SWP_NOZORDER or SWP_NOACTIVATE).toUInt())
            return bar
        }

        /** As [install], from the next time the system measures [window]'s frame. */
        fun own(window: HWND): WindowControls? = wrap(window)?.also { it.own = true }

        /** Gives [window] its caption back, in the system's own colours, from the next time the system measures its frame. */
        fun giveBack(window: HWND): WindowControls? {
            val bar = bars[window.rawValue.toLong()]
            if (bar?.own == true) {
                bar.own = false
                for (name in listOf(CAPTION_COLOR, TEXT_COLOR, BORDER_COLOR)) attribute(window, name, DEFAULT_COLOR)
            }
            return null
        }

        /** Wraps [window]'s procedure, its caption still on: its controls once it comes off; null where it cannot. */
        fun wrap(window: HWND): Win32TitleBar? {
            val key = window.rawValue.toLong()
            bars[key]?.let { return it }
            val old = SetWindowLongPtrW(window, GWLP_WNDPROC, staticCFunction(::procedure).rawValue.toLong())
            if (old == 0L) return null
            return Win32TitleBar(window).also {
                it.previous = old.toCPointer()
                it.maximised = IsZoomed(window) != 0
                bars[key] = it
            }
        }

        /** A message of a window wrapped, which is forgotten as it goes: Windows gives its handle to another later. */
        fun handled(window: HWND?, message: UINT, wParam: WPARAM, lParam: LPARAM): LRESULT {
            val bar = bars[window.rawValue.toLong()]
            if (window == null || bar == null) return DefWindowProcW(window, message, wParam, lParam)
            if (message.toInt() == WM_NCDESTROY) bars.remove(window.rawValue.toLong())
            return bar.handle(window, message, wParam, lParam)
        }

        /**
         * The frame in [caption], with [text] and [border], as the JVM host colours its windows' (WindowFrames.colour): exactly
         * on Windows 11, dark on Windows 10; nothing while [window] has the system's caption.
         */
        fun colourOwn(window: HWND, caption: Color, text: Color, border: Color) {
            if (bars[window.rawValue.toLong()]?.own == true) colour(window, caption, text, border)
        }

        /** The frame of any [window] of the program's, in the same way. */
        fun colour(window: HWND, caption: Color, text: Color, border: Color) {
            if (!attribute(window, IMMERSIVE_DARK_MODE, 1)) attribute(window, IMMERSIVE_DARK_MODE_BEFORE_20H1, 1)
            attribute(window, CAPTION_COLOR, colorRef(caption))
            attribute(window, TEXT_COLOR, colorRef(text))
            attribute(window, BORDER_COLOR, colorRef(border))
        }

        /** DwmSetWindowAttribute with a 32-bit value; whether Windows took it. */
        fun attribute(window: HWND, name: Int, to: Int): Boolean = memScoped {
            val set = dwmSetWindowAttribute ?: return false
            val value = alloc<IntVar>()
            value.value = to
            set(window, name.toUInt(), value.ptr, Int.SIZE_BYTES.toUInt()) == 0
        }

        private const val IMMERSIVE_DARK_MODE = 20
        private const val IMMERSIVE_DARK_MODE_BEFORE_20H1 = 19
        private const val BORDER_COLOR = 34
        private const val CAPTION_COLOR = 35
        private const val TEXT_COLOR = 36

        /** DWMWA_COLOR_DEFAULT: the system's own. */
        private const val DEFAULT_COLOR = -1

        /** [color] as Windows' COLORREF: 0x00BBGGRR. */
        private fun colorRef(color: Color): Int {
            val argb = color.toArgb()
            return ((argb and 0xff) shl 16) or (argb and 0xff00) or ((argb shr 16) and 0xff)
        }

        private val dwmSetWindowAttribute: CPointer<CFunction<(HWND?, UInt, COpaquePointer?, UInt) -> Int>>? by lazy {
            LoadLibraryW("dwmapi.dll")?.let { GetProcAddress(it, "DwmSetWindowAttribute") }?.reinterpret()
        }

        private val dpiForWindow: CPointer<CFunction<(HWND?) -> UInt>>? by lazy {
            GetProcAddress(GetModuleHandleW("user32.dll"), "GetDpiForWindow")?.reinterpret()
        }

        /** The dots per inch [window] is drawn at. */
        fun dpi(window: HWND): Int = dpiForWindow?.invoke(window)?.toInt()?.takeIf { it > 0 } ?: 96

        /**
         * The lParam of the release to give the window after a move loop: null where the button is still down, or the
         * pointer's client position [x], [y] is unknown; else the position packed as a mouse message holds it (signed
         * 16-bit halves, y high).
         */
        internal fun releaseAt(buttonDown: Boolean, x: Int?, y: Int?): Long? {
            if (buttonDown || x == null || y == null) return null
            return ((y.toLong() and 0xFFFF) shl 16) or (x.toLong() and 0xFFFF)
        }
    }
}

private fun procedure(window: HWND?, message: UINT, wParam: WPARAM, lParam: LPARAM): LRESULT =
    Win32TitleBar.handled(window, message, wParam, lParam)

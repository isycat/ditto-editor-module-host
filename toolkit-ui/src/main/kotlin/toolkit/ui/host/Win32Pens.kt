package toolkit.ui.host

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import org.lwjgl.system.Library
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.windows.User32
import org.lwjgl.system.windows.WindowProc
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type
import java.awt.Canvas
import java.awt.event.MouseEvent

/**
 * Windows Ink's pens over the canvas's window, from its pointer messages (WM_POINTER*) taken through its procedure, with
 * every reading Windows put together into one (GetPointerPenInfoHistory). The messages go on to the system, which makes
 * the mouse follow the pen, so what the system itself does with the mouse (moving the window by its tab bar) works with
 * the pen too; the mouse messages it makes for the window are dropped here, so AWT never hears a pen twice.
 *
 * What the pen's flags and masks mean follows craft-libs' tablet crate (MIT or Apache-2.0, third-party/third-party.txt).
 */
internal class Win32Pens private constructor(private val calls: Calls, private val hwnd: Long, arrived: (List<PenMessage>) -> Unit) : PenReader {
    /** User32's calls, Windows 8's and later among them. */
    internal class Calls {
        private val user32 = Library.loadNative(Win32Pens::class.java, "org.lwjgl", "user32")

        private fun f(name: String, returns: Type, vararg arguments: Type) =
            NativeFunction(user32.getFunctionAddress(name).also { check(it != 0L) { "User32 has no $name" } }, returns, *arguments)

        val pointerType = f("GetPointerType", Type.INT, Type.UINT, Type.POINTER)
        val history = f("GetPointerPenInfoHistory", Type.INT, Type.UINT, Type.POINTER, Type.POINTER)
        val deviceRects = f("GetPointerDeviceRects", Type.INT, Type.POINTER, Type.POINTER, Type.POINTER)
        val extraInfo = f("GetMessageExtraInfo", Type.LONG)
        val clientToScreen = f("ClientToScreen", Type.INT, Type.POINTER, Type.POINTER)
        val keyState = f("GetKeyState", Type.SHORT, Type.INT)
    }

    private val messages = PenMessages(arrived)

    /** The pen that last came to the window, by Windows' id of it; none before one has. On the window's thread. */
    private var pen = NO_PEN

    /** Whether it touches, and when it was last heard of (System.nanoTime). On the window's thread. */
    private var touching = false
        set(value) {
            field = value
            touches = value
        }
    private var heard = 0L

    /** Whether the last press of the mouse's left button was a copy of the pen's. */
    private var pressed = false
    private val infos = MemoryUtil.nmemAlloc(INFO_SIZE * MOST.toLong())
    private var previous = 0L

    @Volatile
    private var unhooked = false
    private val procedure = WindowProc.create { handle, message, wParam, lParam -> handle(handle, message, wParam, lParam) }

    private fun hook(): Boolean {
        previous = User32.GetWindowLongPtr(null, hwnd, GWLP_WNDPROC)
        if (previous == 0L) return false
        User32.SetWindowLongPtr(null, hwnd, GWLP_WNDPROC, procedure.address())
        return true
    }

    override fun copied(e: MouseEvent): List<PenMessage>? = null

    override fun close() {
        if (touching) touches = false
        messages.close()
        // Taken out on the window's own thread, between its messages, so it is freed when none of them runs; left, passing
        // everything on, where another procedure was put in front of it since.
        User32.nSendMessage(0L, hwnd, UNHOOK, 0L, 0L)
        if (!unhooked) return
        procedure.free()
        MemoryUtil.nmemFree(infos)
    }

    private fun handle(window: Long, message: Int, wParam: Long, lParam: Long): Long {
        when (message) {
            WM_POINTERENTER, WM_POINTERDOWN, WM_POINTERUPDATE, WM_POINTERUP -> {
                val pointer = (wParam and 0xFFFF).toInt()
                // A finger's or a mouse's is the system's to make mouse messages of, which AWT hears.
                if (isPen(pointer)) {
                    pen = pointer
                    heard = System.nanoTime()
                    val read = readings(pointer)
                    read.lastOrNull()?.let { touching = it.sample.contact }
                    if (read.isNotEmpty()) messages.add(PenMessage.Read(read, keys()))
                }
            }
            WM_POINTERLEAVE -> if ((wParam and 0xFFFF).toInt() == pen) {
                touching = false
                messages.add(PenMessage.Left)
            }
            WM_POINTERCAPTURECHANGED -> if ((wParam and 0xFFFF).toInt() == pen) {
                touching = false
                messages.add(PenMessage.Lost)
            }
            // The copies the system makes of what the pen's own messages said already.
            in WM_MOUSEFIRST..WM_MOUSELAST -> if (pen != NO_PEN && follows(message, isCopy(calls.extraInfo.call()))) return 0L
            // No waiting to see whether a touch is held for a right click, and no ring drawn meanwhile.
            WM_TABLET_QUERYSYSTEMGESTURESTATUS -> return NO_GESTURES
            UNHOOK -> {
                if (User32.GetWindowLongPtr(null, window, GWLP_WNDPROC) == procedure.address()) {
                    User32.SetWindowLongPtr(null, window, GWLP_WNDPROC, previous)
                    unhooked = true
                }
                return 0L
            }
        }
        return User32.nCallWindowProc(previous, window, message, wParam, lParam)
    }

    /**
     * Whether a mouse message is of the pen: [marked] as one the system made of a pen's, or by its moment, as the system
     * marks a drag's moves and release as a finger's. While the pen touches, and as it was just heard of, the mouse is where the pen has it. A wheel or
     * another button is no copy unless marked: a tablet's own dial and keys turn and press them with the pen in the air.
     */
    private fun follows(message: Int, marked: Boolean): Boolean = when (message) {
        WM_MOUSEMOVE -> marked || touching || System.nanoTime() - heard < FOLLOWS_NS
        WM_LBUTTONDOWN -> (marked || touching).also { pressed = it }
        // A press left out has its release left out too.
        WM_LBUTTONUP -> (marked || touching || pressed).also { pressed = false }
        else -> marked
    }

    private fun isPen(pointer: Int): Boolean = MemoryStack.stackPush().use { stack ->
        val type = stack.ncalloc(4, 1, 4)
        calls.pointerType.call(pointer.toLong(), type) != 0L && MemoryUtil.memGetInt(type) == PT_PEN
    }

    private fun keys(): PointerKeyboardModifiers {
        fun down(key: Int) = calls.keyState.call(key.toLong()) and 0x8000L != 0L
        fun on(key: Int) = calls.keyState.call(key.toLong()) and 1L != 0L
        return PointerKeyboardModifiers(
            isCtrlPressed = down(VK_CONTROL), isMetaPressed = down(VK_LWIN) || down(VK_RWIN), isAltPressed = down(VK_MENU), isShiftPressed = down(VK_SHIFT),
            isCapsLockOn = on(VK_CAPITAL), isScrollLockOn = on(VK_SCROLL), isNumLockOn = on(VK_NUMLOCK),
        )
    }

    /** The readings of [pointer]'s message being handled, oldest first, placed in the window. */
    private fun readings(pointer: Int): List<PenReading> = MemoryStack.stackPush().use { stack ->
        val count = stack.ints(MOST)
        if (calls.history.call(pointer.toLong(), MemoryUtil.memAddress(count), infos) == 0L) return emptyList()
        val origin = stack.ncalloc(4, 2, 4)
        calls.clientToScreen.call(hwnd, origin)
        val left = MemoryUtil.memGetInt(origin)
        val top = MemoryUtil.memGetInt(origin + 4)
        val rects = stack.ncalloc(4, 8, 4)
        val device = MemoryUtil.memGetAddress(infos + 16)
        val places = if (calls.deviceRects.call(device, rects, rects + 16) == 0L) null else IntArray(8) { MemoryUtil.memGetInt(rects + it * 4L) }
        // Windows gives the newest first.
        (minOf(count.get(0), MOST) - 1 downTo 0).map { reading(infos + it * INFO_SIZE.toLong(), left, top, places) }
    }

    companion object {
        /** Whether a pen touches one of the windows: the system has one pen at a time. */
        @Volatile
        var touches = false
            private set

        private const val GWLP_WNDPROC = -4
        private const val NO_PEN = -1

        /** How long after a pen's message the mouse's are its copies: a pen in reach is heard of far more often. */
        private const val FOLLOWS_NS = 50_000_000L

        /** Asks the window's thread to take the procedure out. */
        private val UNHOOK = User32.WM_APP + 0x51

        private const val WM_MOUSEFIRST = 0x0200
        private const val WM_MOUSEMOVE = 0x0200
        private const val WM_LBUTTONDOWN = 0x0201
        private const val WM_LBUTTONUP = 0x0202
        private const val WM_MOUSELAST = 0x020E
        private const val WM_POINTERUPDATE = 0x0245
        private const val WM_POINTERDOWN = 0x0246
        private const val WM_POINTERUP = 0x0247
        private const val WM_POINTERENTER = 0x0249
        private const val WM_POINTERLEAVE = 0x024A
        private const val WM_POINTERCAPTURECHANGED = 0x024C
        private const val WM_TABLET_QUERYSYSTEMGESTURESTATUS = 0x02CC

        /** TABLET_DISABLE_PRESSANDHOLD, _PENTAPFEEDBACK, _PENBARRELFEEDBACK and _FLICKS. */
        private const val NO_GESTURES = 0x1L or 0x8L or 0x10L or 0x10000L

        private const val VK_SHIFT = 0x10
        private const val VK_CONTROL = 0x11
        private const val VK_MENU = 0x12
        private const val VK_CAPITAL = 0x14
        private const val VK_LWIN = 0x5B
        private const val VK_RWIN = 0x5C
        private const val VK_NUMLOCK = 0x90
        private const val VK_SCROLL = 0x91

        private const val PT_PEN = 3

        /** POINTER_PEN_INFO's size on 64-bit Windows, by whose fields' places it is read. */
        internal const val INFO_SIZE = 120

        /** The most readings taken of one message, far past what a tablet takes in a frame. */
        private const val MOST = 256

        // POINTER_FLAG_*
        private const val IN_RANGE = 0x0002
        private const val IN_CONTACT = 0x0004
        private const val SECOND_BUTTON = 0x0020
        private const val CANCELED = 0x8000

        /** POINTER_CHANGE_SECONDBUTTON_DOWN. */
        private const val SECOND_BUTTON_DOWN = 3

        // PEN_FLAG_*
        private const val BARREL = 0x1
        private const val INVERTED = 0x2
        private const val ERASER = 0x4

        // PEN_MASK_*
        private const val HAS_PRESSURE = 0x1
        private const val HAS_ROTATION = 0x2
        private const val HAS_TILT_X = 0x4
        private const val HAS_TILT_Y = 0x8

        /** How far, in pixels, a tablet's own units may place the pen from its pixel and still be the same place. */
        private const val SAME_PLACE = 1.5f

        private val calls: Calls? by lazy {
            LwjglSetup.ensure()
            runCatching { Calls() }.getOrNull()
        }

        fun open(canvas: Canvas, arrived: (List<PenMessage>) -> Unit): Win32Pens? {
            val calls = calls ?: return null
            val hwnd = NativeWindow.of(canvas).takeIf { it != 0L } ?: return null
            return Win32Pens(calls, hwnd, arrived).takeIf { it.hook() }
        }

        /** Whether [extra] (GetMessageExtraInfo) says the mouse message is one Windows made of a pen's, not of a finger's. */
        internal fun isCopy(extra: Long): Boolean = extra and 0xFFFFFF80L == 0xFF515700L

        /**
         * The POINTER_PEN_INFO at [info] as a reading in a window whose client area starts at ([left], [top]) on the screen.
         * [places] is the tablet's own rectangle (hundredths of a millimetre, finer than pixels) and the one it covers of
         * the screen, each left, top, right, bottom; null where not known.
         */
        internal fun reading(info: Long, left: Int, top: Int, places: IntArray?): PenReading {
            fun int(offset: Int) = MemoryUtil.memGetInt(info + offset)
            val flags = int(12)
            val pen = int(96)
            val has = int(100)
            val contact = flags and IN_CONTACT != 0 && flags and CANCELED == 0
            // Where the pen is (ptPixelLocationRaw), not where Windows guesses it is going.
            var x = int(48).toFloat()
            var y = int(52).toFloat()
            if (places != null && places[2] > places[0] && places[3] > places[1]) {
                val fineX = places[4] + (int(56) - places[0]) * (places[6] - places[4]).toFloat() / (places[2] - places[0])
                val fineY = places[5] + (int(60) - places[1]) * (places[7] - places[5]).toFloat() / (places[3] - places[1])
                // Only as far as it is the same place: a tablet mapped to a part of the screen may say its units otherwise.
                if (fineX - x in -SAME_PLACE..SAME_PLACE && fineY - y in -SAME_PLACE..SAME_PLACE) {
                    x = fineX
                    y = fineY
                }
            }
            return PenReading(
                PenSample(
                    position = Offset(x - left, y - top),
                    // A pen with a sensor may say 0 as it lands and lifts, which is no full press; one without presses fully.
                    pressure = if (!contact) 0f else if (has and HAS_PRESSURE != 0) (int(104) / 1024f).coerceIn(0f, 1f) else 1f,
                    contact = contact,
                    // Turned over, or its eraser button held: either erases.
                    eraser = pen and (INVERTED or ERASER) != 0,
                    tiltX = if (has and HAS_TILT_X != 0) int(112).toFloat() else 0f,
                    tiltY = if (has and HAS_TILT_Y != 0) int(116).toFloat() else 0f,
                    rotation = if (has and HAS_ROTATION != 0) int(108).toFloat() else 0f,
                    timeMillis = int(64).toLong() and 0xFFFFFFFFL,
                ),
                inRange = flags and IN_RANGE != 0 && flags and CANCELED == 0,
                barrel = pen and BARREL != 0 || flags and SECOND_BUTTON != 0,
                click = if (!contact && (flags and SECOND_BUTTON != 0 || int(88) == SECOND_BUTTON_DOWN)) PointerButton.Secondary else null,
            )
        }
    }
}

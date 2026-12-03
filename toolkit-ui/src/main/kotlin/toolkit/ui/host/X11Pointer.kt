package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.MemoryUtil.NULL
import org.lwjgl.system.SharedLibrary
import org.lwjgl.system.linux.LinuxLibrary
import org.lwjgl.system.linux.X11
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.LONG
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import toolkit.lwjgl.NativeFunction.Type.ULONG
import java.awt.Component
import java.awt.Rectangle

/**
 * X11's pointer ([PointerSystem]), through connections of its own to the X server, never AWT's: windows' rectangles on
 * the root window (XTranslateCoordinates, XGetGeometry), the pointer moved (XWarpPointer) and kept in by four pointer
 * barriers around the rectangle (XFixes 5), which stop the mouse at its edges while leaving the window's input to AWT
 * as it was (a move to a place, a warp's or a tablet's, passes them, as the mouse's motion never does), and the mouse's
 * raw motion (XInput 2's raw events), read on a thread of its own with its own connection.
 * Barriers end with the connection, so an editor that ends holding the pointer frees it.
 *
 * Under XWayland the compositor may refuse barriers and moves; the view then keeps the pointer as AWT lets it.
 */
internal class X11Pointer private constructor(private val calls: Calls, private val display: Long) : PointerSystem {
    /** Xlib's, XFixes' and XInput 2's calls, as each library offers them; null for one that is missing. */
    private class Calls {
        private val x11: SharedLibrary = X11.getLibrary()
        private val fixes: SharedLibrary? = runCatching { LinuxLibrary("libXfixes.so.3") }.getOrNull()
        private val input: SharedLibrary? = runCatching { LinuxLibrary("libXi.so.6") }.getOrNull()

        private fun x(name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type) = function(x11, name, returns, *arguments)

        private fun function(library: SharedLibrary?, name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type): NativeFunction? =
            library?.getFunctionAddress(name)?.takeIf { it != NULL }?.let { NativeFunction(it, returns, *arguments) }

        val defaultRoot = x("XDefaultRootWindow", ULONG, POINTER)
        val translate = x("XTranslateCoordinates", INT, POINTER, ULONG, ULONG, INT, INT, POINTER, POINTER, POINTER)
        val geometry = x("XGetGeometry", INT, POINTER, ULONG, POINTER, POINTER, POINTER, POINTER, POINTER, POINTER, POINTER)
        val queryPointer = x("XQueryPointer", INT, POINTER, ULONG, POINTER, POINTER, POINTER, POINTER, POINTER, POINTER, POINTER)
        val warp = x("XWarpPointer", INT, POINTER, ULONG, ULONG, INT, INT, UINT, UINT, INT, INT)
        val flush = x("XFlush", INT, POINTER)
        val sync = x("XSync", INT, POINTER, INT)
        val queryExtension = x("XQueryExtension", INT, POINTER, POINTER, POINTER, POINTER, POINTER)
        val connectionNumber = x("XConnectionNumber", INT, POINTER)
        val pending = x("XPending", INT, POINTER)
        val nextEvent = x("XNextEvent", INT, POINTER, POINTER)
        val getEventData = x("XGetEventData", INT, POINTER, POINTER)
        val freeEventData = x("XFreeEventData", NativeFunction.Type.VOID, POINTER, POINTER)

        val fixesVersion = function(fixes, "XFixesQueryVersion", INT, POINTER, POINTER, POINTER)
        val createBarrier = function(fixes, "XFixesCreatePointerBarrier", ULONG, POINTER, ULONG, INT, INT, INT, INT, INT, INT, POINTER)
        val destroyBarrier = function(fixes, "XFixesDestroyPointerBarrier", NativeFunction.Type.VOID, POINTER, ULONG)

        val inputVersion = function(input, "XIQueryVersion", INT, POINTER, POINTER, POINTER)
        val selectEvents = function(input, "XISelectEvents", INT, POINTER, ULONG, POINTER, INT)
        val queryDevice = function(input, "XIQueryDevice", POINTER, POINTER, INT, POINTER)
        val freeDeviceInfo = function(input, "XIFreeDeviceInfo", NativeFunction.Type.VOID, POINTER)

        val poll: NativeFunction? = runCatching { LinuxLibrary("libc.so.6") }.getOrNull()
            ?.getFunctionAddress("poll")?.takeIf { it != NULL }?.let { NativeFunction(it, INT, POINTER, ULONG, INT) }

        val basic get() = defaultRoot != null && translate != null && geometry != null && warp != null && flush != null && queryPointer != null
    }

    private val root = calls.defaultRoot!!.call(display)

    /** Whether the server keeps pointers in with barriers: XFixes 5 or later. */
    private val barriers: Boolean = calls.createBarrier != null && calls.destroyBarrier != null && calls.fixesVersion != null &&
        MemoryStack.stackPush().use { stack ->
            val major = stack.ints(5)
            val minor = stack.ints(0)
            calls.fixesVersion.call(display, MemoryUtil.memAddress(major), MemoryUtil.memAddress(minor)) != 0L && major.get(0) >= 5
        }

    /** The barriers keeping the pointer in, while it is confined. */
    private val holding = ArrayList<Long>(4)

    override fun screenPixels(component: Component): Rectangle? {
        if (!component.isShowing) return null
        val window = runCatching { NativeWindow.of(component) }.getOrNull()?.takeIf { it != 0L } ?: return null
        return MemoryStack.stackPush().use { stack ->
            val x = stack.mallocInt(1)
            val y = stack.mallocInt(1)
            val child = stack.mallocLong(1)
            if (calls.translate!!.call(display, window, root, 0, 0, MemoryUtil.memAddress(x), MemoryUtil.memAddress(y), MemoryUtil.memAddress(child)) == 0L) {
                return null
            }
            val ignored = stack.mallocLong(1)
            val at = stack.mallocInt(2)
            val size = stack.mallocInt(2)
            val more = stack.mallocInt(2)
            val read = calls.geometry!!.call(
                display, window, MemoryUtil.memAddress(ignored), MemoryUtil.memAddress(at), MemoryUtil.memAddress(at) + 4,
                MemoryUtil.memAddress(size), MemoryUtil.memAddress(size) + 4, MemoryUtil.memAddress(more), MemoryUtil.memAddress(more) + 4,
            )
            if (read == 0L) null else Rectangle(x.get(0), y.get(0), size.get(0), size.get(1))
        }
    }

    override fun moveTo(x: Int, y: Int): Boolean {
        calls.warp!!.call(display, 0L, root, 0, 0, 0, 0, x.toLong(), y.toLong())
        done()
        return true
    }

    override fun confine(area: Rectangle): Boolean {
        free()
        if (!barriers || area.width <= 0 || area.height <= 0) return false
        val left = area.x
        val top = area.y
        val right = area.x + area.width
        val bottom = area.y + area.height
        // Each barrier lets the pointer cross only inwards; one moving out stops at the last pixel inside.
        val walls = listOf(
            intArrayOf(left, top, left, bottom, BARRIER_POSITIVE_X),
            intArrayOf(right, top, right, bottom, BARRIER_NEGATIVE_X),
            intArrayOf(left, top, right, top, BARRIER_POSITIVE_Y),
            intArrayOf(left, bottom, right, bottom, BARRIER_NEGATIVE_Y),
        )
        for (wall in walls) {
            val barrier = calls.createBarrier!!.call(display, root, wall[0].toLong(), wall[1].toLong(), wall[2].toLong(), wall[3].toLong(), wall[4].toLong(), 0, NULL)
            if (barrier != 0L) holding += barrier
        }
        done()
        if (holding.size == walls.size) return true
        free()
        return false
    }

    override fun free() {
        if (holding.isEmpty()) return
        for (barrier in holding) calls.destroyBarrier!!.call(display, barrier)
        holding.clear()
        done()
    }

    /**
     * Waits until the server has done what was asked of it on this connection: a flush only sends it, and the server
     * may take another client's requests first, so a mouse moving just after would move a pointer not yet moved, or one
     * still held (measured: a quarter of warps were not yet done as a flush returned).
     */
    private fun done() {
        val sync = calls.sync
        if (sync != null) sync.call(display, 0) else calls.flush!!.call(display)
    }

    override fun rawMotion(component: Component, take: (dx: Int, dy: Int) -> Unit): AutoCloseable? {
        if (!component.isShowing) return null
        return RawMotion.start(calls, take)
    }

    /**
     * XInput 2's raw motion on a connection and thread of its own, from every pointer: the counts the mouse moved,
     * before the server accelerates them. The pointer rests where it was meanwhile, put back there after each motion,
     * as one big move of the mouse in a single report can take it past barriers at a corner ([confine]). A device that reports where it is rather than how far it went (a tablet, a
     * virtual machine's pointer, a robot) gives its move from where it was, in screen pixels.
     */
    private class RawMotion(private val calls: Calls, private val display: Long, private val opcode: Int, private val take: (dx: Int, dy: Int) -> Unit) : AutoCloseable {
        @Volatile
        private var running = true
        private val thread = Thread(::run, "raw mouse").apply { isDaemon = true }

        /** Each device's two axes, as XIQueryDevice tells them: absolute or not, and their range. */
        private class Axes(val absoluteX: Boolean, val spanX: Double, val absoluteY: Boolean, val spanY: Double) {
            var lastX = Double.NaN
            var lastY = Double.NaN
        }

        private val devices = HashMap<Int, Axes>()
        private var screenWidth = 1
        private var screenHeight = 1
        private var restX = 0.0
        private var restY = 0.0

        /** Where the pointer rests while motion comes, on the root window; and whether motion came since it was put back. */
        private var restingX = 0
        private var restingY = 0
        private var root = 0L
        private var strayed = false

        /** Stops it without waiting: the thread ends within a poll's time, closing its connection itself. */
        override fun close() {
            running = false
        }

        private fun run() {
            LwjglSetup.ensure()
            try {
                screen()
                val fd = calls.connectionNumber!!.call(display).toInt()
                val event = MemoryUtil.nmemCalloc(1, XEVENT_SIZE)
                val poll = MemoryUtil.nmemCalloc(1, 8)
                try {
                    while (running) {
                        while (running && calls.pending!!.call(display) > 0) {
                            calls.nextEvent!!.call(display, event)
                            read(event)
                        }
                        if (strayed && running) {
                            strayed = false
                            calls.warp!!.call(display, 0L, root, 0, 0, 0, 0, restingX.toLong(), restingY.toLong())
                            calls.flush!!.call(display)
                        }
                        // pollfd: fd, events (POLLIN), revents.
                        MemoryUtil.memPutInt(poll, fd)
                        MemoryUtil.memPutShort(poll + 4, POLLIN)
                        MemoryUtil.memPutShort(poll + 6, 0)
                        calls.poll!!.call(poll, 1, POLL_MILLISECONDS)
                    }
                } finally {
                    MemoryUtil.nmemFree(poll)
                    MemoryUtil.nmemFree(event)
                }
            } finally {
                X11.XCloseDisplay(display)
            }
        }

        private fun screen() {
            root = calls.defaultRoot!!.call(display)
            MemoryStack.stackPush().use { stack ->
                val window = stack.mallocLong(2)
                val at = stack.mallocInt(4)
                val buttons = stack.mallocInt(1)
                val base = MemoryUtil.memAddress(at)
                if (calls.queryPointer!!.call(
                        display, root, MemoryUtil.memAddress(window), MemoryUtil.memAddress(window) + 8, base, base + 4, base + 8, base + 12,
                        MemoryUtil.memAddress(buttons),
                    ) != 0L
                ) {
                    restingX = at.get(0)
                    restingY = at.get(1)
                }
            }
            MemoryStack.stackPush().use { stack ->
                val ignored = stack.mallocLong(1)
                val at = stack.mallocInt(2)
                val size = stack.mallocInt(2)
                val more = stack.mallocInt(2)
                if (calls.geometry!!.call(
                        display, root, MemoryUtil.memAddress(ignored), MemoryUtil.memAddress(at), MemoryUtil.memAddress(at) + 4,
                        MemoryUtil.memAddress(size), MemoryUtil.memAddress(size) + 4, MemoryUtil.memAddress(more), MemoryUtil.memAddress(more) + 4,
                    ) != 0L
                ) {
                    screenWidth = maxOf(1, size.get(0))
                    screenHeight = maxOf(1, size.get(1))
                }
            }
        }

        /** One event: XInput 2's raw motion is read, everything else let go. */
        private fun read(event: Long) {
            // XGenericEventCookie: type, serial, send_event, display, extension, evtype, cookie, data.
            if (MemoryUtil.memGetInt(event) != X11.GenericEvent || MemoryUtil.memGetInt(event + 32) != opcode) return
            if (calls.getEventData!!.call(display, event) == 0L) return
            try {
                if (MemoryUtil.memGetInt(event + 36) == XI_RAW_MOTION) motion(MemoryUtil.memGetAddress(event + 48))
            } finally {
                calls.freeEventData!!.call(display, event)
            }
        }

        /** An XIRawEvent's motion along axes 0 and 1, the pointer's x and y, as the device gave them. */
        private fun motion(raw: Long) {
            val source = MemoryUtil.memGetInt(raw + 52)
            val maskLength = MemoryUtil.memGetInt(raw + 64)
            val mask = MemoryUtil.memGetAddress(raw + 72)
            val values = MemoryUtil.memGetAddress(raw + 88)
            var x = Double.NaN
            var y = Double.NaN
            var index = 0
            for (axis in 0 until maskLength * 8) {
                if (MemoryUtil.memGetByte(mask + axis / 8).toInt() and (1 shl (axis % 8)) == 0) continue
                val value = MemoryUtil.memGetDouble(values + index * 8L)
                index++
                when (axis) {
                    0 -> x = value
                    1 -> y = value
                }
                if (axis >= 1) break
            }
            val axes = devices.getOrPut(source) { axes(source) }
            var dx = 0.0
            var dy = 0.0
            if (!x.isNaN()) {
                if (axes.absoluteX) {
                    if (!axes.lastX.isNaN()) dx = (x - axes.lastX) * screenWidth / axes.spanX
                    axes.lastX = x
                } else dx = x
            }
            if (!y.isNaN()) {
                if (axes.absoluteY) {
                    if (!axes.lastY.isNaN()) dy = (y - axes.lastY) * screenHeight / axes.spanY
                    axes.lastY = y
                } else dy = y
            }
            restX += dx
            restY += dy
            val wholeX = restX.toInt()
            val wholeY = restY.toInt()
            restX -= wholeX
            restY -= wholeY
            if (wholeX != 0 || wholeY != 0) {
                strayed = true
                take(wholeX, wholeY)
            }
        }

        /** How [device]'s axes 0 and 1 report: XIQueryDevice's valuator classes. */
        private fun axes(device: Int): Axes = MemoryStack.stackPush().use { stack ->
            val count = stack.mallocInt(1)
            val info = calls.queryDevice!!.call(display, device.toLong(), MemoryUtil.memAddress(count))
            var absoluteX = false
            var absoluteY = false
            var spanX = 1.0
            var spanY = 1.0
            if (info != NULL) {
                try {
                    if (count.get(0) > 0) {
                        // XIDeviceInfo: deviceid, name, use, attachment, enabled, num_classes, classes.
                        val classes = MemoryUtil.memGetInt(info + 28)
                        val list = MemoryUtil.memGetAddress(info + 32)
                        for (i in 0 until classes) {
                            val type = MemoryUtil.memGetAddress(list + i * 8L)
                            // XIValuatorClassInfo: type, sourceid, number, label, min, max, value, resolution, mode.
                            if (MemoryUtil.memGetInt(type) != XI_VALUATOR_CLASS) continue
                            val number = MemoryUtil.memGetInt(type + 8)
                            val span = (MemoryUtil.memGetDouble(type + 32) - MemoryUtil.memGetDouble(type + 24)).takeIf { it > 0 } ?: 1.0
                            val absolute = MemoryUtil.memGetInt(type + 52) == XI_MODE_ABSOLUTE
                            if (number == 0) {
                                absoluteX = absolute
                                spanX = span
                            } else if (number == 1) {
                                absoluteY = absolute
                                spanY = span
                            }
                        }
                    }
                } finally {
                    calls.freeDeviceInfo!!.call(info)
                }
            }
            Axes(absoluteX, spanX, absoluteY, spanY)
        }

        companion object {
            fun start(calls: Calls, take: (dx: Int, dy: Int) -> Unit): RawMotion? {
                if (calls.inputVersion == null || calls.selectEvents == null || calls.queryDevice == null || calls.freeDeviceInfo == null ||
                    calls.queryExtension == null || calls.getEventData == null || calls.freeEventData == null || calls.pending == null ||
                    calls.nextEvent == null || calls.connectionNumber == null || calls.poll == null || calls.sync == null
                ) {
                    return null
                }
                val display = X11.XOpenDisplay(null as CharSequence?)
                if (display == NULL) return null
                val opcode = MemoryStack.stackPush().use { stack ->
                    val opcode = stack.mallocInt(1)
                    val event = stack.mallocInt(1)
                    val error = stack.mallocInt(1)
                    // 2.2 or later: since 2.1, raw events come to every client that selects them on the root window, not only to
                    // one that grabs the pointer, as the server gives a client what the version it asks for says.
                    val major = stack.ints(2)
                    val minor = stack.ints(2)
                    val named = calls.queryExtension.call(display, MemoryUtil.memAddress(stack.ASCII("XInputExtension")), MemoryUtil.memAddress(opcode), MemoryUtil.memAddress(event), MemoryUtil.memAddress(error)) != 0L
                    if (!named || calls.inputVersion.call(display, MemoryUtil.memAddress(major), MemoryUtil.memAddress(minor)) != 0L) null
                    else {
                        // XIEventMask: deviceid, mask_len, mask; raw motion from every master pointer, on the root window.
                        val bits = stack.calloc(4)
                        bits.put(XI_RAW_MOTION / 8, (1 shl (XI_RAW_MOTION % 8)).toByte())
                        val masks = stack.ncalloc(8, 1, 16)
                        MemoryUtil.memPutInt(masks, XI_ALL_MASTER_DEVICES)
                        MemoryUtil.memPutInt(masks + 4, bits.capacity())
                        MemoryUtil.memPutAddress(masks + 8, MemoryUtil.memAddress(bits))
                        calls.selectEvents.call(display, calls.defaultRoot!!.call(display), masks, 1)
                        calls.sync.call(display, 0)
                        opcode.get(0)
                    }
                }
                if (opcode == null) {
                    X11.XCloseDisplay(display)
                    return null
                }
                return RawMotion(calls, display, opcode, take).also { it.thread.start() }
            }
        }
    }

    companion object {
        private const val BARRIER_POSITIVE_X = 1
        private const val BARRIER_POSITIVE_Y = 2
        private const val BARRIER_NEGATIVE_X = 4
        private const val BARRIER_NEGATIVE_Y = 8
        private const val XI_RAW_MOTION = 17
        private const val XI_ALL_MASTER_DEVICES = 1
        private const val XI_VALUATOR_CLASS = 2
        private const val XI_MODE_ABSOLUTE = 1
        private const val XEVENT_SIZE = 192L
        private const val POLLIN: Short = 1
        private const val POLL_MILLISECONDS = 50L

        /** X11's pointer on this display, through a connection of its own; null where there is no X server or Xlib. */
        fun open(): X11Pointer? = runCatching {
            LwjglSetup.ensure()
            val calls = Calls().takeIf { it.basic } ?: return null
            val display = X11.XOpenDisplay(null as CharSequence?)
            if (display == NULL) null else X11Pointer(calls, display)
        }.getOrNull()
    }
}

package toolkit.ui.host

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.MemoryUtil.NULL
import org.lwjgl.system.SharedLibrary
import org.lwjgl.system.linux.LinuxLibrary
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.ULONG
import toolkit.lwjgl.Xlib
import java.awt.Canvas
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * The X server's pens over the canvas's window, through XInput 2 on a connection and thread of their own, which every
 * window shares: the tablet's own device tells its pressure, lean and place finer than a pixel, while the pointer the
 * server moves with it goes on telling AWT its mouse events as ever. Only the pens' own devices are listened to, so the
 * mouse's events stay AWT's alone. Under XWayland the compositor's tablets come the same way.
 */
internal class X11Pens private constructor(private val window: Long, arrived: (List<PenMessage>) -> Unit) : PenReader {
    private val messages = PenMessages(arrived)

    /** When the pen last did something here (System.nanoTime), and whether it touches or holds a button. */
    @Volatile
    private var lastAt = 0L

    @Volatile
    private var ever = false

    @Volatile
    private var holds = false

    /** On the reading thread. */
    private fun say(message: PenMessage) {
        lastAt = System.nanoTime()
        ever = true
        if (message is PenMessage.Read) holds = message.readings.last().let { it.sample.contact || it.click != null }
        messages.add(message)
    }

    /** The server moves the pointer as the pen does, in the same moment: what AWT hears then is the pen's. */
    override fun copied(e: MouseEvent): List<PenMessage>? =
        if (e !is MouseWheelEvent && ever && (holds || System.nanoTime() - lastAt < SAME_MOMENT_NANOS)) emptyList() else null

    override fun close() {
        messages.close()
        server?.remove(this)
    }

    /** XInput 2's calls and Xlib's for its events. */
    private class Calls {
        private val input: SharedLibrary = LinuxLibrary("libXi.so.6")
        private val c: SharedLibrary = LinuxLibrary("libc.so.6")

        private fun f(library: SharedLibrary, name: String, returns: Type, vararg arguments: Type) =
            NativeFunction(library.getFunctionAddress(name).also { check(it != NULL) { "no $name" } }, returns, *arguments)

        private fun x(name: String, returns: Type, vararg arguments: Type) = f(Xlib.library, name, returns, *arguments)

        val queryExtension = x("XQueryExtension", INT, POINTER, POINTER, POINTER, POINTER, POINTER)
        val internAtom = x("XInternAtom", ULONG, POINTER, POINTER, INT)
        val connectionNumber = x("XConnectionNumber", INT, POINTER)
        val defaultRoot = x("XDefaultRootWindow", ULONG, POINTER)
        val pending = x("XPending", INT, POINTER)
        val flush = x("XFlush", INT, POINTER)
        val nextEvent = x("XNextEvent", INT, POINTER, POINTER)
        val getEventData = x("XGetEventData", INT, POINTER, POINTER)
        val freeEventData = x("XFreeEventData", Type.VOID, POINTER, POINTER)
        val version = f(input, "XIQueryVersion", INT, POINTER, POINTER, POINTER)
        val select = f(input, "XISelectEvents", INT, POINTER, ULONG, POINTER, INT)
        val queryDevice = f(input, "XIQueryDevice", POINTER, POINTER, INT, POINTER)
        val freeDeviceInfo = f(input, "XIFreeDeviceInfo", Type.VOID, POINTER)
        val poll = f(c, "poll", INT, POINTER, ULONG, INT)
        val pipe = f(c, "pipe", INT, POINTER)
        val write = f(c, "write", Type.LONG, INT, POINTER, ULONG)
        val read = f(c, "read", Type.LONG, INT, POINTER, ULONG)
    }

    /** One of a device's axes: its number, and what it gives from least to most. */
    internal class Axis(val number: Int, val least: Double, val most: Double) {
        var value = Double.NaN
    }

    /** A pen's device: its axes, null for those it lacks, and which of its first three buttons are down. */
    internal class Pen(val eraser: Boolean, val pressure: Axis?, val tiltX: Axis?, val tiltY: Axis?) {
        private val axes = listOfNotNull(pressure, tiltX, tiltY)
        private val down = BooleanArray(4)

        /** Whether it touches or holds a button. */
        val holds: Boolean get() = down.any { it }

        fun button(number: Int, pressed: Boolean) {
            if (number in 1..3) down[number] = pressed
        }

        /** Takes the axes an event tells, those whose bits are set in the [bytes] at [mask], each one's value in turn at [values]. */
        fun axes(bytes: Int, mask: Long, values: Long) {
            var index = 0
            for (number in 0 until bytes * 8) {
                if (MemoryUtil.memGetByte(mask + number / 8).toInt() and (1 shl (number % 8)) == 0) continue
                val value = MemoryUtil.memGetDouble(values + index++ * 8L)
                for (axis in axes) if (axis.number == number) axis.value = value
            }
        }

        fun reading(at: Offset, timeMillis: Long): PenReading {
            val touches = down[1]
            fun lean(axis: Axis?) = axis?.value?.takeIf { !it.isNaN() }?.coerceIn(-90.0, 90.0)?.toFloat() ?: 0f
            return PenReading(
                PenSample(
                    position = at,
                    pressure = when {
                        !touches -> 0f
                        pressure == null || pressure.value.isNaN() -> 1f
                        else -> ((pressure.value - pressure.least) / (pressure.most - pressure.least)).toFloat().coerceIn(0f, 1f)
                    },
                    contact = touches,
                    eraser = eraser,
                    tiltX = lean(tiltX),
                    tiltY = lean(tiltY),
                    rotation = 0f,
                    timeMillis = timeMillis,
                ),
                barrel = down[3],
                click = if (down[2]) PointerButton.Tertiary else if (down[3] && !touches) PointerButton.Secondary else null,
            )
        }
    }

    /** The connection every window's pens are read through, on its thread from the first window on. */
    private class Server(private val calls: Calls, private val display: Long, private val opcode: Int, private val wake: IntArray) {
        private val asked = ConcurrentLinkedQueue<() -> Unit>()
        private val windows = ConcurrentHashMap<Long, X11Pens>()
        private val pens = HashMap<Int, Pen>()

        fun ask(work: () -> Unit) {
            asked += work
            MemoryStack.stackPush().use { calls.write.call(wake[1].toLong(), MemoryUtil.memAddress(it.bytes(1)), 1L) }
        }

        fun add(pens: X11Pens) = ask {
            windows[pens.window] = pens
            for (device in this.pens.keys) listen(pens.window, device, PEN_EVENTS)
        }

        fun lookAgain() = ask(::findPens)

        fun remove(pens: X11Pens) = ask { windows.remove(pens.window, pens) }

        fun run() {
            val event = MemoryUtil.nmemCalloc(1, XEVENT_SIZE)
            // Two pollfds: fd, events (POLLIN), revents.
            val polled = MemoryUtil.nmemCalloc(2, 8)
            MemoryUtil.memPutInt(polled, calls.connectionNumber.call(display).toInt())
            MemoryUtil.memPutShort(polled + 4, POLLIN)
            MemoryUtil.memPutInt(polled + 8, wake[0])
            MemoryUtil.memPutShort(polled + 12, POLLIN)
            listen(calls.defaultRoot.call(display), ALL_DEVICES, intArrayOf(HIERARCHY_CHANGED))
            findPens()
            while (true) {
                while (true) asked.poll()?.invoke() ?: break
                while (calls.pending.call(display) > 0) {
                    calls.nextEvent.call(display, event)
                    read(event)
                }
                calls.poll.call(polled, 2, -1)
                if (MemoryUtil.memGetShort(polled + 14) != 0.toShort()) {
                    MemoryStack.stackPush().use { calls.read.call(wake[0].toLong(), MemoryUtil.memAddress(it.malloc(64)), 64L) }
                }
                // The server is gone, and the program's windows with it.
                if (MemoryUtil.memGetShort(polled + 6).toInt() and (POLLERR or POLLHUP) != 0) return
            }
        }

        /** Has the server tell this connection of [events] of [device] over [window]. */
        private fun listen(window: Long, device: Int, events: IntArray) = MemoryStack.stackPush().use { stack ->
            // XIEventMask: deviceid, mask_len, mask.
            val bits = stack.calloc(4)
            for (event in events) bits.put(event / 8, (bits.get(event / 8).toInt() or (1 shl (event % 8))).toByte())
            val mask = stack.ncalloc(8, 1, 16)
            MemoryUtil.memPutInt(mask, device)
            MemoryUtil.memPutInt(mask + 4, bits.capacity())
            MemoryUtil.memPutAddress(mask + 8, MemoryUtil.memAddress(bits))
            calls.select.call(display, window, mask, 1)
            calls.flush.call(display)
        }

        /** The pens there are now: some come only as the pen first nears its tablet. */
        private fun findPens() = MemoryStack.stackPush().use { stack ->
            fun atom(name: String) = calls.internAtom.call(display, MemoryUtil.memAddress(stack.ASCII(name)), 1)
            val labels = Labels(atom("Abs Pressure"), atom("Abs Tilt X"), atom("Abs Tilt Y"))
            val count = stack.mallocInt(1)
            val infos = calls.queryDevice.call(display, ALL_DEVICES.toLong(), MemoryUtil.memAddress(count))
            if (infos == NULL) return@use
            val found = HashMap<Int, Pen>()
            for (i in 0 until count.get(0)) {
                val info = infos + i * DEVICE_INFO_SIZE
                pen(info, labels)?.let { found[MemoryUtil.memGetInt(info)] = it }
            }
            calls.freeDeviceInfo.call(infos)
            pens.keys.retainAll(found.keys)
            for ((device, pen) in found) {
                if (device in pens) continue
                pens[device] = pen
                for (window in windows.keys) listen(window, device, PEN_EVENTS)
            }
        }

        private fun read(event: Long) {
            // XGenericEventCookie: type, serial, send_event, display, extension, evtype, cookie, data.
            if (MemoryUtil.memGetInt(event) != Xlib.GENERIC_EVENT || MemoryUtil.memGetInt(event + 32) != opcode) return
            if (calls.getEventData.call(display, event) == 0L) return
            try {
                val kind = MemoryUtil.memGetInt(event + 36)
                val data = MemoryUtil.memGetAddress(event + 48)
                if (kind == HIERARCHY_CHANGED) return findPens()
                val pen = pens[MemoryUtil.memGetInt(data + 48)] ?: return
                val window = windows[MemoryUtil.memGetLong(data + 72)] ?: return
                message(kind, data, pen)?.let(window::say)
            } finally {
                calls.freeEventData.call(display, event)
            }
        }
    }

    /** The atoms of the axes a pen has, as drivers label them; 0 where no device has one. */
    internal class Labels(val pressure: Long, val tiltX: Long, val tiltY: Long)

    companion object {
        private const val SAME_MOMENT_NANOS = 60_000_000L
        private const val XEVENT_SIZE = 192L
        private const val POLLIN: Short = 1
        private const val POLLERR = 8
        private const val POLLHUP = 16

        private const val ALL_DEVICES = 0
        private const val SLAVE_POINTER = 3
        private const val VALUATOR_CLASS = 2
        internal const val DEVICE_INFO_SIZE = 40L

        // XInput 2's events.
        internal const val BUTTON_PRESS = 4
        internal const val BUTTON_RELEASE = 5
        internal const val MOTION = 6
        internal const val LEAVE = 8
        private const val HIERARCHY_CHANGED = 11
        private val PEN_EVENTS = intArrayOf(BUTTON_PRESS, BUTTON_RELEASE, MOTION, LEAVE)

        /** Whether XTest's pointer is taken for a pen without pressure, so a test can draw with it. */
        @Volatile
        internal var testPen = false
            set(value) {
                field = value
                server?.lookAgain()
            }

        private val server: Server? by lazy { runCatching(::connect).getOrNull() }

        private fun connect(): Server? {
            LwjglSetup.ensure()
            val calls = Calls()
            val display = Xlib.openDisplay()
            if (display == NULL) return null
            return MemoryStack.stackPush().use { stack ->
                val ints = stack.callocInt(5)
                val at = MemoryUtil.memAddress(ints)
                val named = calls.queryExtension.call(display, MemoryUtil.memAddress(stack.ASCII("XInputExtension")), at, at + 4, at + 8) != 0L
                ints.put(3, 2).put(4, 2)
                val fds = stack.callocInt(2)
                if (!named || calls.version.call(display, at + 12, at + 16) != 0L || calls.pipe.call(MemoryUtil.memAddress(fds)) != 0L) {
                    Xlib.closeDisplay(display)
                    return null
                }
                Server(calls, display, ints.get(0), intArrayOf(fds.get(0), fds.get(1))).also { server ->
                    Thread(server::run, "pens").apply { isDaemon = true }.start()
                }
            }
        }

        fun open(canvas: Canvas, arrived: (List<PenMessage>) -> Unit): X11Pens? {
            val window = NativeWindow.of(canvas).takeIf { it != 0L } ?: return null
            val server = server ?: return null
            return X11Pens(window, arrived).also(server::add)
        }

        /**
         * The pen the XIDeviceInfo at [info] tells of; null for what is no pen: a device that says no pressure, or one of
         * the server's own pointers. A tablet's eraser is a device of its own, named so by every driver.
         */
        internal fun pen(info: Long, labels: Labels): Pen? {
            // XIDeviceInfo: deviceid, name, use, attachment, enabled, num_classes, classes.
            if (MemoryUtil.memGetInt(info + 16) != SLAVE_POINTER) return null
            val name = MemoryUtil.memUTF8(MemoryUtil.memGetAddress(info + 8))
            val classes = MemoryUtil.memGetAddress(info + 32)
            fun axis(label: Long): Axis? {
                if (label == 0L) return null
                for (i in 0 until MemoryUtil.memGetInt(info + 28)) {
                    // XIValuatorClassInfo: type, sourceid, number, label, min, max, value, resolution, mode.
                    val type = MemoryUtil.memGetAddress(classes + i * 8L)
                    if (MemoryUtil.memGetInt(type) != VALUATOR_CLASS || MemoryUtil.memGetLong(type + 16) != label) continue
                    val least = MemoryUtil.memGetDouble(type + 24)
                    val most = MemoryUtil.memGetDouble(type + 32)
                    return if (most > least) Axis(MemoryUtil.memGetInt(type + 8), least, most) else null
                }
                return null
            }
            val pressure = axis(labels.pressure)
            if (pressure == null && !(testPen && name.contains("XTEST"))) return null
            return Pen(name.contains("eraser", ignoreCase = true), pressure, axis(labels.tiltX), axis(labels.tiltY))
        }

        /** What the XIDeviceEvent (or, for a leave, XILeaveEvent) at [data] of [kind] says [pen] did; null for nothing. */
        internal fun message(kind: Int, data: Long, pen: Pen): PenMessage? {
            // XIDeviceEvent: type, serial, send_event, display, extension, evtype, time, deviceid, sourceid, detail, root,
            // event, child, root_x, root_y, event_x, event_y, flags, buttons (mask_len, mask), valuators (mask_len, mask, values).
            when (kind) {
                BUTTON_PRESS -> pen.button(MemoryUtil.memGetInt(data + 56), true)
                BUTTON_RELEASE -> pen.button(MemoryUtil.memGetInt(data + 56), false)
                MOTION -> {}
                // Left mid stroke, the pen still draws here until it lifts, as it holds the pointer.
                LEAVE -> return if (pen.holds) null else PenMessage.Left
                else -> return null
            }
            pen.axes(MemoryUtil.memGetInt(data + 144), MemoryUtil.memGetAddress(data + 152), MemoryUtil.memGetAddress(data + 160))
            val at = Offset(MemoryUtil.memGetDouble(data + 104).toFloat(), MemoryUtil.memGetDouble(data + 112).toFloat())
            return PenMessage.Read(listOf(pen.reading(at, MemoryUtil.memGetLong(data + 40))))
        }
    }
}

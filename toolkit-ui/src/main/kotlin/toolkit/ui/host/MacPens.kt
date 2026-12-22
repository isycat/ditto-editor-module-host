package toolkit.ui.host

import androidx.compose.ui.geometry.Offset
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import toolkit.lwjgl.NativeCallback
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type
import toolkit.ui.host.Objc.id
import toolkit.ui.host.Objc.long
import java.awt.Canvas
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent

/**
 * macOS's pens: AppKit tells a tablet's pressure and lean on the very mouse events it makes of the pen (their subtype
 * says so), and which end of it is near as it nears. One NSEvent monitor of this program's reads them before AWT has the
 * same events; AWT's then say which canvas they are for, and take their readings with them ([copied]).
 */
internal class MacPens private constructor(private val canvas: Canvas) : PenReader {
    override fun copied(e: MouseEvent): List<PenMessage>? {
        val queue = queue
        if (e is MouseWheelEvent || !queue.pens) return null
        if (e.id == MouseEvent.MOUSE_EXITED) return listOf(PenMessage.Left)
        val scale = canvas.graphicsConfiguration?.defaultTransform?.scaleX?.toFloat() ?: 1f
        val origin = if (canvas.isShowing) canvas.locationOnScreen else java.awt.Point(e.xOnScreen - e.x, e.yOnScreen - e.y)
        val given = queue.take(e.id, Offset(e.xOnScreen.toFloat(), e.yOnScreen.toFloat()))
        if (given.isEmpty()) return emptyList()
        return listOf(PenMessage.Read(given.map { it.reading(Offset(origin.x.toFloat(), origin.y.toFloat()), scale) }))
    }

    /** The monitor is the program's, for every window, and stays. */
    override fun close() = Unit

    /** What an event of the pen said: [kind] an NSEventType, [at] on the screen in points, as AWT measures it. */
    internal class Said(
        val kind: Int, val at: Offset, val pressure: Float, val eraser: Boolean, val tiltX: Float, val tiltY: Float, val rotation: Float, val timeMillis: Long,
    ) {
        val lands: Boolean get() = kind == LEFT_DOWN || kind == RIGHT_DOWN
        val lifts: Boolean get() = kind == LEFT_UP || kind == RIGHT_UP
        val hovers: Boolean get() = kind == MOVED

        /** As a reading in a canvas at [origin] on the screen, its points [scale] pixels each. */
        fun reading(origin: Offset, scale: Float): PenReading {
            val touches = !lifts && !hovers
            return PenReading(
                PenSample((at - origin) * scale, if (touches) pressure else 0f, touches, eraser, tiltX, tiltY, rotation, timeMillis),
                barrel = kind == RIGHT_DOWN || kind == RIGHT_DRAGGED,
            )
        }
    }

    /**
     * What the pen said that no AWT event has taken yet. AWT has each event after the monitor, in the same order, but may
     * put several moves in one, and none for what is another window's or a title bar's.
     */
    internal class Queue {
        private val waiting = ArrayDeque<Said>()

        /** Whether the last event was a pen's, rather than a mouse's. */
        @Volatile
        var pens = false
            private set

        /** On AppKit's thread: the pen's, or null for a mouse's. */
        fun add(said: Said?) {
            pens = said != null
            if (said == null) return
            synchronized(this) {
                if (waiting.size == MOST) waiting.removeFirst()
                waiting += said
            }
        }

        /** What an AWT event of [id] at [at], on the screen in points, is made of: a press or release, never of nothing. */
        fun take(id: Int, at: Offset): List<Said> {
            val taken = synchronized(this) { taken(id, at) }
            val kind = when (id) {
                MouseEvent.MOUSE_PRESSED -> LEFT_DOWN
                MouseEvent.MOUSE_RELEASED -> LEFT_UP
                else -> return taken
            }
            return taken.ifEmpty { listOf(Said(kind, at, 0f, false, 0f, 0f, 0f, System.nanoTime() / 1_000_000)) }
        }

        private fun taken(id: Int, at: Offset): List<Said> =
            when (id) {
                MouseEvent.MOUSE_PRESSED -> {
                    // Past what no canvas had, up to the landing this is.
                    val landing = waiting.indexOfFirst { it.lands && (it.at - at).getDistance() <= SAME_PLACE }
                    if (landing < 0) emptyList() else {
                        repeat(landing) { waiting.removeFirst() }
                        listOf(waiting.removeFirst())
                    }
                }
                MouseEvent.MOUSE_RELEASED -> {
                    val lifting = waiting.indexOfFirst { it.lifts }
                    if (lifting < 0) emptyList() else List(lifting + 1) { waiting.removeFirst() }.filter { !it.lands && !it.hovers }
                }
                MouseEvent.MOUSE_DRAGGED -> takeWhile { !it.lands && !it.lifts && !it.hovers }
                MouseEvent.MOUSE_MOVED -> takeWhile { it.hovers }
                else -> emptyList()
            }

        private fun takeWhile(ours: (Said) -> Boolean): List<Said> = buildList {
            while (waiting.isNotEmpty() && ours(waiting.first())) add(waiting.removeFirst())
        }
    }

    companion object {
        // NSEventType.
        internal const val LEFT_DOWN = 1
        internal const val LEFT_UP = 2
        internal const val RIGHT_DOWN = 3
        internal const val RIGHT_UP = 4
        internal const val MOVED = 5
        internal const val LEFT_DRAGGED = 6
        internal const val RIGHT_DRAGGED = 7
        private const val PROXIMITY = 24
        private const val MOUSE_KINDS = (1L shl LEFT_DOWN) or (1L shl LEFT_UP) or (1L shl RIGHT_DOWN) or (1L shl RIGHT_UP) or
            (1L shl MOVED) or (1L shl LEFT_DRAGGED) or (1L shl RIGHT_DRAGGED)

        // NSEventSubtype of a mouse event a tablet made.
        private const val TABLET_POINT = 1L
        private const val TABLET_PROXIMITY = 2L

        /** NSPointingDeviceTypeEraser. */
        private const val ERASER = 3L

        // CGEventField.
        private const val POINT_PRESSURE = 19L
        private const val TILT_X = 20L
        private const val TILT_Y = 21L
        private const val ROTATION = 22L

        /** The most readings kept that no AWT event takes. */
        private const val MOST = 1024

        /** How far, in points, AWT's whole points may place a landing from where it was. */
        private const val SAME_PLACE = 2f

        private val queue = Queue()

        /** Which end was near last. On AppKit's thread. */
        private var eraser = false

        private val graphics by lazy { Objc.load("CoreGraphics") }

        private fun graphics(name: String, returns: Type, vararg arguments: Type) =
            NativeFunction(graphics.getFunctionAddress(name).also { check(it != 0L) { "CoreGraphics has no $name" } }, returns, *arguments)

        /** CGPoint CGEventGetLocation(CGEventRef): from the main screen's top left, in points. */
        private val location by lazy { graphics("CGEventGetLocation", Type.TWO_DOUBLES, Type.POINTER) }

        /** double CGEventGetDoubleValueField(CGEventRef, CGEventField). */
        private val field by lazy { graphics("CGEventGetDoubleValueField", Type.DOUBLE, Type.POINTER, Type.UINT) }

        /** NSEvent *(^)(NSEvent *): the block, then the event, which goes on to the window as it came. */
        private val handler by lazy {
            NativeCallback(Type.POINTER, Type.POINTER, Type.POINTER) { (_, event) ->
                heard(event)
                event
            }
        }

        private val monitored by lazy {
            // Looked up here, so that a system without them says so now rather than at each event.
            location
            field
            Objc.onMain {
                val mask = MOUSE_KINDS or (1L shl PROXIMITY)
                Objc.retain(Objc.obj(Objc.cls("NSEvent"), "addLocalMonitorForEventsMatchingMask:handler:", long(mask), id(Objc.block(handler.address, "@16@?0@8"))))
            }
        }

        fun open(canvas: Canvas): MacPens {
            monitored
            return MacPens(canvas)
        }

        private fun heard(event: Long) {
            val kind = Objc.integer(event, "type").toInt()
            if (kind == PROXIMITY) return near(event)
            when (Objc.send(Type.SHORT, event, "subtype")) {
                TABLET_POINT -> queue.add(said(event, kind, eraser))
                TABLET_PROXIMITY -> near(event)
                else -> queue.add(null)
            }
        }

        private fun near(event: Long) {
            if (Objc.send(Type.BYTE, event, "isEnteringProximity") != 0L) eraser = Objc.integer(event, "pointingDeviceType") == ERASER
        }

        /** What the NSEvent [event], a tablet's of [kind], says. */
        internal fun said(event: Long, kind: Int, eraser: Boolean): Said {
            val quartz = Objc.obj(event, "CGEvent")
            fun value(number: Long) = java.lang.Double.longBitsToDouble(field.call(quartz, number))
            val at = MemoryStack.stackPush().use { stack ->
                val point = stack.nmalloc(8, 16)
                location.callInto(longArrayOf(quartz), point)
                Offset(MemoryUtil.memGetDouble(point).toFloat(), MemoryUtil.memGetDouble(point + 8).toFloat())
            }
            return Said(
                kind, at,
                pressure = value(POINT_PRESSURE).toFloat().coerceIn(0f, 1f),
                eraser = eraser,
                // -1 to 1 for a quarter turn either way, up the tablet being positive.
                tiltX = (value(TILT_X) * 90).toFloat(),
                tiltY = (value(TILT_Y) * -90).toFloat(),
                rotation = value(ROTATION).toFloat(),
                timeMillis = (Objc.double(event, "timestamp") * 1000).toLong(),
            )
        }
    }
}

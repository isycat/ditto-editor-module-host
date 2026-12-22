package toolkit.ui.host

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import org.lwjgl.system.MemoryUtil
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type
import java.awt.event.MouseEvent
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What each system says of a pen, laid out in memory as it lays it out, and the readings made of it. */
class PenReadersTest {
    private val made = ArrayList<Long>()

    private fun memory(size: Int): Long = MemoryUtil.nmemCalloc(1, size.toLong()).also { made += it }

    @AfterTest
    fun free() = made.forEach(MemoryUtil::nmemFree)

    private fun info(flags: Int, pen: Int = 0, mask: Int = 0, pressure: Int = 0, x: Int = 500, y: Int = 400): Long {
        val info = memory(Win32Pens.INFO_SIZE)
        MemoryUtil.memPutInt(info + 12, flags)
        MemoryUtil.memPutInt(info + 48, x)
        MemoryUtil.memPutInt(info + 52, y)
        MemoryUtil.memPutInt(info + 64, 1234)
        MemoryUtil.memPutInt(info + 96, pen)
        MemoryUtil.memPutInt(info + 100, mask)
        MemoryUtil.memPutInt(info + 104, pressure)
        MemoryUtil.memPutInt(info + 112, -30)
        MemoryUtil.memPutInt(info + 116, 45)
        return info
    }

    @Test
    fun windowsPenSaysHowHardAndHowItLeans() {
        val reading = Win32Pens.reading(info(flags = 0x6, mask = 0x1 or 0x4 or 0x8, pressure = 256), left = 100, top = 50, places = null)
        assertEquals(Offset(400f, 350f), reading.sample.position)
        assertEquals(0.25f, reading.sample.pressure)
        assertTrue(reading.sample.contact)
        assertFalse(reading.sample.eraser)
        assertEquals(-30f to 45f, reading.sample.tiltX to reading.sample.tiltY)
        assertEquals(1234, reading.sample.timeMillis)
        assertTrue(Win32Pens.reading(info(flags = 0x6, pen = 0x4), 0, 0, null).sample.eraser)
        // In the air it presses nothing, whatever its driver says; one without a sensor presses fully.
        assertEquals(0f, Win32Pens.reading(info(flags = 0x2, mask = 0x1, pressure = 256), 0, 0, null).sample.pressure)
        assertEquals(1f, Win32Pens.reading(info(flags = 0x6), 0, 0, null).sample.pressure)
    }

    @Test
    fun windowsPlaceIsTheTabletsOwnWhereTheyAgree() {
        val info = info(flags = 0x6)
        MemoryUtil.memPutInt(info + 56, 5_005)
        MemoryUtil.memPutInt(info + 60, 4_004)
        val whole = intArrayOf(0, 0, 19_200, 10_800, 0, 0, 1_920, 1_080)
        assertEquals(Offset(500.5f, 400.4f), Win32Pens.reading(info, 0, 0, whole).sample.position)
        val part = intArrayOf(0, 0, 19_200, 10_800, 0, 0, 960, 540)
        assertEquals(Offset(500f, 400f), Win32Pens.reading(info, 0, 0, part).sample.position)
    }

    @Test
    fun windowsCopiesArePensNotFingersOrMice() {
        assertTrue(Win32Pens.isCopy(0xFF515702L))
        assertTrue(Win32Pens.isCopy(0xFF515702L.toInt().toLong()))
        assertFalse(Win32Pens.isCopy(0xFF515782L))
        assertFalse(Win32Pens.isCopy(0L))
    }

    /** An XIDeviceInfo of [name], with [axes]: each a label's atom, its least and most. */
    private fun device(name: String, use: Int, vararg axes: Triple<Long, Double, Double>): Long {
        val info = memory(X11Pens.DEVICE_INFO_SIZE.toInt())
        val called = memory(name.length + 1)
        name.forEachIndexed { i, c -> MemoryUtil.memPutByte(called + i, c.code.toByte()) }
        val classes = memory(maxOf(1, axes.size) * 8)
        axes.forEachIndexed { i, (label, least, most) ->
            val axis = memory(56)
            MemoryUtil.memPutInt(axis, 2)
            MemoryUtil.memPutInt(axis + 8, i + 2)
            MemoryUtil.memPutLong(axis + 16, label)
            MemoryUtil.memPutDouble(axis + 24, least)
            MemoryUtil.memPutDouble(axis + 32, most)
            MemoryUtil.memPutAddress(classes + i * 8L, axis)
        }
        MemoryUtil.memPutAddress(info + 8, called)
        MemoryUtil.memPutInt(info + 16, use)
        MemoryUtil.memPutInt(info + 28, axes.size)
        MemoryUtil.memPutAddress(info + 32, classes)
        return info
    }

    /** An XIDeviceEvent at ([x], [y]) for the button [detail], telling the axes [told] by number. */
    private fun event(x: Double, y: Double, detail: Int = 0, vararg told: Pair<Int, Double>): Long {
        val event = memory(208)
        val mask = memory(4)
        val values = memory(maxOf(1, told.size) * 8)
        told.forEachIndexed { i, (number, value) ->
            MemoryUtil.memPutByte(mask + number / 8, (MemoryUtil.memGetByte(mask + number / 8).toInt() or (1 shl number % 8)).toByte())
            MemoryUtil.memPutDouble(values + i * 8L, value)
        }
        MemoryUtil.memPutLong(event + 40, 77)
        MemoryUtil.memPutInt(event + 56, detail)
        MemoryUtil.memPutDouble(event + 104, x)
        MemoryUtil.memPutDouble(event + 112, y)
        MemoryUtil.memPutInt(event + 144, 1)
        MemoryUtil.memPutAddress(event + 152, mask)
        MemoryUtil.memPutAddress(event + 160, values)
        return event
    }

    private fun X11Pens.Pen.said(kind: Int, event: Long): PenReading = assertIs<PenMessage.Read>(X11Pens.message(kind, event, this)).readings.single()

    @Test
    fun x11sPensAreDevicesWithPressure() {
        val labels = X11Pens.Labels(pressure = 300, tiltX = 301, tiltY = 302)
        val pressure = Triple(300L, 0.0, 8192.0)
        assertFalse(assertNotNull(X11Pens.pen(device("HUION Kamvas 13 Pen (0)", 3, pressure), labels)).eraser)
        assertTrue(assertNotNull(X11Pens.pen(device("Wacom Intuos Pro M Pen eraser", 3, pressure), labels)).eraser)
        assertNull(X11Pens.pen(device("Logitech Mouse", 3, Triple(200L, 0.0, 1.0)), labels))
        assertNull(X11Pens.pen(device("Virtual core pointer", 1, pressure), labels), "the server's own pointer is no pen")
        assertNull(X11Pens.pen(device("Unlabelled", 3, Triple(0L, 0.0, 1.0)), X11Pens.Labels(0, 0, 0)))
    }

    @Test
    fun x11sPenKeepsWhatAnEventDoesNotTellAgain() {
        val labels = X11Pens.Labels(pressure = 300, tiltX = 301, tiltY = 302)
        val pen = assertNotNull(X11Pens.pen(device("Pen", 3, Triple(300L, 0.0, 1000.0), Triple(301L, -64.0, 63.0), Triple(302L, -64.0, 63.0)), labels))
        val air = pen.said(X11Pens.MOTION, event(10.25, 20.5, 0, 2 to 0.0, 3 to 12.0, 4 to -7.0))
        assertEquals(Offset(10.25f, 20.5f), air.sample.position)
        assertFalse(air.sample.contact)
        assertEquals(12f to -7f, air.sample.tiltX to air.sample.tiltY)
        assertEquals(0.5f, pen.said(X11Pens.BUTTON_PRESS, event(11.0, 20.0, 1, 2 to 500.0)).sample.pressure)
        // Moved without its pressure changing, which the server then leaves out.
        val moved = pen.said(X11Pens.MOTION, event(12.0, 20.0))
        assertEquals(0.5f, moved.sample.pressure)
        assertEquals(12f, moved.sample.tiltX)
        assertNull(X11Pens.message(X11Pens.LEAVE, event(0.0, 0.0), pen), "it draws on past the window's edge")
        assertFalse(pen.said(X11Pens.BUTTON_RELEASE, event(12.0, 20.0, 1)).sample.contact)
        assertEquals(PenMessage.Left, X11Pens.message(X11Pens.LEAVE, event(0.0, 0.0), pen))
    }

    @Test
    fun x11sBarrelButtonsClickAsTheirDriverSaysThem() {
        val pen = X11Pens.Pen(false, null, null, null)
        assertEquals(PointerButton.Tertiary, pen.said(X11Pens.BUTTON_PRESS, event(0.0, 0.0, 2)).click)
        pen.said(X11Pens.BUTTON_RELEASE, event(0.0, 0.0, 2))
        val right = pen.said(X11Pens.BUTTON_PRESS, event(0.0, 0.0, 3))
        assertEquals(PointerButton.Secondary, right.click)
        assertTrue(pen.said(X11Pens.BUTTON_PRESS, event(0.0, 0.0, 1)).barrel)
    }

    private fun said(kind: Int, x: Float, pressure: Float = 0.5f) = MacPens.Said(kind, Offset(x, 0f), pressure, false, 0f, 0f, 0f, 0L)

    @Test
    fun macosEventsTakeTheReadingsTheyAreMadeOf() {
        val queue = MacPens.Queue()
        assertFalse(queue.pens)
        // All of a stroke said before AWT's thread has the first of its events, which joined the moves.
        for (said in listOf(said(MacPens.MOVED, 1f), said(MacPens.LEFT_DOWN, 2f), said(MacPens.LEFT_DRAGGED, 3f), said(MacPens.LEFT_DRAGGED, 4f), said(MacPens.LEFT_UP, 5f), said(MacPens.MOVED, 6f))) queue.add(said)
        assertTrue(queue.pens)
        fun take(id: Int, x: Float) = queue.take(id, Offset(x, 0f)).map { it.at.x }
        assertEquals(listOf(1f), take(MouseEvent.MOUSE_MOVED, 1f))
        assertEquals(listOf(2f), take(MouseEvent.MOUSE_PRESSED, 2f))
        assertEquals(listOf(3f, 4f), take(MouseEvent.MOUSE_DRAGGED, 4f))
        assertEquals(listOf(5f), take(MouseEvent.MOUSE_RELEASED, 5f))
        assertEquals(listOf(6f), take(MouseEvent.MOUSE_MOVED, 6f))
        queue.add(null)
        assertFalse(queue.pens)
    }

    @Test
    fun macosTitleBarsClickIsNoCanvass() {
        val queue = MacPens.Queue()
        for (said in listOf(said(MacPens.LEFT_DOWN, 100f), said(MacPens.LEFT_UP, 100f), said(MacPens.MOVED, 50f), said(MacPens.LEFT_DOWN, 10f, 0.75f))) queue.add(said)
        assertEquals(emptyList(), queue.take(MouseEvent.MOUSE_MOVED, Offset(50f, 0f)))
        assertEquals(listOf(0.75f), queue.take(MouseEvent.MOUSE_PRESSED, Offset(10f, 0f)).map { it.pressure })
        // A press is never lost, whatever became of its reading.
        assertTrue(queue.take(MouseEvent.MOUSE_PRESSED, Offset(10f, 0f)).single().lands)
    }

    /** An NSEvent made of a Quartz event with a tablet's fields set, as a tablet's driver makes one. */
    @Test
    fun macosPenSaysHowHardOnTheMousesEvent() {
        org.junit.Assume.assumeTrue("macOS", System.getProperty("os.name").orEmpty().startsWith("Mac"))
        val graphics = Objc.load("CoreGraphics")
        fun f(name: String, returns: Type, vararg arguments: Type) = NativeFunction(graphics.getFunctionAddress(name), returns, *arguments)
        val create = f("CGEventCreateMouseEvent", Type.POINTER, Type.POINTER, Type.UINT, Type.TWO_DOUBLES, Type.UINT)
        val whole = f("CGEventSetIntegerValueField", Type.VOID, Type.POINTER, Type.UINT, Type.LONG)
        val real = f("CGEventSetDoubleValueField", Type.VOID, Type.POINTER, Type.UINT, Type.DOUBLE)
        val point = memory(16)
        MemoryUtil.memPutDouble(point, 120.0)
        MemoryUtil.memPutDouble(point + 8, 80.0)
        Objc.pool {
            val quartz = create.call(0L, MacPens.LEFT_DOWN.toLong(), point, 0L)
            // kCGMouseEventSubtype: a tablet's point; then its pressure and lean.
            whole.call(quartz, 7L, 1L)
            real.call(quartz, 19L, 0.5.toRawBits())
            real.call(quartz, 20L, 0.5.toRawBits())
            real.call(quartz, 21L, 0.5.toRawBits())
            val event = Objc.obj(Objc.cls("NSEvent", "AppKit"), "eventWithCGEvent:", Objc.id(quartz))
            assertEquals(1L, Objc.send(Type.SHORT, event, "subtype"))
            val said = MacPens.said(event, Objc.integer(event, "type").toInt(), eraser = false)
            assertTrue(said.lands)
            assertEquals(0.5f, said.pressure, 0.01f)
            assertEquals(45f, said.tiltX, 0.5f)
            assertEquals(-45f, said.tiltY, 0.5f)
            assertEquals(Offset(40f, 20f), said.reading(Offset(100f, 70f), 2f).sample.position)
        }
    }

    @Test
    fun readingsThatWaitedTogetherMakeOneMessage() {
        val reading = PenReading(PenSample(Offset.Zero, 0f, false, false, 0f, 0f, 0f, 0L))
        val joined = PenMessages.joined(listOf(PenMessage.Read(listOf(reading)), PenMessage.Read(listOf(reading, reading)), PenMessage.Left, PenMessage.Read(listOf(reading))))
        assertEquals(listOf(3, null, 1), joined.map { (it as? PenMessage.Read)?.readings?.size })
    }
}

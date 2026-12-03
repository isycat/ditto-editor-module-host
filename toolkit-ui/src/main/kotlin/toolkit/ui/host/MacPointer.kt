package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil.memAddress
import toolkit.lwjgl.NativeCallback
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type
import toolkit.ui.host.Objc.id
import toolkit.ui.host.Objc.long
import java.awt.Component
import java.awt.Rectangle

/**
 * macOS's pointer ([PointerSystem]), through Quartz's events (CoreGraphics) and AppKit's: positions are the screen's in
 * points, as AWT's are, so a window lies where AWT says; the pointer is moved by CGWarpMouseCursorPosition. macOS keeps
 * no pointer within a rectangle: while the mouse's motion is taken ([rawMotion]) the pointer is held still instead, cut
 * from the mouse (CGAssociateMouseAndMouseCursorPosition), as games hold it, so it never leaves the view; without it the
 * view brings it back to its middle as it strays. The mouse's motion is AppKit's events' deltas (an NSEvent monitor),
 * which go on as the pointer stands still.
 */
internal object MacPointer : PointerSystem {
    private val graphics by lazy { Objc.load("CoreGraphics") }

    private fun graphics(name: String, returns: Type, vararg arguments: Type) =
        NativeFunction(graphics.getFunctionAddress(name).also { check(it != 0L) { "CoreGraphics has no $name" } }, returns, *arguments)

    /** CGError CGWarpMouseCursorPosition(CGPoint). */
    private val warp by lazy { graphics("CGWarpMouseCursorPosition", Type.INT, Type.TWO_DOUBLES) }

    /** CGError CGAssociateMouseAndMouseCursorPosition(boolean_t). */
    private val associate by lazy { graphics("CGAssociateMouseAndMouseCursorPosition", Type.INT, Type.INT) }

    /** Whether the pointer is held still while the mouse's motion is taken. */
    private var still = false

    override fun screenPixels(component: Component): Rectangle? =
        if (!component.isShowing) null else Rectangle(component.locationOnScreen, component.size)

    override fun moveTo(x: Int, y: Int): Boolean {
        val moved = MemoryStack.stackPush().use { stack ->
            warp.call(memAddress(stack.doubles(x.toDouble(), y.toDouble()))) == 0L
        }
        // A warp leaves the pointer deaf to the mouse a while; associating it again (or keeping it held) ends that.
        associate.call(if (still) 0L else 1L)
        return moved
    }

    /** macOS keeps no pointer within a rectangle: held still while motion is taken, else brought back by the view. */
    override fun confine(area: Rectangle): Boolean = false

    override fun free() {}

    override fun rawMotion(component: Component, take: (dx: Int, dy: Int) -> Unit): AutoCloseable? {
        if (!component.isShowing) return null
        val monitor = Monitor(take)
        still = true
        associate.call(0L)
        return AutoCloseable {
            still = false
            associate.call(1L)
            monitor.close()
        }
    }

    /**
     * An NSEvent monitor of this application's mouse moves and drags, giving their deltas to [take] on AppKit's thread,
     * whole points at a time, the rest kept for the next. Added and removed on the main thread, as AppKit asks.
     */
    private class Monitor(private val take: (dx: Int, dy: Int) -> Unit) : AutoCloseable {
        // NSEvent *(^)(NSEvent *): the block, then the event, which goes on to the window as it came.
        private val handler = NativeCallback(Type.POINTER, Type.POINTER, Type.POINTER) { (_, event) ->
            moved(event)
            event
        }
        private val block = Objc.block(handler.address, "@16@?0@8")

        /** The monitor AppKit gave (retained), on the main thread only. */
        private var monitor = 0L
        private var restX = 0.0
        private var restY = 0.0

        init {
            Objc.onMain {
                monitor = Objc.retain(Objc.obj(Objc.cls("NSEvent"), "addLocalMonitorForEventsMatchingMask:handler:", long(MOTION_MASK), id(block)))
            }
        }

        private fun moved(event: Long) {
            val type = Objc.integer(event, "type")
            if (MOTION_MASK and (1L shl type.toInt()) == 0L) return
            // Points the mouse moved, y down, as AWT's are: the event's own, not where the pointer is.
            restX += Objc.double(event, "deltaX")
            restY += Objc.double(event, "deltaY")
            val wholeX = restX.toInt()
            val wholeY = restY.toInt()
            restX -= wholeX
            restY -= wholeY
            if (wholeX != 0 || wholeY != 0) take(wholeX, wholeY)
        }

        /** Removes the monitor, then frees its block and callback: after it was added, as the main queue runs in order. */
        override fun close() = Objc.onMain {
            if (monitor != 0L) {
                Objc.call(Objc.cls("NSEvent"), "removeMonitor:", id(monitor))
                Objc.release(monitor)
                monitor = 0L
            }
            Objc.freeBlock(block)
            handler.close()
        }
    }

    /** NSEventMaskMouseMoved and the left, right and other buttons' drags (NSEventType 5, 6, 7, 27). */
    private const val MOTION_MASK = (1L shl 5) or (1L shl 6) or (1L shl 7) or (1L shl 27)
}

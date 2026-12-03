package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil.memAddress
import org.lwjgl.system.linux.LinuxLibrary
import org.lwjgl.system.linux.X11
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.LONG
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.ULONG
import toolkit.lwjgl.NativeFunction.Type.VOID
import java.awt.Component
import java.awt.Rectangle

/**
 * Windows' shapes on X11, its counterpart of Windows' window regions: a window cut to outlines ([clip]) and a window's
 * corners rounded ([round]), through the Shape extension. Nothing a window draws outside its shape shows, and pointer presses there go to what lies under
 * it, as on Windows.
 *
 * AWT draws a framed window in a window of its own inside its shell; a top-level window's shape is set on each of the
 * windows from the one AWT draws in up to the one the window manager manages (or the screen holds, where none does),
 * so the shell's own pixels round it do not show past the cut.
 *
 * Through a connection of its own, each call whole under a lock; the calls do nothing where the server lacks Shape.
 */
internal object X11Shape {
    private class Calls {
        private val x11 = X11.getLibrary()
        private val ext = LinuxLibrary("libXext.so.6")

        private fun f(library: org.lwjgl.system.SharedLibrary, name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type): NativeFunction =
            NativeFunction(library.getFunctionAddress(name).also { check(it != 0L) { "${library.name} has no $name" } }, returns, *arguments)

        val queryExtension = f(ext, "XShapeQueryExtension", INT, POINTER, POINTER, POINTER)
        val combineRegion = f(ext, "XShapeCombineRegion", VOID, POINTER, ULONG, INT, INT, INT, POINTER, INT)
        val combineMask = f(ext, "XShapeCombineMask", VOID, POINTER, ULONG, INT, INT, INT, ULONG, INT)
        val polygonRegion = f(x11, "XPolygonRegion", POINTER, POINTER, INT, INT)
        val createRegion = f(x11, "XCreateRegion", POINTER)
        val xorRegion = f(x11, "XXorRegion", INT, POINTER, POINTER, POINTER)
        val destroyRegion = f(x11, "XDestroyRegion", INT, POINTER)
        val getGeometry = f(x11, "XGetGeometry", INT, POINTER, ULONG, POINTER, POINTER, POINTER, POINTER, POINTER, POINTER, POINTER)
        val translate = f(x11, "XTranslateCoordinates", INT, POINTER, ULONG, ULONG, INT, INT, POINTER, POINTER, POINTER)
        val queryTree = f(x11, "XQueryTree", INT, POINTER, ULONG, POINTER, POINTER, POINTER, POINTER)
        val internAtom = f(x11, "XInternAtom", ULONG, POINTER, POINTER, INT)
        val getProperty = f(x11, "XGetWindowProperty", INT, POINTER, ULONG, ULONG, LONG, LONG, INT, ULONG, POINTER, POINTER, POINTER, POINTER, POINTER)
        val sync = f(x11, "XSync", INT, POINTER, INT)
        val defaultRoot = f(x11, "XDefaultRootWindow", ULONG, POINTER)
        val free = f(x11, "XFree", INT, POINTER)
    }

    private class Connection(val calls: Calls, val display: Long, val root: Long, val wmState: Long)

    private val connection: Connection? by lazy {
        if (!System.getProperty("os.name").orEmpty().startsWith("Linux") || System.getenv("DISPLAY").isNullOrEmpty()) return@lazy null
        val calls = runCatching { LwjglSetup.ensure(); Calls() }.getOrNull() ?: return@lazy null
        val display = X11.XOpenDisplay(null as CharSequence?)
        if (display == 0L) return@lazy null
        MemoryStack.stackPush().use { stack ->
            if (calls.queryExtension.call(display, memAddress(stack.mallocInt(1)), memAddress(stack.mallocInt(1))) == 0L) {
                X11.XCloseDisplay(display)
                return@lazy null
            }
            val wmState = calls.internAtom.call(display, memAddress(stack.ASCII("WM_STATE")), 0L)
            Connection(calls, display, calls.defaultRoot.call(display), wmState)
        }
    }

    /** Whether windows can be shaped here. */
    val available: Boolean get() = connection != null

    /**
     * Cuts [component]'s window to [outlines], polygons in its own pixels, x and y by turns; an outline inside another
     * is a hole (even-odd), as on Windows.
     */
    fun clip(component: Component, outlines: List<IntArray>) {
        if (outlines.isEmpty()) return
        val connection = connection ?: return
        val handle = handleOf(component) ?: return
        val calls = connection.calls
        synchronized(connection) {
            val region = calls.createRegion.call()
            try {
                MemoryStack.stackPush().use { stack ->
                    for (outline in outlines) {
                        val count = outline.size / 2
                        if (count < 3) continue
                        // XPoint: two shorts.
                        val points = stack.mallocShort(count * 2)
                        for (i in 0 until count * 2) points.put(i, outline[i].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                        val polygon = calls.polygonRegion.call(memAddress(points), count.toLong(), EVEN_ODD_RULE)
                        if (polygon == 0L) continue
                        // Each outline flips what it covers: one inside another is a hole.
                        calls.xorRegion.call(region, polygon, region)
                        calls.destroyRegion.call(polygon)
                    }
                }
                for ((window, dx, dy) in shaped(connection, handle, component is java.awt.Window)) {
                    calls.combineRegion.call(connection.display, window, SHAPE_BOUNDING, dx.toLong(), dy.toLong(), region, SHAPE_SET)
                }
            } finally {
                calls.destroyRegion.call(region)
                calls.sync.call(connection.display, 0L)
            }
        }
    }

    /** Takes [component]'s window's cut off: all of it shows again. */
    fun unclip(component: Component) {
        val connection = connection ?: return
        val handle = handleOf(component) ?: return
        synchronized(connection) {
            for ((window, _, _) in shaped(connection, handle, component is java.awt.Window)) {
                connection.calls.combineMask.call(connection.display, window, SHAPE_BOUNDING, 0L, 0L, 0L, SHAPE_SET)
            }
            connection.calls.sync.call(connection.display, 0L)
        }
    }

    private fun boundsOf(connection: Connection, window: Long): Rectangle? = MemoryStack.stackPush().use { stack ->
        val root = stack.mallocLong(1)
        val ints = stack.mallocInt(6)
        val at = memAddress(ints)
        if (connection.calls.getGeometry.call(connection.display, window, memAddress(root), at, at + 4, at + 8, at + 12, at + 16, at + 20) == 0L) return null
        val child = stack.mallocLong(1)
        val screen = stack.mallocInt(2)
        val s = memAddress(screen)
        if (connection.calls.translate.call(connection.display, window, root[0], 0L, 0L, s, s + 4, memAddress(child)) == 0L) return null
        Rectangle(screen[0], screen[1], ints[2], ints[3])
    }

    /**
     * Rounds [component]'s window's corners [radius] pixels, as Windows 11 rounds frameless windows': cut to a rounded
     * rectangle the window's size, or not cut at all where [radius] is 0 (a window filling the screen).
     */
    fun round(component: Component, radius: Int) {
        val connection = connection ?: return
        val handle = handleOf(component) ?: return
        val size = synchronized(connection) { boundsOf(connection, handle) } ?: return
        if (radius <= 0 || size.width <= 2 * radius || size.height <= 2 * radius) return unclip(component)
        val shape = java.awt.geom.RoundRectangle2D.Double(0.0, 0.0, size.width.toDouble(), size.height.toDouble(), 2.0 * radius, 2.0 * radius)
        clip(component, toolkit.ui.outlinesOf(shape))
    }

    /**
     * [window] and, for a top-level window, the windows round it up to the one the window manager manages (the one with
     * WM_STATE) or the screen holds, each with where [window]'s pixels stand in it.
     */
    private fun shaped(connection: Connection, window: Long, topLevel: Boolean): List<Triple<Long, Int, Int>> {
        val out = arrayListOf(Triple(window, 0, 0))
        if (!topLevel || hasWmState(connection, window)) return out
        MemoryStack.stackPush().use { stack ->
            val root = stack.mallocLong(1)
            val parent = stack.mallocLong(1)
            val children = stack.mallocPointer(1)
            val count = stack.mallocInt(1)
            val geometry = stack.mallocInt(6)
            val g = memAddress(geometry)
            val rootOut = stack.mallocLong(1)
            var at = window
            var dx = 0
            var dy = 0
            repeat(8) {
                if (connection.calls.queryTree.call(connection.display, at, memAddress(root), memAddress(parent), memAddress(children), memAddress(count)) == 0L) return out
                children.get(0).takeIf { it != 0L }?.let { connection.calls.free.call(it) }
                val up = parent.get(0)
                if (up == 0L || up == root.get(0)) return out
                // Where this window stands in its parent.
                if (connection.calls.getGeometry.call(connection.display, at, memAddress(rootOut), g, g + 4, g + 8, g + 12, g + 16, g + 20) == 0L) return out
                dx += geometry[0]
                dy += geometry[1]
                out += Triple(up, dx, dy)
                if (hasWmState(connection, up)) return out
                at = up
            }
        }
        return out
    }

    private fun hasWmState(connection: Connection, window: Long): Boolean = MemoryStack.stackPush().use { stack ->
        val type = stack.mallocLong(1)
        val format = stack.mallocInt(1)
        val items = stack.mallocLong(1)
        val after = stack.mallocLong(1)
        val data = stack.mallocPointer(1).put(0, 0L)
        val status = connection.calls.getProperty.call(
            connection.display, window, connection.wmState, 0L, 0L, 0L, ANY_PROPERTY_TYPE,
            memAddress(type), memAddress(format), memAddress(items), memAddress(after), memAddress(data),
        )
        data.get(0).takeIf { it != 0L }?.let { connection.calls.free.call(it) }
        status == 0L && type[0] != 0L
    }

    private fun handleOf(component: Component): Long? =
        if (!component.isDisplayable) null else runCatching { NativeWindow.of(component) }.getOrNull()?.takeIf { it != 0L }

    private const val EVEN_ODD_RULE = 0L
    private const val SHAPE_BOUNDING = 0L
    private const val SHAPE_SET = 0L
    private const val ANY_PROPERTY_TYPE = 0L
}

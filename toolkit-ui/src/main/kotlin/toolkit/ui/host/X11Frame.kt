package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.MemoryUtil.NULL
import org.lwjgl.system.linux.LinuxLibrary
import toolkit.lwjgl.Xlib
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.LONG
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import toolkit.lwjgl.NativeFunction.Type.ULONG
import toolkit.lwjgl.NativeFunction.Type.VOID
import java.awt.Window
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * A window's own title bar on X11, the counterpart of Windows' ([toolkit.ui.CustomTitleBar]): the window is made
 * without the window manager's frame, and the window manager still moves and resizes it, as it does its own frames,
 * snapping and tiling included, through EWMH's _NET_WM_MOVERESIZE: a press on the tab bar's empty part asks it to move
 * the window ([drag]), and a press on the window's edges to resize it from that edge or corner. The edges are input-only
 * X windows of this program's own along the window's sides, on top of AWT's, with the system's resize pointers; they
 * follow the window's size, stay above what AWT makes, and are taken away while the window fills the screen
 * (maximised, full screen), which leaves it nothing to resize from. Their presses come on a thread of their own,
 * through a connection of their own; the move, which AWT's window holds the pointer for, goes through AWT's connection
 * while AWT is locked out of it.
 *
 * [supported] where a window manager runs that offers _NET_WM_MOVERESIZE (every desktop's: GNOME's, KDE's, Xfce's, and
 * XWayland's under them); without one a window keeps the frame it has.
 */
internal object X11Frame {
    private class Calls {
        private val x11 = Xlib.library

        private fun x(name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type): NativeFunction =
            NativeFunction(x11.getFunctionAddress(name).also { check(it != NULL) { "Xlib has no $name" } }, returns, *arguments)

        val defaultRoot = x("XDefaultRootWindow", ULONG, POINTER)
        val internAtom = x("XInternAtom", ULONG, POINTER, POINTER, INT)
        val getProperty = x("XGetWindowProperty", INT, POINTER, ULONG, ULONG, LONG, LONG, INT, ULONG, POINTER, POINTER, POINTER, POINTER, POINTER)
        val changeProperty = x("XChangeProperty", INT, POINTER, ULONG, ULONG, ULONG, INT, INT, POINTER, INT)
        val queryTree = x("XQueryTree", INT, POINTER, ULONG, POINTER, POINTER, POINTER, POINTER)
        val queryPointer = x("XQueryPointer", INT, POINTER, ULONG, POINTER, POINTER, POINTER, POINTER, POINTER, POINTER, POINTER)
        val geometry = x("XGetGeometry", INT, POINTER, ULONG, POINTER, POINTER, POINTER, POINTER, POINTER, POINTER, POINTER)
        val translate = x("XTranslateCoordinates", INT, POINTER, ULONG, ULONG, INT, INT, POINTER, POINTER, POINTER)
        val createWindow = x("XCreateWindow", ULONG, POINTER, ULONG, INT, INT, UINT, UINT, UINT, INT, UINT, POINTER, ULONG, POINTER)
        val destroyWindow = x("XDestroyWindow", INT, POINTER, ULONG)
        val move = x("XMoveWindow", INT, POINTER, ULONG, INT, INT)
        val moveResize = x("XMoveResizeWindow", INT, POINTER, ULONG, INT, INT, UINT, UINT)
        val mapWindow = x("XMapWindow", INT, POINTER, ULONG)
        val unmapWindow = x("XUnmapWindow", INT, POINTER, ULONG)
        val raiseWindow = x("XRaiseWindow", INT, POINTER, ULONG)
        val selectInput = x("XSelectInput", INT, POINTER, ULONG, LONG)
        val fontCursor = x("XCreateFontCursor", ULONG, POINTER, UINT)
        val ungrabPointer = x("XUngrabPointer", INT, POINTER, ULONG)
        val sendEvent = x("XSendEvent", INT, POINTER, ULONG, INT, LONG, POINTER)
        val flush = x("XFlush", INT, POINTER)
        val free = x("XFree", INT, POINTER)
        val pending = x("XPending", INT, POINTER)
        val nextEvent = x("XNextEvent", INT, POINTER, POINTER)
        val connectionNumber = x("XConnectionNumber", INT, POINTER)
        private val c = LinuxLibrary("libc.so.6")

        private fun c(name: String, returns: NativeFunction.Type, vararg arguments: NativeFunction.Type): NativeFunction =
            NativeFunction(c.getFunctionAddress(name).also { check(it != NULL) { "libc has no $name" } }, returns, *arguments)

        val poll = c("poll", INT, POINTER, ULONG, INT)
        val pipe = c("pipe", INT, POINTER)
        val write = c("write", LONG, INT, POINTER, ULONG)
        val read = c("read", LONG, INT, POINTER, ULONG)
    }

    private val calls: Calls? by lazy { runCatching { LwjglSetup.ensure(); Calls() }.getOrNull() }

    /** Whether a window manager runs that moves and resizes windows for programs (_NET_WM_MOVERESIZE). */
    val supported: Boolean by lazy {
        val calls = calls ?: return@lazy false
        val display = Xlib.openDisplay()
        if (display == NULL) return@lazy false
        try {
            val root = calls.defaultRoot.call(display)
            val wm = atoms(calls, display, root, atom(calls, display, "_NET_SUPPORTING_WM_CHECK"), XA_WINDOW).firstOrNull()
            wm != null && wm != 0L && atom(calls, display, "_NET_WM_MOVERESIZE") in atoms(calls, display, root, atom(calls, display, "_NET_SUPPORTED"), XA_ATOM)
        } finally {
            Xlib.closeDisplay(display)
        }
    }

    /**
     * Whether the window manager takes a maximised window down to its usual size as its title bar is dragged, as the large
     * desktops' do; Openbox among others would drag it along as large as it is, so there it is done for it ([Edges.takeDown]).
     */
    private val takesDown: Boolean by lazy {
        val calls = calls ?: return@lazy true
        val display = Xlib.openDisplay()
        if (display == NULL) return@lazy true
        try {
            val wm = atoms(calls, display, calls.defaultRoot.call(display), atom(calls, display, "_NET_SUPPORTING_WM_CHECK"), XA_WINDOW).firstOrNull() ?: return@lazy true
            val name = text(calls, display, wm, atom(calls, display, "_NET_WM_NAME"))
            TAKE_DOWN.any { name.contains(it, ignoreCase = true) }
        } finally {
            Xlib.closeDisplay(display)
        }
    }

    /** Edges for each window given them, by its AWT window, for [remove]. */
    private val installed = java.util.concurrent.ConcurrentHashMap<Window, Long>()

    /**
     * Gives [window], made without the window manager's frame and now shown, edges to resize it from: true once it has,
     * false where it cannot.
     */
    fun install(window: Window, scale: Double): Boolean {
        if (!supported || !window.isDisplayable) return false
        val drawable = runCatching { NativeWindow.of(window) }.getOrNull()?.takeIf { it != 0L } ?: return false
        if (installed.putIfAbsent(window, drawable) != null) return true
        val edge = maxOf(2, Math.round(EDGE * scale).toInt())
        val corner = maxOf(edge, Math.round(CORNER * scale).toInt())
        Edges.post { it.add(drawable, edge, corner) }
        return true
    }

    /** Takes [window]'s edges away, as it closes. */
    fun remove(window: Window) {
        val drawable = installed.remove(window) ?: return
        Edges.post { it.drop(drawable) }
    }

    /**
     * Asks the window manager to move [window] from the pointer, as a press on its own title bar does: AWT's window lets
     * go of the pointer, which the window manager then takes until the button goes up.
     */
    fun drag(window: Window) {
        val calls = calls ?: return
        if (!installed.containsKey(window)) return
        runCatching {
            NativeWindow.withAwtDisplay(window) { display, drawable ->
                val shell = client(calls, display, drawable) ?: return@withAwtDisplay
                val root = calls.defaultRoot.call(display)
                val (x, y) = pointer(calls, display, root) ?: return@withAwtDisplay
                calls.ungrabPointer.call(display, CURRENT_TIME)
                if (takesDown || !maximised(calls, display, shell)) return@withAwtDisplay moveResize(calls, display, root, shell, x, y, MOVE)
                calls.flush.call(display)
                Edges.post { it.takeDown(drawable) }
            }
        }
    }

    /**
     * Asks for [window]'s frame, where the window manager draws one, in the desktop's dark variant or its light one, as
     * GTK's own windows do (_GTK_THEME_VARIANT, which GNOME's and other GTK-themed window managers read): Windows'
     * caption colour as near as X11 comes.
     */
    fun themeVariant(window: Window, dark: Boolean) {
        val calls = calls ?: return
        if (!window.isDisplayable) return
        runCatching {
            NativeWindow.withAwtDisplay(window) { display, drawable ->
                val shell = client(calls, display, drawable) ?: return@withAwtDisplay
                MemoryStack.stackPush().use { stack ->
                    val value = stack.UTF8(if (dark) "dark" else "light", false)
                    calls.changeProperty.call(
                        display, shell, atom(calls, display, "_GTK_THEME_VARIANT"), atom(calls, display, "UTF8_STRING"), 8, PROP_MODE_REPLACE,
                        MemoryUtil.memAddress(value), value.remaining().toLong(),
                    )
                }
                calls.flush.call(display)
            }
        }
    }

    /** Whether [shell] is maximised both ways. */
    private fun maximised(calls: Calls, display: Long, shell: Long): Boolean {
        val state = atoms(calls, display, shell, atom(calls, display, "_NET_WM_STATE"), XA_ATOM)
        return atom(calls, display, "_NET_WM_STATE_MAXIMIZED_VERT") in state && atom(calls, display, "_NET_WM_STATE_MAXIMIZED_HORZ") in state
    }

    /** Sends the window manager _NET_WM_MOVERESIZE for [shell], from ([x], [y]) on the screen, in [direction]. */
    private fun moveResize(calls: Calls, display: Long, root: Long, shell: Long, x: Int, y: Int, direction: Int) =
        // The first button, asked for by a program as the user's own press on it.
        ask(calls, display, root, shell, "_NET_WM_MOVERESIZE", x.toLong(), y.toLong(), direction.toLong(), 1L, 1L)

    /** Sends the window manager [message] about [shell] with its five [values]. */
    private fun ask(calls: Calls, display: Long, root: Long, shell: Long, message: String, vararg values: Long) {
        MemoryStack.stackPush().use { stack ->
            // XClientMessageEvent: type, serial, send_event, display, window, message_type, format, data.l[5].
            val event = stack.ncalloc(8, 1, XEVENT_SIZE.toInt())
            MemoryUtil.memPutInt(event, CLIENT_MESSAGE)
            MemoryUtil.memPutInt(event + 16, 1)
            MemoryUtil.memPutAddress(event + 24, display)
            MemoryUtil.memPutLong(event + 32, shell)
            MemoryUtil.memPutLong(event + 40, atom(calls, display, message))
            MemoryUtil.memPutInt(event + 48, 32)
            values.forEachIndexed { i, value -> MemoryUtil.memPutLong(event + 56 + i * 8L, value) }
            calls.sendEvent.call(display, root, 0, SUBSTRUCTURE_REDIRECT or SUBSTRUCTURE_NOTIFY, event)
            calls.flush.call(display)
        }
    }

    private fun pointer(calls: Calls, display: Long, root: Long): Pair<Int, Int>? = MemoryStack.stackPush().use { stack ->
        val windows = stack.mallocLong(2)
        val at = stack.mallocInt(4)
        val mask = stack.mallocInt(1)
        val base = MemoryUtil.memAddress(at)
        if (calls.queryPointer.call(display, root, MemoryUtil.memAddress(windows), MemoryUtil.memAddress(windows) + 8, base, base + 4, base + 8, base + 12, MemoryUtil.memAddress(mask)) == 0L) null
        else at.get(0) to at.get(1)
    }

    /** Whether the mouse's first button is down. */
    private fun pressed(calls: Calls, display: Long, root: Long): Boolean = MemoryStack.stackPush().use { stack ->
        val windows = MemoryUtil.memAddress(stack.mallocLong(2))
        val at = MemoryUtil.memAddress(stack.mallocInt(4))
        val mask = stack.mallocInt(1)
        calls.queryPointer.call(display, root, windows, windows + 8, at, at + 4, at + 8, at + 12, MemoryUtil.memAddress(mask)) != 0L && mask.get(0) and BUTTON_1 != 0
    }

    private fun atom(calls: Calls, display: Long, name: String): Long = MemoryStack.stackPush().use { stack ->
        calls.internAtom.call(display, MemoryUtil.memAddress(stack.ASCII(name)), 0)
    }

    /** [property] of [window], a list of 32-bit values (atoms, windows) of [type]; empty if it has none. */
    private fun atoms(calls: Calls, display: Long, window: Long, property: Long, type: Long): List<Long> = MemoryStack.stackPush().use { stack ->
        val actualType = stack.mallocLong(1)
        val format = stack.mallocInt(1)
        val count = stack.mallocLong(1)
        val after = stack.mallocLong(1)
        val data = stack.mallocPointer(1)
        val read = calls.getProperty.call(
            display, window, property, 0, MAX_ITEMS, 0, type, MemoryUtil.memAddress(actualType), MemoryUtil.memAddress(format),
            MemoryUtil.memAddress(count), MemoryUtil.memAddress(after), MemoryUtil.memAddress(data),
        )
        val values = data.get(0)
        try {
            if (read != 0L || values == NULL || format.get(0) != 32) emptyList()
            // Format 32 comes as C longs.
            else List(count.get(0).toInt()) { MemoryUtil.memGetLong(values + it * 8L) }
        } finally {
            if (values != NULL) calls.free.call(values)
        }
    }

    /** [property] of [window], text in UTF-8; empty if it has none. */
    private fun text(calls: Calls, display: Long, window: Long, property: Long): String = MemoryStack.stackPush().use { stack ->
        val actualType = stack.mallocLong(1)
        val format = stack.mallocInt(1)
        val count = stack.mallocLong(1)
        val after = stack.mallocLong(1)
        val data = stack.mallocPointer(1)
        val read = calls.getProperty.call(
            display, window, property, 0, MAX_ITEMS, 0, ANY_PROPERTY_TYPE, MemoryUtil.memAddress(actualType), MemoryUtil.memAddress(format),
            MemoryUtil.memAddress(count), MemoryUtil.memAddress(after), MemoryUtil.memAddress(data),
        )
        val bytes = data.get(0)
        try {
            if (read != 0L || bytes == NULL || format.get(0) != 8) "" else MemoryUtil.memUTF8(bytes, count.get(0).toInt())
        } finally {
            if (bytes != NULL) calls.free.call(bytes)
        }
    }

    /**
     * The client window holding [drawable], the one the window manager manages: the nearest from it upwards with WM_PROTOCOLS,
     * which AWT gives its window as it makes it, or WM_STATE, which the window manager gives those it manages. That comes late:
     * for a moment the window lies in the window manager's frame without it, and the frame is never the one: whatever is made in
     * it is taken for a window of the program's. Null where there is none.
     */
    private fun client(calls: Calls, display: Long, drawable: Long): Long? {
        val marks = listOf(atom(calls, display, "WM_PROTOCOLS"), atom(calls, display, "WM_STATE"))
        var at = drawable
        repeat(MAX_DEPTH) {
            if (marks.any { hasProperty(calls, display, at, it) }) return at
            val (root, parent) = parent(calls, display, at) ?: return null
            if (parent == root || parent == NULL) return null
            at = parent
        }
        return null
    }

    private fun hasProperty(calls: Calls, display: Long, window: Long, property: Long): Boolean = MemoryStack.stackPush().use { stack ->
        val actualType = stack.mallocLong(1)
        val format = stack.mallocInt(1)
        val count = stack.mallocLong(1)
        val after = stack.mallocLong(1)
        val data = stack.mallocPointer(1)
        val read = calls.getProperty.call(
            display, window, property, 0, 0, 0, ANY_PROPERTY_TYPE, MemoryUtil.memAddress(actualType), MemoryUtil.memAddress(format),
            MemoryUtil.memAddress(count), MemoryUtil.memAddress(after), MemoryUtil.memAddress(data),
        )
        data.get(0).takeIf { it != NULL }?.let { calls.free.call(it) }
        read == 0L && actualType.get(0) != 0L
    }

    /** [window]'s root and parent. */
    private fun parent(calls: Calls, display: Long, window: Long): Pair<Long, Long>? = MemoryStack.stackPush().use { stack ->
        val root = stack.mallocLong(1)
        val parent = stack.mallocLong(1)
        val children = stack.mallocPointer(1)
        val count = stack.mallocInt(1)
        if (calls.queryTree.call(display, window, MemoryUtil.memAddress(root), MemoryUtil.memAddress(parent), MemoryUtil.memAddress(children), MemoryUtil.memAddress(count)) == 0L) {
            return null
        }
        children.get(0).takeIf { it != NULL }?.let { calls.free.call(it) }
        root.get(0) to parent.get(0)
    }

    /**
     * The edges of every window given them, on a thread and connection of their own: made, kept in place and above
     * AWT's windows, and their presses turned into the window manager's resizes. Work for it comes through [post].
     */
    private class Edges(private val calls: Calls, private val display: Long) {
        /** One window's edges: its client window and its edges' windows, in [DIRECTIONS]' order. */
        private class Frame(val drawable: Long, val shell: Long, val edges: LongArray, val edge: Int, val corner: Int) {
            var width = 0
            var height = 0
            var shown = true
        }

        private val frames = ArrayList<Frame>()
        private val root = calls.defaultRoot.call(display)
        private val wmState = atom(calls, display, "_NET_WM_STATE")
        private val fullScreen = atom(calls, display, "_NET_WM_STATE_FULLSCREEN")
        private val maximisedDown = atom(calls, display, "_NET_WM_STATE_MAXIMIZED_VERT")
        private val maximisedAcross = atom(calls, display, "_NET_WM_STATE_MAXIMIZED_HORZ")
        private val cursors = CURSORS.map { calls.fontCursor.call(display, it.toLong()) }

        /** Gives the window drawing on [drawable] its edges, [edge] deep and their corners [corner] long. */
        fun add(drawable: Long, edge: Int, corner: Int) {
            if (frames.any { it.drawable == drawable }) return
            val shell = client(calls, display, drawable) ?: return
            val edges = LongArray(DIRECTIONS.size)
            MemoryStack.stackPush().use { stack ->
                // XSetWindowAttributes, of which only cursor and event_mask are set: an input-only window takes no others.
                val attributes = org.lwjgl.system.linux.XSetWindowAttributes.calloc(stack)
                attributes.event_mask(BUTTON_PRESS)
                for (i in DIRECTIONS.indices) {
                    attributes.cursor(cursors[i])
                    edges[i] = calls.createWindow.call(display, shell, 0, 0, 1, 1, 0, 0, INPUT_ONLY, 0, CW_EVENT_MASK or CW_CURSOR, attributes.address())
                }
            }
            val frame = Frame(drawable, shell, edges, edge, corner)
            frames += frame
            calls.selectInput.call(display, shell, STRUCTURE_NOTIFY or SUBSTRUCTURE_NOTIFY or PROPERTY_CHANGE)
            measure(frame)
            place(frame)
            follow(frame)
            calls.flush.call(display)
        }

        fun drop(drawable: Long) {
            val frame = frames.firstOrNull { it.drawable == drawable } ?: return
            frames.remove(frame)
            for (edge in frame.edges) calls.destroyWindow.call(display, edge)
            calls.flush.call(display)
        }

        /**
         * Takes the maximised window of [drawable] down to its usual size, puts it under the pointer, which stays as far along its
         * title bar as it was, and has the window manager move it from there while the button is down.
         */
        fun takeDown(drawable: Long) {
            val frame = frames.firstOrNull { it.drawable == drawable } ?: return
            val from = place(frame.shell) ?: return
            val (pressedX, pressedY) = pointer(calls, display, root) ?: return
            ask(calls, display, root, frame.shell, "_NET_WM_STATE", 0L, maximisedDown, maximisedAcross, 1L, 0L)
            val until = System.nanoTime() + TAKEN_DOWN_NANOS
            var to = from
            while (maximised(calls, display, frame.shell) || to[2] == from[2] && to[3] == from[3]) {
                if (System.nanoTime() > until) break
                Thread.sleep(4)
                to = place(frame.shell) ?: return
            }
            if (!pressed(calls, display, root)) return
            val (x, y) = pointer(calls, display, root) ?: return
            val along = (pressedX - from[0]).toLong() * to[2] / maxOf(1, from[2])
            calls.move.call(display, frame.shell, x - along, (y - (pressedY - from[1])).toLong())
            moveResize(calls, display, root, frame.shell, x, y, MOVE)
        }

        /** Where [window] is on the screen: x, y, width and height. */
        private fun place(window: Long): IntArray? = MemoryStack.stackPush().use { stack ->
            val ignored = MemoryUtil.memAddress(stack.mallocLong(1))
            val values = stack.mallocInt(6)
            val base = MemoryUtil.memAddress(values)
            if (calls.geometry.call(display, window, ignored, base, base + 4, base + 8, base + 12, base + 16, base + 20) == 0L) return null
            val at = stack.mallocInt(2)
            calls.translate.call(display, window, root, 0, 0, MemoryUtil.memAddress(at), MemoryUtil.memAddress(at) + 4, ignored)
            intArrayOf(at.get(0), at.get(1), values.get(2), values.get(3))
        }

        private fun measure(frame: Frame) = MemoryStack.stackPush().use { stack ->
            val ignored = stack.mallocLong(1)
            val values = stack.mallocInt(6)
            val base = MemoryUtil.memAddress(values)
            if (calls.geometry.call(display, frame.shell, MemoryUtil.memAddress(ignored), base, base + 4, base + 8, base + 12, base + 16, base + 20) != 0L) {
                frame.width = values.get(2)
                frame.height = values.get(3)
            }
        }

        /** Lays [frame]'s edges along its sides and corners, and puts them above everything else in it. */
        private fun place(frame: Frame) {
            val w = frame.width
            val h = frame.height
            val e = frame.edge
            val c = frame.corner
            if (w <= 2 * c || h <= 2 * c) return
            // Top, right, bottom, left, then the corners: top left, top right, bottom right, bottom left.
            val boxes = arrayOf(
                intArrayOf(c, 0, w - 2 * c, e), intArrayOf(w - e, c, e, h - 2 * c), intArrayOf(c, h - e, w - 2 * c, e), intArrayOf(0, c, e, h - 2 * c),
                intArrayOf(0, 0, c, c), intArrayOf(w - c, 0, c, c), intArrayOf(w - c, h - c, c, c), intArrayOf(0, h - c, c, c),
            )
            for ((i, box) in boxes.withIndex()) {
                calls.moveResize.call(display, frame.edges[i], box[0].toLong(), box[1].toLong(), box[2].toLong(), box[3].toLong())
            }
            raise(frame)
        }

        private fun raise(frame: Frame) {
            if (!frame.shown) return
            for (edge in frame.edges) {
                calls.mapWindow.call(display, edge)
                calls.raiseWindow.call(display, edge)
            }
        }

        /** Shows [frame]'s edges, or takes them away while the window fills the screen and has nothing to resize from. */
        private fun follow(frame: Frame) {
            val state = atoms(calls, display, frame.shell, wmState, XA_ATOM)
            val fills = fullScreen in state || (maximisedDown in state && maximisedAcross in state)
            if (fills == !frame.shown) return
            frame.shown = !fills
            if (fills) for (edge in frame.edges) calls.unmapWindow.call(display, edge) else raise(frame)
        }

        /** One event, from X. */
        fun handle(event: Long) {
            val type = MemoryUtil.memGetInt(event)
            when (type) {
                BUTTON_PRESS_EVENT -> {
                    // XButtonEvent: window at 32, x_root and y_root at 72, button at 84.
                    val window = MemoryUtil.memGetLong(event + 32)
                    if (MemoryUtil.memGetInt(event + 84) != 1) return
                    for (frame in frames) {
                        val index = frame.edges.indexOf(window)
                        if (index < 0) continue
                        // The press's own hold on the pointer let go, for the window manager to take it.
                        calls.ungrabPointer.call(display, MemoryUtil.memGetLong(event + 56))
                        moveResize(calls, display, root, frame.shell, MemoryUtil.memGetInt(event + 72), MemoryUtil.memGetInt(event + 76), DIRECTIONS[index])
                        return
                    }
                }
                CONFIGURE_NOTIFY -> {
                    // XConfigureEvent: event at 32, window at 40, width and height at 56.
                    val window = MemoryUtil.memGetLong(event + 40)
                    val frame = frames.firstOrNull { it.shell == window }
                    if (frame != null) {
                        val width = MemoryUtil.memGetInt(event + 56)
                        val height = MemoryUtil.memGetInt(event + 60)
                        if (width != frame.width || height != frame.height) {
                            frame.width = width
                            frame.height = height
                            place(frame)
                        }
                    } else {
                        // One of AWT's windows in it, restacked: the edges go back above it.
                        val parent = MemoryUtil.memGetLong(event + 32)
                        frames.firstOrNull { it.shell == parent && window !in it.edges }?.let(::raise)
                    }
                }
                CREATE_NOTIFY, MAP_NOTIFY, REPARENT_NOTIFY -> {
                    // XCreateWindowEvent's parent, XMapEvent's and XReparentEvent's event: the window it happened in.
                    val parent = MemoryUtil.memGetLong(event + 32)
                    val window = MemoryUtil.memGetLong(event + 40)
                    frames.firstOrNull { it.shell == parent && window !in it.edges }?.let(::raise)
                }
                PROPERTY_NOTIFY -> {
                    // XPropertyEvent: window at 32, atom at 40.
                    if (MemoryUtil.memGetLong(event + 40) != wmState) return
                    val window = MemoryUtil.memGetLong(event + 32)
                    frames.firstOrNull { it.shell == window }?.let(::follow)
                }
            }
            calls.flush.call(display)
        }

        companion object {
            private val work = ConcurrentLinkedQueue<(Edges) -> Unit>()

            /** The end of a pipe the thread waits on beside X's events, which a byte written to wakes; null where there is none. */
            private val wake: Int? by lazy {
                val ends = IntArray(2)
                val calls = calls ?: return@lazy null
                MemoryStack.stackPush().use { stack ->
                    val made = stack.callocInt(2)
                    if (calls.pipe.call(MemoryUtil.memAddress(made)).toInt() != 0) return@lazy null
                    made.get(ends)
                }
                Thread({ run(calls, ends[0]) }, "window edges").apply {
                    isDaemon = true
                    start()
                }
                ends[1]
            }

            /** Has [task] done on the edges' thread, started the first time. */
            fun post(task: (Edges) -> Unit) {
                work += task
                val wake = wake ?: return
                MemoryStack.stackPush().use { calls?.write?.call(wake.toLong(), MemoryUtil.memAddress(it.bytes(1)), 1L) }
            }

            /** Sleeps until X tells of an event or [woken], the pipe's other end, of work: a window at rest wakes it never. */
            private fun run(calls: Calls, woken: Int) {
                val display = Xlib.openDisplay()
                if (display == NULL) return
                val edges = Edges(calls, display)
                val event = MemoryUtil.nmemCalloc(1, XEVENT_SIZE)
                // Two pollfds: fd, events (POLLIN), revents.
                val polled = MemoryUtil.nmemCalloc(2, 8)
                MemoryUtil.memPutInt(polled, calls.connectionNumber.call(display).toInt())
                MemoryUtil.memPutShort(polled + 4, POLLIN)
                MemoryUtil.memPutInt(polled + 8, woken)
                MemoryUtil.memPutShort(polled + 12, POLLIN)
                while (true) {
                    while (true) (work.poll() ?: break).let { task -> runCatching { task(edges) } }
                    while (calls.pending.call(display) > 0) {
                        calls.nextEvent.call(display, event)
                        runCatching { edges.handle(event) }
                    }
                    calls.poll.call(polled, 2, -1)
                    if (MemoryUtil.memGetShort(polled + 14) != 0.toShort()) {
                        MemoryStack.stackPush().use { calls.read.call(woken.toLong(), MemoryUtil.memAddress(it.malloc(64)), 64L) }
                    }
                    // The server is gone, and the program's windows with it.
                    if (MemoryUtil.memGetShort(polled + 6).toInt() and (POLLERR or POLLHUP) != 0) return
                }
            }
        }
    }

    /** How deep the edges are, and how long their corners, in the window's pixels at 100%. */
    private const val EDGE = 5
    private const val CORNER = 12

    /** _NET_WM_MOVERESIZE's directions: each edge's, then each corner's, as [Edges] lays them; and a move. */
    private val DIRECTIONS = intArrayOf(1, 3, 5, 7, 0, 2, 4, 6)
    private const val MOVE = 8

    /** The window managers that do as [takesDown] says, by their names: GNOME's, Cinnamon's, elementary's, MATE's, Xfce's, KDE's and Compiz. */
    private val TAKE_DOWN = listOf("Mutter", "GNOME Shell", "Muffin", "Gala", "Budgie", "Metacity", "Marco", "Xfwm4", "KWin", "Compiz")

    /** How long the window manager has to take a window down. */
    private const val TAKEN_DOWN_NANOS = 300_000_000L

    private const val BUTTON_1 = 1 shl 8

    /** The system's resize pointers for each, as X's cursor font numbers them. */
    private val CURSORS = intArrayOf(138, 96, 16, 70, 134, 136, 14, 12)

    private const val PROP_MODE_REPLACE = 0L
    private const val XA_ATOM = 4L
    private const val XA_WINDOW = 33L
    private const val ANY_PROPERTY_TYPE = 0L
    private const val CURRENT_TIME = 0L
    private const val MAX_ITEMS = 1024L
    private const val MAX_DEPTH = 16
    private const val INPUT_ONLY = 2L
    private const val CW_EVENT_MASK = 1L shl 11
    private const val CW_CURSOR = 1L shl 14
    private const val BUTTON_PRESS = 1L shl 2
    private const val STRUCTURE_NOTIFY = 1L shl 17
    private const val SUBSTRUCTURE_NOTIFY = 1L shl 19
    private const val SUBSTRUCTURE_REDIRECT = 1L shl 20
    private const val PROPERTY_CHANGE = 1L shl 22
    private const val BUTTON_PRESS_EVENT = 4
    private const val CREATE_NOTIFY = 16
    private const val MAP_NOTIFY = 19
    private const val REPARENT_NOTIFY = 21
    private const val CONFIGURE_NOTIFY = 22
    private const val PROPERTY_NOTIFY = 28
    private const val CLIENT_MESSAGE = 33
    private const val XEVENT_SIZE = 192L
    private const val POLLIN: Short = 1
    private const val POLLERR = 8
    private const val POLLHUP = 16
}

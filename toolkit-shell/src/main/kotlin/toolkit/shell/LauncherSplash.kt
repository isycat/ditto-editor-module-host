package toolkit.shell

import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/**
 * The splash a single-file app's launcher (toolkit-single-native) shows the moment the person starts it: the app's
 * opening card as it first shows, drawn at the app's build, up before anything is unpacked or Java has started. The
 * app's own card (toolkit.ui.OpeningCard) opens where the splash stands ([bounds]), shows, and only then puts it away
 * ([handOver]), so the person sees one card from the start; its bar is timed from when the person started the app
 * ([launched]), as the splash's is, from what the card keeps for it ([keep]).
 *
 * The launcher names itself, its splash and the file it reads in the variables it passes the app. A program the app
 * starts in turn inherits them, so they are checked against the launcher that set them: only the app's own JVM, which
 * the launcher started through the app's jpackage launcher, takes them as its own. On Windows (single.c) and Linux
 * (single_posix.c, its splash an X11 window); nothing loads JNA elsewhere. On macOS the splash is Java's own
 * ([java.awt.SplashScreen]), which the app's bundle has Java show as it starts (moonshine.tools.MacSplash, its front
 * front_mac.c): no launcher of the toolkit's stands before it, so there is no start time to time the bar from.
 */
object LauncherSplash {
    private val os = System.getProperty("os.name").orEmpty()
    private val windows = os.startsWith("Windows")
    private val linux = os.startsWith("Linux")
    private val mac = os.startsWith("Mac")

    /** On macOS, Java's splash where it shows one; looked for the first time it is asked about. Null elsewhere. */
    private val javaSplash: java.awt.SplashScreen? by lazy {
        if (!mac) null else runCatching { java.awt.SplashScreen.getSplashScreen()?.takeIf { it.isVisible } }.getOrNull()
    }

    /** The launcher's id and start (a FILETIME), where it is this process's own: null else. */
    private val launcher: Pair<Long, Long>? = if (!windows && !linux) null else System.getenv("TOOLKIT_LAUNCHED")?.split(' ')?.let { parts ->
        val id = parts.getOrNull(0)?.toLongOrNull() ?: return@let null
        val start = parts.getOrNull(1)?.toLongOrNull() ?: return@let null
        // On Windows the launcher starts the app's own launcher, which starts the JVM in a process of its own: the
        // launcher is the JVM's parent's parent. On Linux the app's own launcher runs Java in its own process: the
        // launcher is the JVM's parent. A program the app starts in turn is further from it, and is not taken for the app.
        val parent = ProcessHandle.current().parent()
        val ours = (if (windows) parent.flatMap { it.parent() } else parent).map { it.pid() == id }.orElse(false)
        if (ours) id to start else null
    }

    /** The system's calls for the splash: Windows' or X11's, loaded on first use. */
    private val calls: Calls? by lazy { if (windows) WindowsCalls else if (linux) X11Calls.open() else null }

    /** When the person started the app, as its launcher saw it: what its card's bar is timed from. Null where no launcher of its own started it. */
    val launched: Instant? = launcher?.let { (_, start) -> fileTime(start) }

    /** The splash's window and when it showed, where it is up. */
    private val splash: Pair<Long, Instant>? = launcher?.let { (id, _) ->
        val parts = System.getenv("TOOLKIT_SPLASH")?.split(' ') ?: return@let null
        val handle = parts.getOrNull(0)?.toLongOrNull()?.takeIf { it != 0L } ?: return@let null
        val shown = parts.getOrNull(1)?.toLongOrNull() ?: return@let null
        val calls = runCatching { calls }.getOrNull() ?: return@let null
        runCatching { calls.isSplash(handle, id) }.getOrDefault(false).takeIf { it }?.let { handle to fileTime(shown) }
    }

    /** When the splash showed, for `--timed` reports; null where there is none. */
    val shown: Instant? get() = splash?.second

    /** Where the card keeps what the splash's bar needs. */
    private val times: Path? = launcher?.let { System.getenv("TOOLKIT_SPLASH_TIMES")?.let { Path.of(it) } }

    @Volatile private var closed = false

    /** Where the splash stands, in the screen's own pixels, for the card to open exactly there; null where there is none. */
    fun bounds(): java.awt.Rectangle? {
        // Java's, as AWT places windows: in points on a Mac.
        if (mac) return if (closed) null else runCatching { javaSplash?.takeIf { it.isVisible }?.bounds }.getOrNull()
        val (splash, _) = splash ?: return null
        if (closed) return null
        return runCatching { calls?.bounds(splash) }.getOrNull()
    }

    /**
     * Puts the splash away now that [window], the native window of the card in its place, is on the screen: under the
     * card first, so no frame shows neither. Nothing where there is no splash.
     */
    fun handOver(window: Long) {
        if (mac) return close()
        val (splash, _) = splash ?: return
        if (closed) return
        closed = true
        runCatching { calls?.handOver(window, splash) }
    }

    /**
     * Readies [window], the native window of the card that takes the splash's place, before it shows, so that no frame
     * shows neither the splash nor the card: on X11, where a window shows its background until its program draws in it,
     * it shows what is under it instead (the splash) until drawn. Nothing elsewhere, or where there is no splash.
     */
    fun beforeShowing(window: Long) {
        val (splash, _) = splash ?: return
        if (closed) return
        runCatching { calls?.beforeShowing(window, splash) }
    }

    /**
     * Stacks [window], the card just shown, under the splash where the system keeps each window's picture of its own (a
     * compositing desktop), so the card draws behind the splash and the splash goes ([handOver]) once it has. Nothing
     * elsewhere, or where there is no splash.
     */
    fun afterShowing(window: Long) {
        val (splash, _) = splash ?: return
        if (closed) return
        runCatching { calls?.afterShowing(window, splash) }
    }

    /** Puts the splash away with no card in its place: a run that shows none. */
    fun close() {
        if (mac) {
            if (closed) return
            closed = true
            runCatching { javaSplash?.takeIf { it.isVisible }?.close() }
            return
        }
        val (splash, _) = splash ?: return
        if (closed) return
        closed = true
        runCatching { calls?.close(splash) }
    }

    /**
     * Keeps for the splash's bar the first step's [share] of the card's bar and how long it took, [millis], as the next
     * start's card times its bar from; nothing where no launcher of the app's own started it.
     */
    fun keep(share: Double, millis: Long) {
        val file = times ?: return
        if (share <= 0 || share > 1 || millis <= 0) return
        runCatching {
            Files.createDirectories(file.parent)
            toolkit.files.AtomicFiles.write(file, "$share $millis\n".toByteArray())
        }
    }

    private fun fileTime(value: Long): Instant = Instant.ofEpochSecond(value / 10_000_000 - 11_644_473_600L, (value % 10_000_000) * 100)

    /** A system's calls for the launcher's splash window, [Long] its handle. */
    private interface Calls {
        /** Whether [handle] is a splash window of the launcher [id]'s, still there. */
        fun isSplash(handle: Long, id: Long): Boolean

        fun bounds(splash: Long): java.awt.Rectangle?

        /** Readies [window], a card's native window not yet shown, to take the splash's place. */
        fun beforeShowing(window: Long, splash: Long) {}

        /** Stacks [window], a card's native window just shown, under the splash where it can draw there. */
        fun afterShowing(window: Long, splash: Long) {}

        /** Puts the splash away under [window], the card's native window, now on the screen. */
        fun handOver(window: Long, splash: Long)

        fun close(splash: Long)
    }

    /** The calls into Windows, made only on Windows: this object and JNA load on first use. */
    private object WindowsCalls : Calls {
        private const val SPLASH_CLASS = "toolkit.splash"
        private const val SWP_NOSIZE = 0x0001
        private const val SWP_NOMOVE = 0x0002
        private const val SWP_NOACTIVATE = 0x0010
        private const val WM_CLOSE = 0x0010

        private fun hwnd(handle: Long) = WinDef.HWND(com.sun.jna.Pointer(handle))

        override fun isSplash(handle: Long, id: Long): Boolean {
            val window = hwnd(handle)
            if (!User32.INSTANCE.IsWindow(window)) return false
            val owner = IntByReference()
            User32.INSTANCE.GetWindowThreadProcessId(window, owner)
            if (owner.value.toLong() != id) return false
            val name = CharArray(64)
            val length = User32.INSTANCE.GetClassName(window, name, name.size)
            return String(name, 0, length) == SPLASH_CLASS
        }

        override fun bounds(splash: Long): java.awt.Rectangle? {
            val at = WinDef.RECT()
            if (!User32.INSTANCE.GetWindowRect(hwnd(splash), at)) return null
            return java.awt.Rectangle(at.left, at.top, at.right - at.left, at.bottom - at.top)
        }

        override fun handOver(window: Long, splash: Long) {
            User32.INSTANCE.SetWindowPos(hwnd(splash), hwnd(window), 0, 0, 0, 0, SWP_NOMOVE or SWP_NOSIZE or SWP_NOACTIVATE)
            close(splash)
        }

        override fun close(splash: Long) {
            User32.INSTANCE.PostMessage(hwnd(splash), WM_CLOSE, null, null)
        }
    }

    /**
     * The calls into X11, made only on Linux, through a connection of their own: the splash is an override-redirect
     * window of the launcher's, which says whose it is (_NET_WM_PID) and goes when sent TOOLKIT_SPLASH_CLOSE. Looked
     * for among the root window's children first, so a splash already gone is never asked about, which X would answer
     * with an error.
     */
    private class X11Calls private constructor(private val display: com.sun.jna.platform.unix.X11.Display) : Calls {
        private val x11 = com.sun.jna.platform.unix.X11.INSTANCE
        private val root = x11.XDefaultRootWindow(display)

        private fun window(handle: Long) = com.sun.jna.platform.unix.X11.Window(handle)

        /** Whether [handle] is one of the root window's children now. */
        private fun exists(handle: Long): Boolean {
            val rootBack = com.sun.jna.platform.unix.X11.WindowByReference()
            val parent = com.sun.jna.platform.unix.X11.WindowByReference()
            val children = com.sun.jna.ptr.PointerByReference()
            val count = IntByReference()
            if (x11.XQueryTree(display, root, rootBack, parent, children, count) == 0) return false
            val list = children.value ?: return false
            try {
                return (0 until count.value).any { com.sun.jna.Native.LONG_SIZE == 8 && list.getLong(it * 8L) == handle }
            } finally {
                x11.XFree(list)
            }
        }

        override fun isSplash(handle: Long, id: Long): Boolean {
            if (!exists(handle)) return false
            val type = com.sun.jna.platform.unix.X11.AtomByReference()
            val format = IntByReference()
            val count = com.sun.jna.ptr.NativeLongByReference()
            val after = com.sun.jna.ptr.NativeLongByReference()
            val data = com.sun.jna.ptr.PointerByReference()
            val read = x11.XGetWindowProperty(
                display, window(handle), x11.XInternAtom(display, "_NET_WM_PID", false), com.sun.jna.NativeLong(0), com.sun.jna.NativeLong(1),
                false, com.sun.jna.platform.unix.X11.XA_CARDINAL, type, format, count, after, data,
            )
            val values = data.value ?: return false
            try {
                return read == 0 && format.value == 32 && count.value.toLong() == 1L && values.getNativeLong(0).toLong() == id
            } finally {
                x11.XFree(values)
            }
        }

        override fun bounds(splash: Long): java.awt.Rectangle? {
            if (!exists(splash)) return null
            val ignored = com.sun.jna.platform.unix.X11.WindowByReference()
            val x = IntByReference()
            val y = IntByReference()
            val width = IntByReference()
            val height = IntByReference()
            val border = IntByReference()
            val depth = IntByReference()
            if (x11.XGetGeometry(display, window(splash), ignored, x, y, width, height, border, depth) == 0) return null
            // An override-redirect child of the root: where it stands is where it is on the screen.
            return java.awt.Rectangle(x.value, y.value, width.value, height.value)
        }

        /** The window among the root's children that holds [window]: what stacks among other programs' windows. */
        private fun topLevel(window: Long): Long {
            var at = window
            repeat(16) {
                val rootBack = com.sun.jna.platform.unix.X11.WindowByReference()
                val parent = com.sun.jna.platform.unix.X11.WindowByReference()
                val children = com.sun.jna.ptr.PointerByReference()
                val count = IntByReference()
                if (x11.XQueryTree(display, window(at), rootBack, parent, children, count) == 0) return at
                children.value?.let { x11.XFree(it) }
                val up = parent.value?.toLong() ?: return at
                if (up == 0L || up == root.toLong()) return at
                at = up
            }
            return at
        }

        /**
         * Whether a compositing manager keeps each window's picture of its own: there a window drawn under another keeps
         * what it drew, where elsewhere what is covered is lost and drawn again only once uncovered.
         */
        private val composited: Boolean by lazy {
            val screen = x11.XDefaultScreen(display)
            Xlib.INSTANCE.XGetSelectionOwner(display, x11.XInternAtom(display, "_NET_WM_CM_S$screen", false)).toLong() != 0L
        }

        /** [window] and every window within it. */
        private fun tree(window: Long): List<Long> {
            val rootBack = com.sun.jna.platform.unix.X11.WindowByReference()
            val parent = com.sun.jna.platform.unix.X11.WindowByReference()
            val children = com.sun.jna.ptr.PointerByReference()
            val count = IntByReference()
            if (x11.XQueryTree(display, window(window), rootBack, parent, children, count) == 0) return listOf(window)
            val list = children.value ?: return listOf(window)
            val within = try { (0 until count.value).map { list.getLong(it * 8L) } } finally { x11.XFree(list) }
            return listOf(window) + within.flatMap { tree(it) }
        }

        override fun beforeShowing(window: Long, splash: Long) {
            if (composited || !exists(splash) || com.sun.jna.Native.LONG_SIZE != 8) return
            // No background: as each of the card's windows shows, the splash stays on the screen where it stands, until
            // the card draws over it. Under a compositing manager the card goes under the splash instead (afterShowing).
            val attributes = com.sun.jna.platform.unix.X11.XSetWindowAttributes()
            attributes.background_pixmap = com.sun.jna.platform.unix.X11.Pixmap(0)
            for (each in tree(topLevel(window))) x11.XChangeWindowAttributes(display, window(each), com.sun.jna.NativeLong(CW_BACK_PIXMAP), attributes)
            x11.XSync(display, false)
        }

        override fun afterShowing(window: Long, splash: Long) {
            if (!composited || !exists(splash)) return
            // The splash first, then the card: XRestackWindows stacks the second just under the first.
            val windows = com.sun.jna.Memory(16).apply {
                setLong(0, splash)
                setLong(8, topLevel(window))
            }
            Xlib.INSTANCE.XRestackWindows(display, windows, 2)
            x11.XSync(display, false)
        }

        override fun handOver(window: Long, splash: Long) = close(splash)

        /** Xlib's calls JNA's X11 leaves out. */
        private interface Xlib : com.sun.jna.Library {
            fun XRestackWindows(display: com.sun.jna.platform.unix.X11.Display, windows: com.sun.jna.Pointer, count: Int): Int

            fun XGetSelectionOwner(display: com.sun.jna.platform.unix.X11.Display, selection: com.sun.jna.platform.unix.X11.Atom): com.sun.jna.NativeLong

            companion object {
                val INSTANCE: Xlib = com.sun.jna.Native.load("X11", Xlib::class.java)
            }
        }

        override fun close(splash: Long) {
            if (!exists(splash)) return
            val event = com.sun.jna.platform.unix.X11.XEvent()
            event.type = com.sun.jna.platform.unix.X11.ClientMessage
            event.setType(com.sun.jna.platform.unix.X11.XClientMessageEvent::class.java)
            event.xclient.type = com.sun.jna.platform.unix.X11.ClientMessage
            event.xclient.display = display
            event.xclient.window = window(splash)
            event.xclient.message_type = x11.XInternAtom(display, "TOOLKIT_SPLASH_CLOSE", false)
            event.xclient.format = 32
            event.xclient.data.setType(Array<com.sun.jna.NativeLong>::class.java)
            // Sent with no event mask: to the launcher, which made the window.
            x11.XSendEvent(display, window(splash), 0, com.sun.jna.NativeLong(0), event)
            x11.XFlush(display)
        }

        companion object {
            /** CWBackPixmap: the window's background, None for none. */
            private const val CW_BACK_PIXMAP = 1L

            fun open(): X11Calls? {
                if (System.getenv("DISPLAY").isNullOrEmpty()) return null
                val display = com.sun.jna.platform.unix.X11.INSTANCE.XOpenDisplay(null) ?: return null
                return X11Calls(display)
            }
        }
    }
}

package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import java.awt.Cursor
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.window.WindowScope
import toolkit.lwjgl.LwjglSetup
import org.lwjgl.system.JNI
import org.lwjgl.system.Library
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.MemoryUtil.memAddress
import org.lwjgl.system.Platform
import org.lwjgl.system.jawt.JAWT
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_DrawingSurface_FreeDrawingSurfaceInfo
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_DrawingSurface_GetDrawingSurfaceInfo
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_DrawingSurface_Lock
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_DrawingSurface_Unlock
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_FreeDrawingSurface
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_GetAWT
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_GetDrawingSurface
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_LOCK_ERROR
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_VERSION_9
import org.lwjgl.system.jawt.JAWTWin32DrawingSurfaceInfo
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import toolkit.text.loc

/**
 * Gives the window's title bar [caption], the colour of what lies under it, with the editor's text and border colours,
 * so the frame reads as part of the window rather than a pale strip above it: exactly on Windows 11, dark on Windows 10,
 * and on X11 the desktop's dark or light variant of its frames, as near as it comes. The window itself, beneath its
 * content, takes the colour too: at a scale such as 150% its content can fall a pixel short of its edges, which showed
 * AWT's own white background as a line under the title bar. Compose's pane under the content is made opaque in it too, so repainting the window blends nothing.
 */
@Composable
fun WindowScope.TitleBar(caption: Color) {
    val colors = Theme.colors
    DisposableEffect(window, caption) {
        val window = window
        val under = java.awt.Color(caption.toArgb())
        window.background = under
        (window as? javax.swing.RootPaneContainer)?.let { panes ->
            panes.rootPane.background = under
            panes.layeredPane.background = under
            panes.contentPane.background = under
            // Compose's own pane in it is see-through, and on Windows covers all it repaints with a fill all but clear,
            // for windows that are see-through, which Java2D blends pixel by pixel in software: on a cold start, the
            // window's first paint held the interface a second. Opaque, in the same colour, it fills as plain colour.
            panes.contentPane.components.filterIsInstance<javax.swing.JLayeredPane>().forEach { pane ->
                pane.isOpaque = true
                pane.background = under
            }
        }
        fun colour() = WindowFrames.colour(window, caption, colors.text, colors.border)
        // Its frame coloured before it first shows, so its title bar is never the system's white: made, not yet shown,
        // where it was not, as its first composition is; coloured again as it opens, should the frame be made anew.
        if (!window.isDisplayable && System.getProperty("os.name").orEmpty().startsWith("Windows")) window.addNotify()
        val opened = object : WindowAdapter() {
            override fun windowOpened(event: WindowEvent) {
                colour()
            }
        }
        if (window.isDisplayable) colour()
        window.addWindowListener(opened)
        onDispose { window.removeWindowListener(opened) }
    }
}

/** Gives a window without a frame, such as quick search, the system's rounded corners where it has them (Windows 11). */
@Composable
fun WindowScope.RoundedCorners() {
    DisposableEffect(window) {
        val window = window
        val opened = object : WindowAdapter() {
            override fun windowOpened(event: WindowEvent) {
                WindowFrames.round(window)
            }
        }
        if (window.isDisplayable) WindowFrames.round(window) else window.addWindowListener(opened)
        onDispose { window.removeWindowListener(opened) }
    }
}

/**
 * The main window's own title bar, as code editors and Unreal draw theirs, so the tab bar can be it: on Windows, the
 * system's caption is taken off the window, which keeps its frame, so it still resizes from its sides and bottom, snaps
 * to the screen's edges and halves, and shows its shadow. What the caption did, the tab bar does: a press on its empty
 * part moves the window ([drag]) through the system's own move, which snaps. Its top edge is the window's top resize
 * border to the system itself ([topEdge]): the window's hit test answers HTTOP there, so the system resizes from it,
 * stretches the window to the screen's height on a double-click, and snaps it to the screen's height when dragged to
 * the screen's top, as it does for its own frames. Other systems keep their own title bars, the tab bar under them.
 *
 * Mouse input goes to the window under the pointer, which is a child of the frame (the interface's canvas), not the
 * frame. Each child's procedure is wrapped too: on the top edge its hit test answers HTTRANSPARENT, so the system asks
 * the frame beneath, which is on the same thread. Children made later are wrapped as AWT makes them (AWT's own child
 * windows tell their parents nothing of it, WS_EX_NOPARENTNOTIFY), always on AWT's event thread. The procedures are put
 * back on the window's own thread, which runs them, so none is freed while it runs.
 */
object CustomTitleBar {
    private const val GWLP_WNDPROC = -4
    private const val GW_HWNDNEXT = 2
    private const val GW_CHILD = 5

    /** Asks the window's own thread to start the system's move from the pointer. */
    private val DRAG = org.lwjgl.system.windows.User32.WM_APP + 0x31

    /** Asks the window's own thread to put back the procedures this put first. */
    private val UNWRAP = org.lwjgl.system.windows.User32.WM_APP + 0x32

    const val HTCAPTION = 2

    private const val WM_SYSCOMMAND = 0x0112
    private const val SC_KEYMENU = 0xF100L

    /**
     * Whether the window menu stays shut on Alt+Space, as while Alt+Space runs one of the app's commands (UX-05); the
     * app sets it from its keys. Asked on the window's thread. AWT gives Java the key's press but never the character
     * it types (WM_SYSCHAR), which it hands to the system whatever Java did with the press (awt_Component.cpp, WmChar;
     * JDK bugs 4141621 and 6223726): the system then asks the frame for its window menu (WM_SYSCOMMAND, SC_KEYMENU, the
     * space bar), which the frame's procedure, wrapped here, declines.
     */
    @Volatile
    var keepsWindowMenuKey: () -> Boolean = { false }

    /** How deep the top resize edge is, and how wide its corners, in the window's pixels at 96 dpi. */
    private const val EDGE = 4
    private const val CORNER = 8

    /** A window given a title bar of its own: the procedure it had, the one put first, and its wrapped children. */
    private class Installed(val previous: Long, val procedure: org.lwjgl.system.windows.WindowProc) {
        /** The frame's child windows whose procedures are wrapped, by handle, each with the procedure it had and ours. */
        val children = java.util.concurrent.ConcurrentHashMap<Long, Pair<Long, org.lwjgl.system.windows.WindowProc>>()

        /** Procedures of children since destroyed, freed with the frame's: a procedure is never freed from inside itself. */
        val retired = java.util.concurrent.ConcurrentLinkedQueue<org.lwjgl.system.windows.WindowProc>()

        /** Children's procedures put back as the frame's title bar went, freed with the frame's. */
        val unwrapped = java.util.concurrent.ConcurrentLinkedQueue<org.lwjgl.system.windows.WindowProc>()
    }

    // The windows given a title bar of their own, by handle.
    private val installed = java.util.concurrent.ConcurrentHashMap<Long, Installed>()

    /** User32's functions LWJGL does not bind, each 0 where missing. */
    private class More(library: org.lwjgl.system.SharedLibrary) {
        val releaseCapture = library.getFunctionAddress("ReleaseCapture")
        val screenToClient = library.getFunctionAddress("ScreenToClient")
        val getClientRect = library.getFunctionAddress("GetClientRect")
        val getWindow = library.getFunctionAddress("GetWindow")
        val all: Boolean get() = releaseCapture != 0L && screenToClient != 0L && getClientRect != 0L && getWindow != 0L
    }

    private val more: More? by lazy {
        LwjglSetup.ensure()
        runCatching { More(Library.loadNative(CustomTitleBar::class.java, "org.lwjgl", "user32")) }.getOrNull()?.takeIf { it.all }
    }

    /** Whether this system takes the window's caption off for the tab bar to stand in its place. */
    val supported: Boolean
        get() = System.getProperty("toolkit.nativeTitleBar") == null && when (Platform.get()) {
            Platform.WINDOWS -> true
            Platform.LINUX -> toolkit.ui.host.X11Frame.supported
            else -> false
        }

    /**
     * Whether a window to have a title bar of its own is made without the system's frame, before it is shown: on X11,
     * where the window manager draws the frame and has no caption to take off alone, it is made without one, and the
     * window manager still moves and resizes it for it ([toolkit.ui.host.X11Frame]). On Windows the frame stays and
     * only its caption comes off.
     */
    val undecorates: Boolean get() = Platform.get() == Platform.LINUX && supported

    /**
     * Takes [window]'s caption off, leaving its frame, so its content runs to its top: true once it has, false where it
     * cannot, as on other systems, the window keeping its own title bar. On X11, [window] made without the system's
     * frame ([undecorates]) is given edges to resize it from.
     */
    fun install(window: Window): Boolean {
        if (!supported || !window.isDisplayable) return false
        if (Platform.get() == Platform.LINUX) {
            if ((window as? java.awt.Frame)?.isUndecorated != true) return false
            return toolkit.ui.host.X11Frame.install(window, window.graphicsConfiguration.defaultTransform.scaleX)
        }
        LwjglSetup.ensure()
        val hwnd = WindowFrames.handleOf(window) ?: return false
        if (installed.containsKey(hwnd)) return true
        val more = more ?: return false
        val previous = org.lwjgl.system.windows.User32.GetWindowLongPtr(null, hwnd, GWLP_WNDPROC)
        if (previous == 0L) return false
        lateinit var wrapped: Installed
        val procedure = org.lwjgl.system.windows.WindowProc.create { handle, message, wParam, lParam ->
            procedure(handle, message, wParam, lParam, wrapped, more)
        }
        wrapped = Installed(previous, procedure)
        installed[hwnd] = wrapped
        listening
        org.lwjgl.system.windows.User32.SetWindowLongPtr(null, hwnd, GWLP_WNDPROC, procedure.address())
        wrapChildren(hwnd, wrapped, more)
        // The frame measured again, without the caption.
        org.lwjgl.system.windows.User32.SetWindowPos(
            null, hwnd, 0L, 0, 0, 0, 0,
            org.lwjgl.system.windows.User32.SWP_FRAMECHANGED or org.lwjgl.system.windows.User32.SWP_NOMOVE or
                org.lwjgl.system.windows.User32.SWP_NOSIZE or org.lwjgl.system.windows.User32.SWP_NOZORDER or
                org.lwjgl.system.windows.User32.SWP_NOACTIVATE,
        )
        return true
    }

    /** Gives [window] its system title bar back, as it closes. */
    fun remove(window: Window) {
        if (Platform.get() == Platform.LINUX) return toolkit.ui.host.X11Frame.remove(window)
        val hwnd = WindowFrames.handleOf(window) ?: return
        val wrapped = installed[hwnd] ?: return
        // Put back on the window's thread, between its messages; freed once that returns, when none of them runs.
        org.lwjgl.system.windows.User32.nSendMessage(0L, hwnd, UNWRAP, 0L, 0L)
        installed.remove(hwnd)
        wrapped.unwrapped.forEach { it.free() }
        wrapped.retired.forEach { it.free() }
        wrapped.procedure.free()
    }

    /** Puts back the procedures of [hwnd] and its children, on its own thread; those it could put back go to [Installed.unwrapped]. */
    private fun unwrap(hwnd: Long, wrapped: Installed) {
        for ((child, procedures) in wrapped.children) {
            val (previous, procedure) = procedures
            // Put back only where ours is still first: a procedure put before it since would call into a freed one.
            if (org.lwjgl.system.windows.User32.GetWindowLongPtr(null, child, GWLP_WNDPROC) != procedure.address()) continue
            org.lwjgl.system.windows.User32.SetWindowLongPtr(null, child, GWLP_WNDPROC, previous)
            wrapped.unwrapped += procedure
        }
        wrapped.children.clear()
        org.lwjgl.system.windows.User32.SetWindowLongPtr(null, hwnd, GWLP_WNDPROC, wrapped.previous)
    }

    /**
     * Wraps child windows AWT makes under a window with a title bar of its own after it was given one, as a canvas is
     * made again or moved to another window. Listened for from the first window given one.
     */
    private val listening: Unit by lazy {
        java.awt.Toolkit.getDefaultToolkit().addAWTEventListener({ event ->
            val change = event as? java.awt.event.HierarchyEvent ?: return@addAWTEventListener
            if (change.changeFlags and java.awt.event.HierarchyEvent.DISPLAYABILITY_CHANGED.toLong() == 0L) return@addAWTEventListener
            val component = change.component
            if (!component.isDisplayable || component is Window) return@addAWTEventListener
            val window = javax.swing.SwingUtilities.getWindowAncestor(component) ?: return@addAWTEventListener
            val hwnd = WindowFrames.handleOf(window) ?: return@addAWTEventListener
            val wrapped = installed[hwnd] ?: return@addAWTEventListener
            wrapChildren(hwnd, wrapped, more ?: return@addAWTEventListener)
        }, java.awt.AWTEvent.HIERARCHY_EVENT_MASK)
    }

    /**
     * Starts the system's own move of [window] from the pointer, as a press on a caption does, on the window's own
     * thread, which holds the pointer.
     */
    fun drag(window: Window) {
        if (Platform.get() == Platform.LINUX) return toolkit.ui.host.X11Frame.drag(window)
        val hwnd = WindowFrames.handleOf(window) ?: return
        if (!installed.containsKey(hwnd)) return
        org.lwjgl.system.windows.User32.PostMessage(null, hwnd, DRAG, HTCAPTION.toLong(), 0L)
    }

    /**
     * What the system takes a point [x], [y] in a client area [width] wide to be along its top, as WM_NCHITTEST
     * answers: a resize edge [edge] deep, its corners [corner] wide, unless the window is [maximised], which leaves it no
     * top edge; null below it, where the window's own content is.
     */
    internal fun topEdge(x: Int, y: Int, width: Int, maximised: Boolean, edge: Int, corner: Int): Int? = when {
        maximised || y !in 0 until edge -> null
        x < corner -> org.lwjgl.system.windows.User32.HTTOPLEFT
        x >= width - corner -> org.lwjgl.system.windows.User32.HTTOPRIGHT
        else -> org.lwjgl.system.windows.User32.HTTOP
    }

    /** [topEdge] for the screen point in a WM_NCHITTEST's [lParam], on the frame [hwnd]. */
    private fun hit(hwnd: Long, lParam: Long, more: More): Int? = MemoryStack.stackPush().use { stack ->
        // Signed: on a screen left of or above the main one, the coordinates are negative.
        val point = stack.ints(lParam.toShort().toInt(), (lParam shr 16).toShort().toInt())
        val client = stack.mallocInt(4)
        if (JNI.callPPI(hwnd, memAddress(point), more.screenToClient) == 0) return null
        if (JNI.callPPI(hwnd, memAddress(client), more.getClientRect) == 0) return null
        // GetDpiForWindow is missing before Windows 10 1607, where the window is at 96 dpi.
        val scale = runCatching { org.lwjgl.system.windows.User32.GetDpiForWindow(hwnd) }.getOrDefault(0).takeIf { it > 0 } ?: 96
        topEdge(
            point[0], point[1], client[2] - client[0], org.lwjgl.system.windows.User32.IsZoomed(hwnd),
            (EDGE * scale + 48) / 96, (CORNER * scale + 48) / 96,
        )
    }

    private fun procedure(hwnd: Long, message: Int, wParam: Long, lParam: Long, wrapped: Installed, more: More): Long {
        val previous = wrapped.previous
        when (message) {
            org.lwjgl.system.windows.User32.WM_NCCALCSIZE -> if (wParam != 0L) {
                // The frame as the system measures it, but for the caption: the client area runs to the window's top,
                // and when maximised, which puts the frame past the screen's edges, from just inside it.
                val left = MemoryUtil.memGetInt(lParam)
                val top = MemoryUtil.memGetInt(lParam + 4)
                val result = org.lwjgl.system.windows.User32.nCallWindowProc(previous, hwnd, message, wParam, lParam)
                val frame = MemoryUtil.memGetInt(lParam) - left
                MemoryUtil.memPutInt(lParam + 4, top + if (org.lwjgl.system.windows.User32.IsZoomed(hwnd)) frame else 0)
                return result
            }
            org.lwjgl.system.windows.User32.WM_NCHITTEST -> {
                // The frame's own sides and bottom stay the system's; along the client area's top, the top edge.
                val result = org.lwjgl.system.windows.User32.nCallWindowProc(previous, hwnd, message, wParam, lParam)
                if (result != org.lwjgl.system.windows.User32.HTCLIENT.toLong()) return result
                return (hit(hwnd, lParam, more) ?: org.lwjgl.system.windows.User32.HTCLIENT).toLong()
            }
            UNWRAP -> {
                unwrap(hwnd, wrapped)
                return 0L
            }
            WM_SYSCOMMAND -> if (wParam and 0xFFF0L == SC_KEYMENU && lParam == ' '.code.toLong() && keepsWindowMenuKey()) return 0L
            DRAG -> {
                JNI.callI(more.releaseCapture)
                return org.lwjgl.system.windows.User32.DefWindowProc(hwnd, org.lwjgl.system.windows.User32.WM_NCLBUTTONDOWN, wParam, cursor())
            }
        }
        return org.lwjgl.system.windows.User32.nCallWindowProc(previous, hwnd, message, wParam, lParam)
    }

    /**
     * Wraps the procedure of each window under the frame [frame] not wrapped yet, so the top edge passes through it. On
     * AWT's event thread alone, so no child is wrapped twice.
     */
    private fun wrapChildren(frame: Long, wrapped: Installed, more: More) {
        fun walk(parent: Long) {
            var child = JNI.callPP(parent, GW_CHILD, more.getWindow)
            while (child != 0L) {
                if (!wrapped.children.containsKey(child)) wrapChild(frame, child, wrapped, more)
                walk(child)
                child = JNI.callPP(child, GW_HWNDNEXT, more.getWindow)
            }
        }
        walk(frame)
    }

    private fun wrapChild(frame: Long, child: Long, wrapped: Installed, more: More) {
        val previous = org.lwjgl.system.windows.User32.GetWindowLongPtr(null, child, GWLP_WNDPROC)
        if (previous == 0L) return
        lateinit var procedure: org.lwjgl.system.windows.WindowProc
        procedure = org.lwjgl.system.windows.WindowProc.create { handle, message, wParam, lParam ->
            when {
                // On the top edge the frame beneath answers; elsewhere the child is as it was.
                message == org.lwjgl.system.windows.User32.WM_NCHITTEST && hit(frame, lParam, more) != null ->
                    org.lwjgl.system.windows.User32.HTTRANSPARENT.toLong()
                message == org.lwjgl.system.windows.User32.WM_NCDESTROY -> {
                    org.lwjgl.system.windows.User32.SetWindowLongPtr(null, handle, GWLP_WNDPROC, previous)
                    if (wrapped.children.remove(handle) != null) wrapped.retired += procedure
                    org.lwjgl.system.windows.User32.nCallWindowProc(previous, handle, message, wParam, lParam)
                }
                else -> org.lwjgl.system.windows.User32.nCallWindowProc(previous, handle, message, wParam, lParam)
            }
        }
        wrapped.children[child] = previous to procedure
        org.lwjgl.system.windows.User32.SetWindowLongPtr(null, child, GWLP_WNDPROC, procedure.address())
    }

    /** Where the pointer is on the screen, as a mouse message's lParam packs it. */
    private fun cursor(): Long = MemoryStack.stackPush().use { stack ->
        val point = org.lwjgl.system.windows.POINT.malloc(stack)
        org.lwjgl.system.windows.User32.GetCursorPos(point)
        ((point.y().toLong() and 0xFFFF) shl 16) or (point.x().toLong() and 0xFFFF)
    }
}

/**
 * Takes [WindowScope.window]'s caption off for its tab bar to stand in its place ([CustomTitleBar]), once it is shown,
 * and gives it back as it goes: true once it has, so the tab bar takes the caption's part; false where it cannot.
 */
@Composable
fun WindowScope.ownTitleBar(): Boolean {
    var own by remember { mutableStateOf(false) }
    DisposableEffect(window) {
        val window = window
        val opened = object : WindowAdapter() {
            override fun windowOpened(event: WindowEvent) {
                own = CustomTitleBar.install(window)
            }
        }
        if (window.isDisplayable) own = CustomTitleBar.install(window) else window.addWindowListener(opened)
        onDispose {
            window.removeWindowListener(opened)
            CustomTitleBar.remove(window)
        }
    }
    return own
}

/**
 * A window's tab bar as the editor draws its own, for the editor's window, an app's and the IDE's alike:
 * the [menu] behind its hamburger at its start, its [startTab] first where there is one, then its [tabs], and its
 * [actions] at its end. Given the [window] whose
 * caption came off, it is the window's title bar too: its logo and [title] first, its own buttons last ([wideButtons]
 * spaced as Windows spaces its own), a press on its empty part moving the window and a double-click maximising it, its
 * top edge the window's top border to the system ([CustomTitleBar]).
 */
@Composable
fun WindowTabBar(
    window: java.awt.Window?,
    state: WindowState,
    title: String,
    wideButtons: Boolean,
    menu: @Composable () -> Unit,
    tabs: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    /** What stands beside the [title] in place of the program's icon ([LocalAppIcon]), in the accent, as an app's own icon. */
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    /** The colour [icon] is drawn in: the interface's accent unless the app has its own. */
    iconTint: Color = Theme.colors.accent,
    /** The app's start as its first tab, always there; none without it. */
    startTab: StartTab? = null,
    /** The [tabs]' drags ([TabStrip]), where they drag. */
    strip: TabStrip? = null,
    onClose: () -> Unit,
) {
    TabBar(
        menu, tabs, actions,
        modifier = if (window != null) Modifier.windowMoves(window, state) else Modifier,
        startTab = startTab,
        tabsArea = if (strip != null) Modifier.tabStripArea(strip) else Modifier,
        leading = {
            if (window != null) {
                Spacer(Modifier.width(6.dp))
                if (icon != null) Icon(icon, tint = iconTint, size = 18.dp) else LocalAppIcon.current?.let { androidx.compose.foundation.Image(it, null, Modifier.size(18.dp)) }
                Spacer(Modifier.width(8.dp))
                Label(title, Modifier.widthIn(max = 320.dp), style = Theme.type.small, color = Theme.colors.textSecondary, maxLines = 1)
                Spacer(Modifier.width(6.dp))
            }
        },
        trailing = if (window != null) {
            { WindowButtons(state, if (wideButtons) WIDE_WINDOW_BUTTON else WINDOW_BUTTON, onClose) }
        } else {
            null
        },
    )
}

/**
 * A press on the title bar where nothing else takes it moves the window through the system's own move, which snaps to
 * the screen's edges, once the pointer moves while pressed; a double-click maximises it or puts it back. The move
 * starts only once the pointer moves: started on the press, the system's move took the pointer until the button went
 * up, and the second click of a double-click never reached the title bar, which took three or four clicks.
 */
private fun Modifier.windowMoves(window: java.awt.Window, state: WindowState): Modifier = pointerInput(window) {
    var lastClick = 0L
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        if (!currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
        if (down.uptimeMillis - lastClick < viewConfiguration.doubleTapTimeoutMillis) {
            lastClick = 0L
            state.placement = if (state.placement == androidx.compose.ui.window.WindowPlacement.Maximized) {
                androidx.compose.ui.window.WindowPlacement.Floating
            } else {
                androidx.compose.ui.window.WindowPlacement.Maximized
            }
            return@awaitEachGesture
        }
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (!change.pressed) {
                lastClick = change.uptimeMillis
                return@awaitEachGesture
            }
            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                lastClick = 0L
                CustomTitleBar.drag(window)
                return@awaitEachGesture
            }
        }
    }
}

/** The window's own buttons at the end of its title bar: minimise, maximise or put back, and close, which turns red. */
@Composable
fun WindowButtons(state: WindowState, width: androidx.compose.ui.unit.Dp, onClose: () -> Unit) {
    val maximised = state.placement == androidx.compose.ui.window.WindowPlacement.Maximized
    WindowButton(Icons.Minimise, "Minimise".loc, Theme.colors.hover, width) { state.isMinimized = true }
    WindowButton(if (maximised) Icons.Restore else Icons.Maximise, if (maximised) "Put back".loc else "Maximise".loc, Theme.colors.hover, width) {
        state.placement = if (maximised) androidx.compose.ui.window.WindowPlacement.Floating else androidx.compose.ui.window.WindowPlacement.Maximized
    }
    WindowButton(Icons.Close, "Close".loc, Color(0xFFC42B1C), width, onClose)
}

/** How wide each of the window's own buttons is: close together, or as far apart as Windows spaces its own. */
val WINDOW_BUTTON = 34.dp
val WIDE_WINDOW_BUTTON = 46.dp

/** How large their glyphs draw, whichever width they are: as large as the editor's other icons read. */
val WINDOW_GLYPH = 20.dp

@Composable
private fun WindowButton(icon: androidx.compose.ui.graphics.vector.ImageVector, tip: String, hoverColour: Color, width: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val hover = rememberHover()
    Tip(tip) {
        Box(
            Modifier.width(width).fillMaxHeight().background(if (hover.hovered) hoverColour else Color.Transparent)
                .hoverable(hover.source).clickable(hover.source, indication = null, onClick = onClick)
                .semantics { contentDescription = tip },
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, size = WINDOW_GLYPH, tint = if (hover.hovered && hoverColour != Theme.colors.hover) Color.White else Theme.colors.textSecondary)
        }
    }
}

/**
 * A document's tab in a window's tab bar ([WindowTabBar]), taller than a pane's: the one in front lit, darker as what is
 * below it and joined to it. One that closes does so from its cross or a middle click, as browsers' and editors' tabs
 * close; an unsaved one wears a dot there until the pointer is on it. Given a [strip] and its [key] there, it drags
 * along the bar and off it ([TabStrip]). [modifier] goes on the tab before its shape; [gestures] take its presses in
 * place of a click selecting it, on a tab of no strip; [end] stands where the cross would, on a tab that does not close.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun WindowTab(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    tip: String?,
    dirty: Boolean = false,
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    gestures: Modifier? = null,
    end: (@Composable (hovered: Boolean) -> Unit)? = null,
    strip: TabStrip? = null,
    key: Any? = null,
    preview: Boolean = false,
    onSelect: () -> Unit,
) {
    val colors = Theme.colors
    val dragging = if (strip != null && key != null) Modifier.stripTab(strip, key, onSelect) else null
    BarTab(
        title, icon, selected, tip, dirty, onClose,
        modifier = modifier.then(dragging ?: Modifier),
        // A tab that drags takes its presses through its drag; any other through [gestures], else a click.
        gestures = if (dragging != null) Modifier else gestures,
        hoverLit = strip?.dragged == null,
        preview = preview,
        end = end,
        onSelect = onSelect,
    )
    // Pulled off the bar, the tab is drawn under the pointer, as it would stand on a bar.
    if (strip != null && key != null) {
        LiftedTab(strip, key) {
            Row(
                Modifier.height(TAB_BAR_HEIGHT - 6.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .background(colors.window)
                    .border(1.dp, colors.border, androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .padding(start = 12.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { TabFace(title, icon, true) {} }
        }
    }
}


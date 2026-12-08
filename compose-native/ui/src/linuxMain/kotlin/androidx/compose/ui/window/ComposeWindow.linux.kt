@file:OptIn(ExperimentalForeignApi::class, InternalComposeUiApi::class)

package androidx.compose.ui.window

import androidx.compose.runtime.Composable
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.key.InternalKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.keyOfKeysym
import androidx.compose.ui.input.pointer.DesktopNativeWheel
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.SystemPointerIcon
import androidx.compose.ui.platform.DefaultArchitectureComponentsOwner
import androidx.compose.ui.platform.FrameRecomposer
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.WindowInfoImpl
import androidx.compose.ui.platform.X11Clipboard
import androidx.compose.ui.platform.systemClipboard
import androidx.compose.ui.platform.x11.*
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.SingleComposeSceneRenderingScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toDpSize
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.DesktopNativeMainThread
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.enableSavedStateHandles
import kotlin.time.TimeSource
import kotlinx.cinterop.*
import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.FramebufferFormat
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import platform.posix.POLLIN
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.read
import platform.posix.write

interface WindowScope {
    /** The X11 window that [Window] made. */
    val window: X11Window
}

/** A window on the X11 display, as [Window] made it. */
class X11Window internal constructor(internal val compose: ComposeX11Window) {
    /** The window's id on the display (an X11 `Window`). */
    val id: ULong get() = compose.id

    var title: String
        get() = compose.title
        set(value) { compose.setTitle(value) }

    /** Closes the window; [runWindows] returns once no window is left. */
    fun close() = compose.dispose()
}

/**
 * Opens a window on the X11 display (DISPLAY) drawing [content] through OpenGL (GLX): Compose's macOS Window, for
 * Linux. [onCloseRequest] runs when the person asks the window manager to close it; by default the window closes.
 * The program then runs [runWindows] on its main thread.
 */
fun Window(
    title: String = "ComposeWindow",
    size: DpSize = DpSize(800.dp, 600.dp),
    onCloseRequest: WindowScope.() -> Unit = { window.close() },
    content: @Composable WindowScope.() -> Unit,
) {
    ComposeX11Window(title, size, onCloseRequest, content)
}

/**
 * The main thread's event loop: X11's events, the work Compose and the program queue (DesktopNativeMainThread) and each
 * window's frames, until no window is left. Where the program paces frames itself ([windowFrames]) it draws them,
 * through [renderWindows]; else each turn draws the windows that want it.
 */
fun runWindows() {
    val display = X11.display
    while (X11.windows.isNotEmpty()) {
        DesktopNativeMainThread.runs()
        memScoped {
            val event = alloc<XEvent>()
            while (XPending(display) > 0) {
                XNextEvent(display, event.ptr)
                if (XFilterEvent(event.ptr, 0UL) != 0) continue
                val target = event.xany.window
                val window = X11.windows[target]
                if (window != null) window.handle(event) else if (target == X11.clipboard.owner) X11.clipboard.handle(event)
            }
        }
        X11.present?.check()
        val paced = windowFrames != null
        if (!paced) for (window in X11.windows.values.toList()) window.renderIfNeeded()
        if ((paced || !windowsWantFrames) && !DesktopNativeMainThread.hasWork && XPending(display) == 0) {
            X11.waitForWork(X11.present?.waitMillis ?: -1)
        }
    }
}

/**
 * Told each time a window comes to want a frame, where the program paces the windows' frames itself, as a frame
 * scheduler does at the screen's refreshes ([atNextRefresh]); it then draws them with [renderWindows]. Unset, each turn of
 * [runWindows] draws the windows that want a frame.
 */
var windowFrames: (() -> Unit)? = null

/** Draws each window that wants a frame; whether one drew. */
fun renderWindows(): Boolean {
    var drew = false
    for (window in X11.windows.values.toList()) if (window.renderIfNeeded()) drew = true
    return drew
}

/** Whether a window wants a frame: its content changed, or what it shows waits for the next frame. */
val windowsWantFrames: Boolean get() = X11.windows.values.any { it.needsRender }

/**
 * Calls [onRefresh] once, on the main thread, as the screen starts its next refresh, told by the X server's Present
 * extension; false, calling nothing, where the server has none. A screen asleep tells none: a tenth of a second on, the
 * call comes anyway.
 */
fun atNextRefresh(onRefresh: () -> Unit): Boolean {
    val present = X11.present ?: return false
    present.ask(onRefresh)
    return true
}

internal object X11 {
    val display: CPointer<Display> = run {
        XInitThreads()
        XOpenDisplay(null) ?: error("No X11 display: DISPLAY names none that answers")
    }
    val screen = XDefaultScreen(display)
    val wmProtocols = XInternAtom(display, "WM_PROTOCOLS", 0)
    val wmDeleteWindow = XInternAtom(display, "WM_DELETE_WINDOW", 0)
    val inputMethod: XIM? = XOpenIM(display, null, null, null)
    val windows = LinkedHashMap<ULong, ComposeX11Window>()
    /** The display's clipboard, the windows' clipboard unless the program gives its own (systemClipboard). */
    val clipboard = X11Clipboard(display).also { if (systemClipboard == null) systemClipboard = it }
    private val cursors = HashMap<Int, Cursor>()

    /** The screen's refreshes, where the server has Present. */
    val present: X11Present? by lazy { X11Present.of(display) }

    /** A pipe the main thread waits on beside the display's connection: work queued from another thread wakes it. */
    private val wakePipe = IntArray(2).also { fds ->
        fds.usePinned { check(platform.posix.pipe(it.addressOf(0)) == 0) { "pipe() failed" } }
        DesktopNativeMainThread.wake = {
            memScoped { val byte = alloc<ByteVar>(); write(fds[1], byte.ptr, 1u) }
        }
    }

    /** Device pixels per dp: Xft.dpi from the display's resources (as desktops set it), over 96. */
    val scale: Float = run {
        val resources = XResourceManagerString(display)?.toKString().orEmpty()
        val dpi = resources.lineSequence().firstOrNull { it.startsWith("Xft.dpi:") }?.substringAfter(':')?.trim()?.toFloatOrNull()
        if (dpi != null && dpi > 0f) dpi / 96f else 1f
    }

    init {
        XkbSetDetectableAutoRepeat(display, 1, null)
    }

    fun cursor(shape: Int): Cursor = cursors.getOrPut(shape) { XCreateFontCursor(display, shape.toUInt()) }

    /** Waits until the display or the main thread's queue has work, or [timeoutMillis] passed (-1: without end). */
    fun waitForWork(timeoutMillis: Int) = memScoped {
        val fds = allocArray<pollfd>(2)
        fds[0].fd = XConnectionNumber(display)
        fds[0].events = POLLIN.toShort()
        fds[1].fd = wakePipe[0]
        fds[1].events = POLLIN.toShort()
        poll(fds, 2u, timeoutMillis)
        if (fds[1].revents.toInt() and POLLIN != 0) {
            val buffer = allocArray<ByteVar>(64)
            read(wakePipe[0], buffer, 64u)
        }
    }
}

internal class ComposeX11Window(
    title: String,
    size: DpSize,
    private val onCloseRequest: WindowScope.() -> Unit,
    content: @Composable WindowScope.() -> Unit,
) : WindowScope {
    private val display = X11.display
    override val window = X11Window(this)
    var title = title
        private set
    var needsRender = true
        private set(value) {
            if (value && !field) windowFrames?.invoke()
            field = value
        }
    private var disposed = false
    private var width = (size.width.value * X11.scale).toInt()
    private var height = (size.height.value * X11.scale).toInt()

    private val windowInfo = WindowInfoImpl().apply { isWindowFocused = true }
    private val archComponentsOwner = DefaultArchitectureComponentsOwner()
    private val frameRecomposer = FrameRecomposer(DesktopNativeMainThread.dispatcher) { needsRender = true }
    private val sceneRenderingScope = SingleComposeSceneRenderingScope { needsRender = true }
    private val platformContext: PlatformContext = object : PlatformContext by PlatformContext.Empty() {
        override val windowInfo get() = this@ComposeX11Window.windowInfo
        override val architectureComponentsOwner get() = archComponentsOwner
        override fun setPointerIcon(pointerIcon: PointerIcon) {
            XDefineCursor(display, id, X11.cursor(cursorShape(pointerIcon)))
        }
    }
    private val scene = CanvasLayersComposeScene(
        frameRecomposer = frameRecomposer,
        platformContext = platformContext,
        invalidateLayout = sceneRenderingScope::onSceneInvalidation,
        invalidateDraw = sceneRenderingScope::onSceneInvalidation,
    )

    val id: ULong
    private val gl: GLXContext
    private val input: XIC?
    private var context: DirectContext? = null
    private var surface: Surface? = null
    private var target: BackendRenderTarget? = null
    private val start = TimeSource.Monotonic.markNow()

    init {
        val attributes = intArrayOf(
            GLX_RGBA, GLX_DOUBLEBUFFER, GLX_RED_SIZE, 8, GLX_GREEN_SIZE, 8, GLX_BLUE_SIZE, 8, GLX_ALPHA_SIZE, 8,
            GLX_STENCIL_SIZE, 8, 0,
        )
        val visual = attributes.usePinned { glXChooseVisual(display, X11.screen, it.addressOf(0)) }
            ?: error("The X11 display offers no OpenGL visual with 8-bit colour and stencil")
        val root = XRootWindow(display, X11.screen)
        id = memScoped {
            val set = alloc<XSetWindowAttributes>()
            set.colormap = XCreateColormap(display, root, visual.pointed.visual, AllocNone)
            set.event_mask = ExposureMask or KeyPressMask or KeyReleaseMask or ButtonPressMask or ButtonReleaseMask or
                PointerMotionMask or StructureNotifyMask or FocusChangeMask or EnterWindowMask or LeaveWindowMask
            XCreateWindow(
                display, root, 0, 0, width.toUInt(), height.toUInt(), 0u, visual.pointed.depth, InputOutput.toUInt(),
                visual.pointed.visual, (CWColormap or CWEventMask).toULong(), set.ptr,
            )
        }
        gl = glXCreateContext(display, visual, null, 1) ?: error("No OpenGL context for the window")
        XFree(visual)
        memScoped {
            val protocols = alloc<AtomVar>()
            protocols.value = X11.wmDeleteWindow
            XSetWMProtocols(display, id, protocols.ptr, 1)
        }
        setTitle(title)
        input = X11.inputMethod?.let { method ->
            XCreateIC(method, XNInputStyle, (XIMPreeditNothing or XIMStatusNothing).toLong(), XNClientWindow, id, XNFocusWindow, id, null)
        }
        X11.windows[id] = this
        XMapWindow(display, id)

        scene.density = Density(X11.scale)
        scene.size = IntSize(width, height)
        scene.setContent { content() }
        archComponentsOwner.enableSavedStateHandles()
        archComponentsOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun setTitle(value: String) {
        title = value
        Xutf8SetWMProperties(display, id, value, value, null, 0, null, null, null)
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        X11.windows.remove(id)
        archComponentsOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        archComponentsOwner.viewModelStore.clear()
        scene.close()
        frameRecomposer.close()
        glXMakeCurrent(display, id, gl)
        surface?.close()
        target?.close()
        context?.close()
        glXMakeCurrent(display, 0UL, null)
        glXDestroyContext(display, gl)
        input?.let { XDestroyIC(it) }
        XDestroyWindow(display, id)
        XFlush(display)
    }

    /**
     * The window's swaps return at once (swap interval 0): the screen's refreshes pace its frames ([atNextRefresh]), and a
     * swap that also waited for one would make each frame wait two. GLX_EXT_swap_control, else GLX_MESA_swap_control;
     * neither there, the driver's own interval stands.
     */
    private fun swapsAtOnce() {
        val ext = memScoped { glXGetProcAddressARB("glXSwapIntervalEXT".cstr.ptr.reinterpret()) }
        if (ext != null) {
            ext.reinterpret<CFunction<(CPointer<Display>?, ULong, Int) -> Unit>>()(display, id, 0)
            return
        }
        val mesa = memScoped { glXGetProcAddressARB("glXSwapIntervalMESA".cstr.ptr.reinterpret()) } ?: return
        mesa.reinterpret<CFunction<(UInt) -> Int>>()(0u)
    }

    /** Draws the window where it wants a frame; whether it drew. */
    fun renderIfNeeded(): Boolean {
        if (!needsRender || disposed) return false
        needsRender = false
        glXMakeCurrent(display, id, gl)
        val context = context ?: DirectContext.makeGL().also {
            context = it
            swapsAtOnce()
        }
        if (surface == null) {
            val target = BackendRenderTarget.makeGL(width, height, 0, 8, 0, FramebufferFormat.GR_GL_RGBA8)
            this.target = target
            surface = Surface.makeFromBackendRenderTarget(
                context, target, SurfaceOrigin.BOTTOM_LEFT, SurfaceColorFormat.RGBA_8888, ColorSpace.sRGB,
            ) ?: error("Skia made no surface for the window's OpenGL framebuffer")
        }
        val canvas = surface!!.canvas
        canvas.clear(0)
        val size = IntSize(width, height)
        windowInfo.containerSize = size
        windowInfo.containerDpSize = size.toSize().toDpSize(scene.density)
        with(sceneRenderingScope) {
            scene.render(frameRecomposer, canvas.asComposeCanvas(), start.elapsedNow().inWholeNanoseconds)
        }
        context.flush()
        glXSwapBuffers(display, id)
        return true
    }

    fun handle(event: XEvent) {
        when (event.type) {
            Expose -> needsRender = true
            ConfigureNotify -> {
                val w = event.xconfigure.width
                val h = event.xconfigure.height
                if (w != width || h != height) {
                    width = w
                    height = h
                    surface?.close(); surface = null
                    target?.close(); target = null
                    scene.size = IntSize(w, h)
                    needsRender = true
                }
            }
            ClientMessage -> if (event.xclient.message_type == X11.wmProtocols &&
                event.xclient.data.l[0].toULong() == X11.wmDeleteWindow) onCloseRequest()
            FocusIn -> { windowInfo.isWindowFocused = true; input?.let { XSetICFocus(it) } }
            FocusOut -> { windowInfo.isWindowFocused = false; input?.let { XUnsetICFocus(it) } }
            MotionNotify -> pointer(PointerEventType.Move, event.xmotion.x, event.xmotion.y, event.xmotion.state)
            EnterNotify -> pointer(PointerEventType.Enter, event.xcrossing.x, event.xcrossing.y, event.xcrossing.state)
            LeaveNotify -> pointer(PointerEventType.Exit, event.xcrossing.x, event.xcrossing.y, event.xcrossing.state)
            ButtonPress, ButtonRelease -> button(event.xbutton, pressed = event.type == ButtonPress)
            KeyPress, KeyRelease -> key(event, pressed = event.type == KeyPress)
        }
    }

    private fun pointer(type: PointerEventType, x: Int, y: Int, state: UInt, button: PointerButton? = null) {
        scene.sendPointerEvent(
            eventType = type,
            position = Offset(x.toFloat(), y.toFloat()),
            keyboardModifiers = modifiers(state),
            button = button,
        )
    }

    private fun button(event: XButtonEvent, pressed: Boolean) {
        val position = Offset(event.x.toFloat(), event.y.toFloat())
        // Buttons 4 to 7 are the wheel's steps: up, down, left, right; each is pressed and released at once.
        val step = when (event.button) {
            4u -> Offset(0f, -1f)
            5u -> Offset(0f, 1f)
            6u -> Offset(-1f, 0f)
            7u -> Offset(1f, 0f)
            else -> null
        }
        if (step != null) {
            if (pressed) scene.sendPointerEvent(
                eventType = PointerEventType.Scroll,
                position = position,
                scrollDelta = step,
                keyboardModifiers = modifiers(event.state),
                nativeEvent = DesktopNativeWheel(scrollAmount = WHEEL_LINES, byPage = false, precise = false),
            )
            return
        }
        val button = when (event.button) {
            1u -> PointerButton.Primary
            2u -> PointerButton.Tertiary
            3u -> PointerButton.Secondary
            8u -> PointerButton.Back
            9u -> PointerButton.Forward
            else -> PointerButton(event.button.toInt() - 1)
        }
        pointer(if (pressed) PointerEventType.Press else PointerEventType.Release, event.x, event.y, event.state, button)
    }

    private fun key(event: XEvent, pressed: Boolean) = memScoped {
        val key = keyOfKeysym(XLookupKeysym(event.xkey.ptr, 0).toLong())
        var codePoint = 0
        if (pressed) {
            val buffer = allocArray<ByteVar>(32)
            val keysym = alloc<KeySymVar>()
            val status = alloc<IntVar>()
            val length = if (input != null) Xutf8LookupString(input, event.xkey.ptr, buffer, 31, keysym.ptr, status.ptr)
            else XLookupString(event.xkey.ptr, buffer, 31, keysym.ptr, null)
            if (length > 0) codePoint = buffer.readBytes(length).decodeToString().let { text ->
                if (text.isEmpty()) 0 else if (text[0].isHighSurrogate() && text.length > 1)
                    0x10000 + ((text[0].code - 0xd800) shl 10) + (text[1].code - 0xdc00) else text[0].code
            }
        }
        scene.sendKeyEvent(
            KeyEvent(
                InternalKeyEvent(
                    key = key,
                    type = if (pressed) KeyEventType.KeyDown else KeyEventType.KeyUp,
                    codePoint = codePoint,
                    modifiers = modifiers(event.xkey.state),
                    nativeEvent = null,
                )
            )
        )
    }

    private fun modifiers(state: UInt) = PointerKeyboardModifiers(
        isCtrlPressed = state and ControlMask.toUInt() != 0u,
        isMetaPressed = state and Mod4Mask.toUInt() != 0u,
        isAltPressed = state and Mod1Mask.toUInt() != 0u,
        isShiftPressed = state and ShiftMask.toUInt() != 0u,
        isCapsLockOn = state and LockMask.toUInt() != 0u,
        isNumLockOn = state and Mod2Mask.toUInt() != 0u,
    )

    private fun cursorShape(icon: PointerIcon): Int = when ((icon as? SystemPointerIcon)?.name) {
        "text" -> XC_xterm
        "pointer" -> XC_hand2
        "crosshair" -> XC_crosshair
        else -> XC_left_ptr
    }

    private companion object {
        /** Lines a wheel step scrolls, as the JVM's desktop reads a Linux wheel (MouseWheelEvent.scrollAmount). */
        const val WHEEL_LINES = 3
    }
}

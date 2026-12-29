@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package toolkit.ui.host

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTransferAction
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.HistoricalChange
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.PlatformArchitectureComponentsOwner
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformDragAndDropManager
import androidx.compose.ui.platform.PlatformDragAndDropSource
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.scene.hasInvalidations
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInput
import java.awt.EventQueue
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import java.awt.dnd.DropTargetListener
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.FocusEvent
import java.awt.event.FocusListener
import java.awt.event.InputMethodEvent
import java.awt.event.InputMethodListener
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent

/**
 * A window whose interface Compose draws on one surface the toolkit owns ([InterfaceSurface]), laid out at exactly that
 * surface's size in device pixels, so nothing drawn is offset from where it is laid out; popups and menus are layers of
 * the same scene, drawn in the same window. Everything happens on AWT's event thread, as in Compose's own windows: the
 * scene composes in the application's one composition ([InterfaceFrames]), in [parent]'s where it is given, so a
 * window opened from another's content shares its state and locals.
 */
class SceneWindow(
    /** The system's window it draws in: a frame of its own, or a dialog over another window. */
    val window: java.awt.Window,
    /** What copy and paste go through: the system's, or a clipboard of a test's own. */
    private val clipboard: java.awt.datatransfer.Clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard,
    private val parent: CompositionContext? = null,
    private val content: @Composable () -> Unit,
) : AutoCloseable {
    /** A window of its own, a frame titled [title]. */
    constructor(
        title: String,
        clipboard: java.awt.datatransfer.Clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard,
        parent: CompositionContext? = null,
        content: @Composable () -> Unit,
    ) : this(javax.swing.JFrame(title), clipboard, parent, content)

    /** What closing the window from its frame does; it closes by default. */
    var onCloseRequest: () -> Unit = ::close

    /** Keys the window hears before its content does, and those its content left; true takes a key. */
    var onPreviewKeyEvent: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { false }
    var onKeyEvent: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { false }

    /**
     * Whether something over the window's content has every key pressed in it now, as F12's card while a person writes in
     * it: what hears the window's keys from the system itself, ahead of [onPreviewKeyEvent], leaves them alone then.
     */
    var keysTaken: () -> Boolean = { false }
        internal set

    private val textInput: SceneTextInput

    /** The one native window everything is drawn on; the system's input methods compose text for it. */
    val canvas: java.awt.Canvas = object : InterfaceCanvas() {
        // X11 asks for what it lost of the window: with no compositor it keeps nothing of what another window covers, as the
        // opening card does while this one opens. Windows and macOS keep each window's picture themselves.
        override fun paint(g: java.awt.Graphics) {
            if (org.lwjgl.system.Platform.get() == org.lwjgl.system.Platform.LINUX) changed()
        }

        override fun update(g: java.awt.Graphics) = Unit
        override fun getInputMethodRequests(): java.awt.im.InputMethodRequests? = textInput.requests

        // The interface as screen readers read it, its semantics node by node.
        override fun getAccessibleContext(): javax.accessibility.AccessibleContext = accessibility.root
    }

    /** The interface as assistive technology reads and drives it. */
    private val accessibility by lazy { SceneAccessibility(canvas) { scale } }

    private var surface: InterfaceSurface? = null
    private var scene: ComposeScene? = null

    /** Whether the window changed since it last drew: its scene asked, its size or density changed. */
    private var dirty = true

    private var focused by mutableStateOf(false)
    private var held = PointerKeyboardModifiers()
    private var containerSize by mutableStateOf(IntSize.Zero)
    private var containerDpSize by mutableStateOf(DpSize.Zero)

    /**
     * The interface's semantics as it stands, the main content's owner first and each layer over it after: what a check
     * finds a piece of the interface by, as a screen reader would. On AWT's event thread.
     */
    val semanticsOwners: List<androidx.compose.ui.semantics.SemanticsOwner> get() = accessibility.semanticsOwners

    /** Frames this window presented, for tests and timings. */
    var frames = 0L
        private set

    /**
     * Whether the window is hidden from the screen until its first frame is on it ([toolkit.ui.WindowFrames.cloak]), so
     * it never shows blank or white first.
     */
    private var cloaked = false

    /**
     * Whether what composes the window has nothing to show in it yet: a window opening maximised holds what it shows
     * only once it stands maximised, never first at the size it opens from. Until then it lays out and draws nothing, and
     * stays hidden as before its first frame ([cloaked]): drawn empty meanwhile, it showed empty, and whatever waited for
     * its first frame (a launcher's card, a start's browser) went with the empty window on the screen. On AWT's event thread.
     */
    var awaitsContent = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) {
                // Set in a frame's composition, the frame lays it out and draws it; outside one, the next does.
                dirty = true
                changed()
            }
        }

    /** Whether it was asked to show ([show]); made ahead ([ready]) and not yet asked, nothing of it is on the screen. */
    private var asked = false

    /** Runs once, on AWT's event thread, when the window has been given its first frame on the screen. */
    var onSeen: () -> Unit = {}

    /** Whether this is the program's first window shown, whose first frame a timed start prints the steps of ([toolkit.ui.StartSteps]). */
    private var firstWindow = false

    /** The size, in device pixels, the scene was last laid out at, which is the surface's. */
    val laidOut: IntSize? get() = scene?.size

    /** The surface's size in device pixels as the system has it; null before it is made. */
    val surfaceSize: Pair<Int, Int>? get() = surface?.deviceSize()

    /** Where the canvas stood on the screen when last asked; null once it may have moved since. On AWT's event thread. */
    private var origin: java.awt.Point? = null

    /** How many times the system was asked where the canvas stands on the screen: what a test counts. */
    internal var originsAsked = 0
        private set

    init {
        // LWJGL sizes every thread's stack as it is first touched: the GPU's views need the size it sets.
        toolkit.lwjgl.LwjglSetup.ensure()
        textInput = SceneTextInput(canvas)
        hosts[window] = this
        (window as? javax.swing.RootPaneContainer)?.contentPane?.add(canvas) ?: window.add(canvas)
        // The canvas is all the window holds, so it has the window's keys from the moment the window opens, not only once
        // clicked: Escape on a dialog just opened reaches the dialog.
        window.focusTraversalPolicy = CanvasFocus(canvas)
        (window as? javax.swing.JFrame)?.defaultCloseOperation = javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE
        (window as? javax.swing.JDialog)?.defaultCloseOperation = javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE
        window.addWindowListener(object : WindowAdapter() {
            override fun windowClosing(e: WindowEvent) = onCloseRequest()
            override fun windowActivated(e: WindowEvent) = focus(true)
            override fun windowDeactivated(e: WindowEvent) = focus(false)

            // Back from the taskbar: what changed while it was there is drawn now.
            override fun windowDeiconified(e: WindowEvent) = changed()
        })
        // Shown again: what changed while it was hidden, which it did not draw then ([wantsFrame]), is drawn now.
        window.addComponentListener(object : ComponentAdapter() {
            override fun componentShown(e: ComponentEvent) = changed()
        })
        canvas.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) {
                origin = null
                changed()
            }

            override fun componentMoved(e: ComponentEvent) {
                origin = null
            }
        })
        // The window, or anything round the canvas, moved or changed size: the canvas may stand elsewhere on the screen.
        canvas.addHierarchyBoundsListener(object : java.awt.event.HierarchyBoundsListener {
            override fun ancestorMoved(e: java.awt.event.HierarchyEvent) {
                origin = null
            }

            override fun ancestorResized(e: java.awt.event.HierarchyEvent) {
                origin = null
            }
        })
        canvas.addHierarchyListener { origin = null }
        // Moved onto a screen of another scale.
        canvas.addPropertyChangeListener("graphicsConfiguration") {
            origin = null
            rescale()
        }
        val mouse = object : java.awt.event.MouseAdapter() {
            override fun mousePressed(e: MouseEvent) = pointer(e)
            override fun mouseReleased(e: MouseEvent) = pointer(e)
            override fun mouseMoved(e: MouseEvent) = pointer(e)
            override fun mouseDragged(e: MouseEvent) = pointer(e)
            override fun mouseEntered(e: MouseEvent) = pointer(e)
            override fun mouseExited(e: MouseEvent) = pointer(e)
            override fun mouseWheelMoved(e: MouseWheelEvent) = pointer(e)
        }
        canvas.addMouseListener(mouse)
        canvas.addMouseMotionListener(mouse)
        canvas.addMouseWheelListener(mouse)
        canvas.focusTraversalKeysEnabled = false
        canvas.enableInputMethods(false)
        canvas.addInputMethodListener(object : InputMethodListener {
            override fun inputMethodTextChanged(event: InputMethodEvent) = textInput.textChanged(event)
            override fun caretPositionChanged(event: InputMethodEvent) = Unit
        })
        canvas.addKeyListener(object : java.awt.event.KeyAdapter() {
            override fun keyPressed(e: KeyEvent) = key(e)
            override fun keyReleased(e: KeyEvent) = key(e)
            override fun keyTyped(e: KeyEvent) = key(e)
        })
        canvas.addFocusListener(object : FocusListener {
            override fun focusGained(e: FocusEvent) = Unit
            override fun focusLost(e: FocusEvent) {
                // Only when the focus has gone for good: a menu or another window takes it for a while, and a window that
                // hides (an embedded editor under a dialog) has it again as it shows.
                if (!e.isTemporary && window.isShowing) scene?.focusManager?.releaseFocus()
            }
        })
    }

    private val scale: Float get() = canvas.graphicsConfiguration?.defaultTransform?.scaleX?.toFloat() ?: 1f

    /** Shows the window at [bounds] (logical pixels) and starts drawing it. On AWT's event thread. */
    fun show(bounds: java.awt.Rectangle) {
        window.bounds = bounds
        show()
    }

    /** Whether it has been shown and draws: hidden since or not. */
    val shown: Boolean get() = surface != null && asked

    /** Whether what it is drawn with is made, shown or not ([ready]). */
    internal val made: Boolean get() = surface != null

    /** Whether it is made ahead and waits to be asked to show ([ready]). */
    internal val waits: Boolean get() = surface != null && !asked

    /** Whether it is to open maximised, which the system may not say of a window it has not shown: what [ready] lays it out for. */
    internal var opensMaximised = false

    /**
     * Whether a window opening maximised has the size of one: macOS zooms it once it shows, over a time of its own, and
     * X11's window manager may resize it after it opened. True on Windows, which opens it at its size. On AWT's event thread.
     */
    val givenItsSize: Boolean
        get() {
            if (!opensMaximised || org.lwjgl.system.Platform.get() == org.lwjgl.system.Platform.WINDOWS) return true
            val (width, height) = surfaceSize ?: return true
            val opens = openingSize(window, canvas, maximised = true)
            return kotlin.math.abs(width - opens.width) <= NEAR && kotlin.math.abs(height - opens.height) <= NEAR
        }

    /**
     * Makes the window ahead of [show], which then shows it at once: its native window, surface and scene are made and
     * its content composed, laid out at the size the window opens at ([openingSize]) and drawn off screen, again as it
     * changes. The system shows nothing of it: no window, no entry on the taskbar, no focus, no input. Where it stands
     * and how large it is are set before, as for [show]. On AWT's event thread, outside any frame.
     */
    fun ready() {
        if (surface == null) make()
    }

    /**
     * Shows the window where it stands and starts drawing it: its surface and scene are made on its native window first,
     * where [ready] has not made them, then it shows, which for a modal dialog runs AWT's events, frames among them,
     * until it closes. On AWT's event thread, outside any frame.
     */
    fun show() {
        check(!shown) { "a window is shown once; it hides and shows again by its visibility" }
        if (surface == null) make() else InterfaceFrames.windowSetsUp()
        asked = true
        changed()
        cloaked = toolkit.ui.WindowFrames.cloak(window)
        // A window whose first frame never comes (its content failing as it is first composed) is shown all the same.
        // One still waiting for what it shows by then draws what it has, as it did before it waited.
        if (cloaked) javax.swing.Timer(FIRST_FRAME_MOST_MS) {
            awaitsContent = false
            showUncloaked()
        }.apply { isRepeats = false }.start()
        window.isVisible = true
        if (firstWindow) toolkit.ui.StartSteps.mark("first window made visible")
        picturing = false
        val picture = ahead ?: return
        ahead = null
        picture.use {
            // Only at the size it was drawn at: another is drawn for as the window's first frame.
            if (!cloaked || surface?.deviceSize() != (it.width to it.height)) return
            cloaked = false
            openedWithPicture = true
            showFirst(it)
        }
        if (firstWindow) toolkit.ui.StartSteps.mark("first frame shown")
        seen()
    }

    /** Makes what the window is drawn with on its native window, and composes its content. */
    private fun make() {
        InterfaceFrames.windowSetsUp()
        firstWindow = !anyShown.getAndSet(true)
        if (firstWindow) toolkit.ui.StartSteps.mark("first window asked to show")
        if (!window.isDisplayable) window.addNotify()
        if (firstWindow) toolkit.ui.StartSteps.mark("first window's native window made")
        DropTarget(canvas, DnDConstants.ACTION_COPY_OR_MOVE or DnDConstants.ACTION_LINK, drops, true)
        val made = InterfaceSurface.of(canvas)
        surface = made
        if (firstWindow) toolkit.ui.StartSteps.mark("first window's surface made")
        pens = PenReader.open(canvas, ::penned)
        val (width, height) = made.deviceSize()
        made.fit(width, height)
        if (firstWindow) toolkit.ui.StartSteps.mark("first window's surface fitted")
        // Compose's Skia implementations of its graphics and text, as Compose's own windows register them.
        registerSkikoComposeImplementation()
        val laid = CanvasLayersComposeScene(
            InterfaceFrames.recomposer, Density(scale), LayoutDirection.Ltr, IntSize(made.width, made.height),
            platformContext = platform,
            invalidateLayout = ::changed,
            invalidateDraw = ::changed,
        )
        scene = laid
        goesBack.addInput(back)
        sized(made.width, made.height)
        laid.setContent(parent ?: InterfaceFrames.recomposer.compositionContext) {
            CompositionLocalProvider(
                LocalClipboard provides SceneClipboard.of(clipboard),
                // Text fields made on a TextFieldValue copy and paste through the older clipboard.
                @Suppress("DEPRECATION") androidx.compose.ui.platform.LocalClipboardManager provides SceneClipboard.textOf(clipboard),
                LocalSceneWindow provides this,
                toolkit.ui.LocalTabWindowPlace provides SceneTabPlace(this),
                toolkit.ui.LocalGpuWarmUp provides InterfaceFrames.warmUp,
                // What the interface reads its window from, as in Compose's own windows: drop targets, dialogs' owners.
                androidx.compose.ui.awt.LocalAwtWindow provides window,
            ) { toolkit.ui.WindowOfItsOwn(content) }
        }
        if (firstWindow) toolkit.ui.StartSteps.mark("first window composed")
        InterfaceFrames.add(this)
        if (window is java.awt.Frame) captureOnRequest()
    }

    /** Shows the window hidden until its first frame, without one. */
    private fun showUncloaked() {
        if (!cloaked) return
        cloaked = false
        toolkit.ui.WindowFrames.show(window)
    }

    /**
     * Saves the first frame window's picture as `-Dtoolkit.ui.capture=<file.png>` asks, a delay after it shows
     * (`-Dtoolkit.ui.captureDelay=<milliseconds>`, 10 s unless given): what an agent looks at in any application on the
     * one-window host, read back from the window's own surface. Once a process.
     */
    private fun captureOnRequest() {
        val file = System.getProperty("toolkit.ui.capture") ?: return
        if (!captureAsked.compareAndSet(false, true)) return
        val delay = System.getProperty("toolkit.ui.captureDelay")?.toIntOrNull() ?: 10_000
        javax.swing.Timer(delay) {
            if (closed) return@Timer
            capture().whenComplete { picture, failure ->
                if (failure != null) System.err.println("The capture to $file failed: $failure")
                else java.io.File(file).absoluteFile.also { it.parentFile?.mkdirs() }.let { javax.imageio.ImageIO.write(picture, "png", it) }
            }
        }.apply { isRepeats = false }.start()
    }

    /** Asks for this window to draw again. */
    private fun changed() {
        if (InterfaceFrames.rendering) return
        dirty = true
        InterfaceFrames.request()
    }

    /**
     * Whether anything shows what the window draws: shown, holding what it shows ([awaitsContent]), and not on the taskbar
     * (AWT counts an iconified frame as showing).
     */
    private val canDraw: Boolean
        get() = shown && !awaitsContent && window.isShowing && (((window as? java.awt.Frame)?.extendedState ?: 0) and java.awt.Frame.ICONIFIED) == 0

    /** Whether its frames are laid out at the size it opens at and drawn off screen, the window not shown yet ([ready]). */
    private val preparing: Boolean get() = waits && (!awaitsContent || picturing)

    /** The picture the window opens with, drawn before it shows ([aboutToShow]); and whether the next frame is to make it. */
    private var ahead: org.jetbrains.skia.Bitmap? = null
    private var picturing = false

    /** Whether it opened with the picture drawn before it showed ([aboutToShow]): what a test looks at. */
    internal var openedWithPicture = false
        private set

    /**
     * The window made ahead is shown right after the frame running now ([show]): that frame, what the interface shows
     * once it is told so, is drawn off screen and kept, and the window opens with it, not waiting for a frame of its own.
     * Only where a window is hidden until it has a frame ([toolkit.ui.WindowFrames.cloaks]). On AWT's event thread.
     */
    internal fun aboutToShow() {
        if (!waits || !toolkit.ui.WindowFrames.cloaks) return
        picturing = true
        dirty = true
    }

    /**
     * Whether the window wants another frame: its scene changed while it drew. A window that cannot draw now (hidden, on
     * the taskbar, not yet shown, or with nothing to show yet) wants none, as a frame would draw nothing of it; it draws once it shows.
     */
    internal fun wantsFrame(): Boolean {
        val laid = scene ?: return false
        if (!canDraw && !preparing) return false
        if (laid.hasInvalidations()) dirty = true
        return dirty
    }

    /** What the window's drawing stands on, as a frame that drew nothing of it and asked again records ([InterfaceFrames]). */
    internal fun drawState(): String {
        val title = (window as? java.awt.Frame)?.title ?: (window as? java.awt.Dialog)?.title ?: ""
        val size = surface?.let { "${it.width}x${it.height}" } ?: "none"
        return "'$title' draws $canDraw, awaits content $awaitsContent, showing ${window.isShowing}, surface $size, dirty $dirty, invalidated ${scene?.hasInvalidations()}"
    }

    private fun rescale() {
        val laid = scene ?: return
        val density = Density(scale)
        if (laid.density != density) {
            laid.density = density
            changed()
        }
    }

    private fun focus(on: Boolean) {
        focused = on
        changed()
    }

    private fun sized(width: Int, height: Int) {
        containerSize = IntSize(width, height)
        containerDpSize = with(Density(scale)) { DpSize(width.toDp(), height.toDp()) }
    }

    /** Draws on this window's surface from here on. */
    internal fun makeCurrent() {
        surface?.makeCurrent()
    }

    /** Whether [layOut] laid the window out this frame, for [draw] to draw it. */
    private var laidThisFrame = false

    /** How a frame of the window failed ([frameFailed]). */
    internal enum class FrameFailure { FIRST, AGAIN, LASTING }

    /** When the failures its frames end in now began, and when the last was; null while they do not fail. */
    private var failing: LongRange? = null

    /** Whether the scene is being laid out. Compose lays nothing out again that failed there, however it changes: a scene whose layout failed stays so. */
    private var layingOut = false

    /**
     * The frame at [nanos] failed to lay the window out or draw it. The next one tries again, until the failure is a
     * lasting one: a layout's, or a drawing's that has failed for [FAILING_NANOS] with no frame between that did not.
     */
    internal fun frameFailed(nanos: Long): FrameFailure {
        laidThisFrame = false
        val since = failing?.takeIf { nanos - it.last < FAILURES_APART }?.first ?: nanos
        val lasting = layingOut || nanos - since >= FAILING_NANOS
        layingOut = false
        // Told once: where no application ends with it, it is tried again only as something changes.
        failing = if (lasting) null else since..nanos
        dirty = !lasting
        return if (lasting) FrameFailure.LASTING else if (since == nanos) FrameFailure.FIRST else FrameFailure.AGAIN
    }

    /**
     * Lays the window out where it changed, at its surface's size; true if it did, and [draw] then draws it. Called again
     * in a frame whose layout changed what the composition shows ([InterfaceFrames]), it lays out what that changed.
     */
    internal fun layOut(): Boolean {
        val made = surface ?: return false
        val laid = scene ?: return false
        // Hidden or on the taskbar: nothing shows what it would draw; it draws as it shows again.
        if (!canDraw && !preparing) return false
        if (!dirty && !laid.hasInvalidations()) return laidThisFrame
        dirty = false
        if (firstWindow && frames == 0L && !preparing && !laidThisFrame) toolkit.ui.StartSteps.mark("first frame started")
        made.makeCurrent()
        // Laid out at the surface's size, from the one device-pixel size the system reports.
        val at = if (preparing) openingSize(window, canvas, opensMaximised) else made.deviceSize().let { (width, height) ->
            made.fit(width, height)
            IntSize(made.width, made.height)
        }
        // Kept where it is the size it was made ready at: what is laid out for it then stands.
        if (laid.size != at) {
            laid.size = at
            sized(at.width, at.height)
        }
        layingOut = true
        laid.measureAndLayout()
        layingOut = false
        accessibility.laidOut()
        if (firstWindow && frames == 0L && !preparing && !laidThisFrame) toolkit.ui.StartSteps.mark("first frame laid out")
        laidThisFrame = true
        return true
    }

    /** Draws the window [layOut] laid out this frame, and hands the picture to the compositor; true if it did. */
    internal fun draw(): Boolean {
        if (!laidThisFrame) return false
        laidThisFrame = false
        val made = surface ?: return false
        val laid = scene ?: return false
        made.makeCurrent()
        val timedFrame = firstWindow && frames == 0L && !preparing
        for (drawing in InterfaceFrames.warmUp.take()) {
            val size = androidx.compose.ui.geometry.Size(drawing.size.width.toFloat(), drawing.size.height.toFloat())
            made.offscreen(
                drawing.size.width, drawing.size.height,
                drawing.parts.map { part ->
                    { offscreen -> androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(Density(scale), LayoutDirection.Ltr, offscreen.asComposeCanvas(), size, part) }
                },
            )
        }
        if (preparing) {
            // Never seen: what it draws with (its text's glyphs, its pictures, the GPU's programs) is there once it shows.
            val size = laid.size ?: return false
            if (picturing) {
                picturing = false
                ahead?.close()
                ahead = made.picture(size.width, size.height) { offscreen -> laid.draw(offscreen.asComposeCanvas()) }
                if (firstWindow) toolkit.ui.StartSteps.mark("first window's picture made")
                return true
            }
            made.offscreen(size.width, size.height, listOf { offscreen -> laid.draw(offscreen.asComposeCanvas()) })
            return true
        }
        val canvas = made.surface!!.canvas
        // A drawing that failed left its transforms and clips on it.
        canvas.restoreToCount(1)
        canvas.clear(0)
        laid.draw(canvas.asComposeCanvas())
        if (timedFrame) toolkit.ui.StartSteps.mark("first frame drawn")
        if (capturing.isNotEmpty()) {
            val asked = capturing.toList()
            capturing.clear()
            // A picture each: whoever has one closes it when they are done with it, whatever the others do.
            for (one in asked) {
                try {
                    one.complete(read(made))
                } catch (failure: Exception) {
                    one.completeExceptionally(failure)
                }
            }
        }
        if (cloaked) {
            // The first frame, put on the window before it shows: the window appears with it.
            cloaked = false
            read(made).use(::showFirst)
            if (timedFrame) toolkit.ui.StartSteps.mark("first frame shown")
        }
        made.present()
        failing = null
        if (timedFrame) toolkit.ui.StartSteps.mark("first frame presented")
        frames++
        seen()
        return true
    }

    /** Puts [picture], the first frame, on the window hidden until it has one, and shows it ([toolkit.ui.WindowFrames.showFirst]). */
    private fun showFirst(picture: org.jetbrains.skia.Bitmap) {
        // Its own memory, not a copy: a maximised window's picture is tens of megabytes.
        val pixels = checkNotNull(picture.peekPixels()) { "the picture has no pixels" }.use { it.addr }
        toolkit.ui.WindowFrames.showFirst(window, canvas, org.lwjgl.system.MemoryUtil.memByteBuffer(pixels, picture.width * picture.height * 4), picture.width, picture.height)
    }

    private var toldSeen = false

    /** The window is on the screen with its first frame: tells [onSeen], after this frame or event, as it may change what the interface shows. */
    private fun seen() {
        if (toldSeen) return
        toldSeen = true
        EventQueue.invokeLater { if (!closed) onSeen() }
    }

    /** Those who asked for the next frame's picture, read back from the surface as it is drawn. */
    private val capturing = ArrayList<java.util.concurrent.CompletableFuture<org.jetbrains.skia.Bitmap>>()

    /** The window goes without drawing again: whoever asked for a picture hears [why]. */
    private fun captureNoMore(why: String) {
        val asked = capturing.toList()
        capturing.clear()
        for (one in asked) one.completeExceptionally(IllegalStateException(why))
    }

    /**
     * The window's next frame as it presents it, read back from its own surface, device pixel for device pixel: what
     * the compositor is handed, whatever covers the window or wherever it stands. On AWT's event thread.
     */
    fun capture(): java.util.concurrent.CompletableFuture<java.awt.image.BufferedImage> = capturePixels().thenApply { bitmap ->
        try {
            // BGRA in memory on every platform, whatever Skia's own N32 order there: as a little-endian int, ARGB.
            val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            val pixels = (image.raster.dataBuffer as java.awt.image.DataBufferInt).data
            java.nio.ByteBuffer.wrap(bitmap.readPixels()!!).order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(pixels)
            image
        } finally {
            bitmap.close()
        }
    }

    /**
     * As [capture], the picture kept as Skia's, unconverted: BGRA, premultiplied, immutable, so the interface draws it
     * and another thread encodes it without a copy. It is the caller's own, who closes it. On AWT's event thread.
     */
    fun capturePixels(): java.util.concurrent.CompletableFuture<org.jetbrains.skia.Bitmap> {
        val asked = java.util.concurrent.CompletableFuture<org.jetbrains.skia.Bitmap>().also { capturing += it }
        dirty = true
        InterfaceFrames.request()
        return asked
    }

    private fun read(made: InterfaceSurface): org.jetbrains.skia.Bitmap =
        made.surface!!.pixels(made.width, made.height) ?: error("the window's surface could not be read back")

    /** The pens over the canvas, where the system tells of them; what the last one is doing; and whether a mouse is over it. */
    private var pens: PenReader? = null
    private val pen = PenInput()
    private var mouseOver = false

    private fun pointer(e: MouseEvent) {
        val laid = scene ?: return
        held = SceneInput.modifiers(e)
        if (e.id == MouseEvent.MOUSE_PRESSED) canvas.requestFocusInWindow()
        // What the system has the mouse do as a pen does it: the pen's own readings say it.
        pens?.copied(e)?.let { return penned(it) }
        // A pen's touch is not broken by a mouse, nor by the mouse's leaving, which the pen's coming told already.
        if (pen.busy || pen.present && e.id == MouseEvent.MOUSE_EXITED) return
        // The mouse is the pointer now, not a pen left in the air.
        if (pen.present) send(pen.left())
        mouseOver = e.id != MouseEvent.MOUSE_EXITED
        heard { laid.sendPointerEvent(
            eventType = SceneInput.type(e),
            position = Offset(e.x * scale, e.y * scale),
            scrollDelta = SceneInput.scroll(e),
            timeMillis = e.`when`,
            type = PointerType.Mouse,
            buttons = SceneInput.buttons(e),
            keyboardModifiers = held,
            nativeEvent = e,
            button = SceneInput.button(e),
        ) }
    }

    /** What a pen did: a touch is a stylus's or an eraser's, with its pressure; one in the air points as a mouse does. */
    private fun penned(said: List<PenMessage>) {
        for (message in said) {
            val events = when (message) {
                is PenMessage.Read -> {
                    message.keys?.let { held = it }
                    pen.read(message.readings)
                }
                PenMessage.Left -> pen.left()
                PenMessage.Lost -> pen.lost()
            }
            if (events.any { it.type == PointerEventType.Press }) canvas.requestFocusInWindow()
            send(events)
        }
    }

    private fun send(events: List<PenEvent>) {
        val laid = scene ?: return
        if (events.isNotEmpty() && mouseOver) {
            // The pen is the pointer now, not the mouse.
            mouseOver = false
            heard { laid.sendPointerEvent(PointerEventType.Exit, events.first().position, type = PointerType.Mouse, keyboardModifiers = held) }
        }
        for (event in events) {
            val now = System.currentTimeMillis()
            val ended = event.samples.last().timeMillis
            heard { laid.sendPointerEvent(
                eventType = event.type,
                pointers = listOf(
                    ComposeScenePointer(
                        id = PointerId(0),
                        position = event.position,
                        pressed = event.held != null,
                        type = if (!event.touch) PointerType.Mouse else if (event.eraser) PointerType.Eraser else PointerType.Stylus,
                        pressure = event.pressure,
                        historical = event.samples.dropLast(1).map { HistoricalChange(now - (ended - it.timeMillis), it.position) },
                    ),
                ),
                buttons = PointerButtons(
                    isPrimaryPressed = event.held == PointerButton.Primary,
                    isSecondaryPressed = event.held == PointerButton.Secondary,
                    isTertiaryPressed = event.held == PointerButton.Tertiary,
                ),
                keyboardModifiers = held,
                timeMillis = now,
                nativeEvent = PenSamples(event.samples),
                button = event.button,
            ) }
        }
    }

    private fun key(e: KeyEvent) {
        val laid = scene ?: return
        held = SceneInput.modifiers(e)
        // The character of a key the window took (Ctrl+comma's comma, on Linux) is no text for its content.
        if (e.id == KeyEvent.KEY_TYPED && pressTaken) return e.consume()
        val event = SceneInput.key(e)
        val before = onPreviewKeyEvent(event)
        val within = !before && (heard { laid.sendKeyEvent(event) } ?: return)
        // An Escape that nothing in it used goes back by one step: it closes the popup opened last, and only with none open
        // is it the program's, which would drop what is chosen behind an open menu.
        val after = !before && !within && (event.type == KeyEventType.KeyDown && event.key == Key.Escape && back.goes() || onKeyEvent(event))
        if (e.id == KeyEvent.KEY_PRESSED) pressTaken = before || after
        if (before || within || after) e.consume()
    }

    /** What in this window goes back, each opened after those before it. Its own: an empty platform's is one for every window. */
    private val goesBack = NavigationEventDispatcher()

    /** Takes an Escape that nothing in the window used to what goes back by one, as a popup that closes on it. */
    private val back = object : NavigationEventInput() {
        private var heard = false

        override fun onHasEnabledHandlersChanged(hasEnabledHandlers: Boolean) {
            heard = hasEnabledHandlers
        }

        /** Whether something went back. */
        fun goes(): Boolean = heard.also { if (it) dispatchOnBackCompleted() }
    }

    /** The last failure of an event's hearing that did not end the application ([heard]): a layout's may be among them unrecognised. */
    private var eventFailure: Throwable? = null

    /**
     * Has the scene hear an event by [tell]; null where that fails. Compose lays the scene out before and after it hears
     * one, and a layout that fails there has broken the scene as one of a frame has ([frameFailed]), which would tell of
     * it by an error that names nothing: it ends the application here. What else fails goes to the thread's handler.
     */
    private inline fun <T> heard(tell: () -> T): T? = try {
        tell()
    } catch (failure: Throwable) {
        eventFailure = failure
        if (InterfaceFrames.onFailure == null || failure.stackTrace.none(::laysOut)) throw failure
        InterfaceFrames.fail(failure)
        null
    }

    /**
     * What broke the scene's layout, where [failure] is a frame's. Compose says no more than that the layout is "not idle"
     * where an earlier one failed: the event's then ([heard]), as one whose stack does not name the layout.
     */
    internal fun causeOf(failure: Throwable): Throwable {
        val earlier = eventFailure
        if (earlier == null || earlier === failure || failure.message?.contains("not idle before") != true) return failure
        return earlier.also { it.addSuppressed(failure) }
    }

    /** Whether the key pressed last was taken by the window's own hearing ([onPreviewKeyEvent], [onKeyEvent]), not its content. */
    private var pressTaken = false

    /** What the scene asks of the window it is drawn in. */
    private val platform = object : PlatformContext by PlatformContext.Empty() {
        private val owners = PlatformContext.Empty().architectureComponentsOwner

        override val architectureComponentsOwner = object : PlatformArchitectureComponentsOwner by owners {
            override val navigationEventDispatcherOwner = object : NavigationEventDispatcherOwner {
                override val navigationEventDispatcher get() = goesBack
            }
        }

        override val windowInfo = object : WindowInfo {
            override val isWindowFocused: Boolean get() = focused
            override val keyboardModifiers: PointerKeyboardModifiers get() = held
            override val containerSize: IntSize get() = this@SceneWindow.containerSize
            override val containerDpSize: DpSize get() = this@SceneWindow.containerDpSize
        }

        override suspend fun startInputMethod(request: PlatformTextInputMethodRequest): Nothing = textInput.start(request)

        override val semanticsOwnerListener: PlatformContext.SemanticsOwnerListener get() = accessibility

        // Lazy lists compose their next rows in the time between frames.
        override val prefetchScheduler = IdlePrefetch(InterfaceFrames::idle) { !closed }

        override fun setPointerIcon(pointerIcon: androidx.compose.ui.input.pointer.PointerIcon) {
            canvas.cursor = SceneInput.cursor(pointerIcon)
        }

        override fun requestFocus(): Boolean {
            // Swing says no while the window is not active, though the canvas has the focus once it is.
            canvas.requestFocusInWindow()
            return true
        }

        override fun convertLocalToScreenPosition(localPosition: Offset): Offset {
            val origin = screenOrigin()
            return Offset(origin.x * scale + localPosition.x, origin.y * scale + localPosition.y)
        }

        override fun convertScreenToLocalPosition(positionOnScreen: Offset): Offset {
            val origin = screenOrigin()
            return Offset(positionOnScreen.x - origin.x * scale, positionOnScreen.y - origin.y * scale)
        }

        /**
         * Where the canvas stands on the screen; before it shows, where its window is placed to show it. Asked of the
         * system once after each move ([origin]): the scene asks every frame, and Windows answers on its toolkit thread,
         * which a frame waited for behind the window's own messages.
         */
        private fun screenOrigin(): java.awt.Point {
            origin?.let { return it }
            if (!canvas.isShowing) return java.awt.Point(window.x + window.insets.left, window.y + window.insets.top)
            originsAsked++
            return canvas.locationOnScreen.also { origin = it }
        }

        override val dragAndDropManager: PlatformDragAndDropManager = object : PlatformDragAndDropManager {
            // Nothing in the interface drags out of a window to the system: drops come in from it.
            override val isRequestDragAndDropTransferRequired: Boolean get() = false
            override fun requestDragAndDropTransfer(source: PlatformDragAndDropSource, offset: Offset) = Unit
        }
    }

    /** [of], as a drop target is given it: whether the target itself accepted or refused it, which its window then leaves as it is. */
    private class AnsweredDrag(of: DropTargetDragEvent) : DropTargetDragEvent(of.dropTargetContext, of.location, of.dropAction, of.sourceActions) {
        var answered = false
            private set

        override fun acceptDrag(dragOperation: Int) {
            answered = true
            super.acceptDrag(dragOperation)
        }

        override fun rejectDrag() {
            answered = true
            super.rejectDrag()
        }
    }

    /** Drops from the system (files dragged in from Explorer and the like), handed to the scene's drop targets. */
    private val drops = object : DropTargetListener {
        private fun at(point: java.awt.Point) = Offset(point.x * scale, point.y * scale)
        private fun action(awt: Int) = when (awt) {
            DnDConstants.ACTION_COPY -> DragAndDropTransferAction.Copy
            DnDConstants.ACTION_MOVE -> DragAndDropTransferAction.Move
            DnDConstants.ACTION_LINK -> DragAndDropTransferAction.Link
            else -> null
        }

        override fun dragEnter(e: DropTargetDragEvent) {
            val root = scene?.rootDragAndDropNode ?: return e.rejectDrag()
            val event = DragAndDropEvent(action(e.dropAction), AnsweredDrag(e), at(e.location))
            if (root.acceptDragAndDropTransfer(event)) {
                root.onStarted(event)
                root.onEntered(event)
                // Enters the target under it too, which then answers the first move: one that is let go at once has no other.
                dragOver(e)
            } else {
                e.rejectDrag()
            }
        }

        override fun dragOver(e: DropTargetDragEvent) {
            val root = scene?.rootDragAndDropNode ?: return e.rejectDrag()
            val asked = AnsweredDrag(e)
            root.onMoved(DragAndDropEvent(action(e.dropAction), asked, at(e.location)))
            if (!root.hasEligibleDropTarget) e.rejectDrag() else if (!asked.answered) e.acceptDrag(e.dropAction)
        }

        override fun dropActionChanged(e: DropTargetDragEvent) {
            scene?.rootDragAndDropNode?.onChanged(DragAndDropEvent(action(e.dropAction), AnsweredDrag(e), at(e.location)))
        }

        override fun dragExit(e: DropTargetEvent) {
            val root = scene?.rootDragAndDropNode ?: return
            val event = DragAndDropEvent(null, e, Offset.Zero)
            root.onExited(event)
            root.onEnded(event)
        }

        override fun drop(e: DropTargetDropEvent) {
            val root = scene?.rootDragAndDropNode ?: return e.rejectDrop()
            val event = DragAndDropEvent(action(e.dropAction), e, at(e.location))
            e.acceptDrop(e.dropAction)
            e.dropComplete(root.onDrop(event))
            root.onEnded(event)
        }
    }

    /** Ends drawing and closes the window. On AWT's event thread. */
    /** Whether it has closed, for good. */
    var closed = false
        private set

    override fun close() {
        check(EventQueue.isDispatchThread()) { "a window closes on AWT's event thread" }
        if (closed) return
        closed = true
        captureNoMore("the window closed before it drew again")
        showUncloaked()
        InterfaceFrames.remove(this)
        // What its content lets go of as it goes is let go of on its surface, before the surface goes.
        surface?.makeCurrent()
        scene?.close()
        goesBack.dispose()
        // After the content, whose title bar puts its window's procedure back as it goes, and before the window.
        pens?.close()
        pens = null
        ahead?.close()
        ahead = null
        InterfaceFrames.endFrame(this)
        surface?.close()
        scene = null
        surface = null
        window.dispose()
        hosts.remove(window)
    }

    /** Takes the window away without closing its content, whose composition failed: its effects' ends would run in pieces. */
    internal fun drop() {
        if (closed) return
        closed = true
        captureNoMore("the window's content failed before it drew again")
        pens?.close()
        pens = null
        ahead?.close()
        ahead = null
        window.dispose()
        hosts.remove(window)
    }

    companion object {
        /** How long a window waits hidden for its first frame before it shows without one. */
        private const val FIRST_FRAME_MOST_MS = 3000

        /** How long the window's drawing may go on failing before it is taken to last. */
        private const val FAILING_NANOS = 2_000_000_000L

        /**
         * Whether [call] is one of Compose's that measure or place a scene's nodes. No event's own handling runs in one.
         * More than the outermost alone, which a stack too deep to be kept whole has lost.
         */
        private fun laysOut(call: StackTraceElement) =
            call.className.startsWith("androidx.compose.ui.node.") && ("easure" in call.methodName || call.methodName.startsWith("place"))

        /** Frames that failed further apart than this, in nanoseconds, are failures of their own ([frameFailed]). */
        private const val FAILURES_APART = 1_000_000_000L

        /** How far a size, in device pixels, may be from the one reckoned for it. */
        private const val NEAR = 8

        private val hosts = java.util.WeakHashMap<java.awt.Window, SceneWindow>()
        private val captureAsked = java.util.concurrent.atomic.AtomicBoolean(false)
        private val anyShown = java.util.concurrent.atomic.AtomicBoolean(false)

        /** The host drawing [window], if the one-window host draws it. On AWT's event thread. */
        fun of(window: java.awt.Window): SceneWindow? = hosts[window]

        /**
         * Whether [component] is the surface a one-window host draws its interface on, which hears a key before the
         * window's hook does, rather than a view of a document's own or the window itself.
         */
        fun drawsInterface(component: java.awt.Component?): Boolean = component is InterfaceCanvas
    }
}

/** The kind of a [SceneWindow.canvas], by which [SceneWindow.drawsInterface] knows it. */
private abstract class InterfaceCanvas : java.awt.Canvas()

/** The window the content is drawn in; null outside the one-window host. */
val LocalSceneWindow = androidx.compose.runtime.staticCompositionLocalOf<SceneWindow?> { null }

/** The focus of a window whose one component is [canvas]: the canvas, first, last and every step between. */
private class CanvasFocus(private val canvas: java.awt.Canvas) : java.awt.FocusTraversalPolicy() {
    override fun getComponentAfter(root: java.awt.Container, component: java.awt.Component): java.awt.Component = canvas
    override fun getComponentBefore(root: java.awt.Container, component: java.awt.Component): java.awt.Component = canvas
    override fun getFirstComponent(root: java.awt.Container): java.awt.Component = canvas
    override fun getLastComponent(root: java.awt.Container): java.awt.Component = canvas
    override fun getDefaultComponent(root: java.awt.Container): java.awt.Component = canvas
}

/**
 * Where [scene]'s window lies for a tab bar in it ([toolkit.ui.TabWindowPlace]): its canvas on the screen and the
 * screen's scale, the system's pointer (as a tip reads it, [toolkit.ui.LocalPointerOnScreen]), and its place among the
 * program's windows, the one in use in front.
 */
private class SceneTabPlace(private val scene: SceneWindow) : toolkit.ui.TabWindowPlace {
    override fun rootOnScreen(): toolkit.ui.RootOnScreen? = scene.canvas.takeIf { it.isShowing }?.let { canvas ->
        val at = canvas.locationOnScreen
        toolkit.ui.RootOnScreen(at.x.toDouble(), at.y.toDouble(), canvas.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0)
    }

    override fun pointerOnScreen(): androidx.compose.ui.unit.IntOffset? =
        (if (toolkit.ui.OffScreen.running) java.awt.Point(toolkit.ui.OffScreen.AT, toolkit.ui.OffScreen.AT) else runCatching { java.awt.MouseInfo.getPointerInfo()?.location }.getOrNull())
            ?.let { androidx.compose.ui.unit.IntOffset(it.x, it.y) }

    override fun inFront(): Int {
        val window = javax.swing.SwingUtilities.getWindowAncestor(scene.canvas) ?: return 0
        return if (window.isActive) Int.MAX_VALUE else java.awt.Window.getOwnerlessWindows().indexOf(window)
    }
}

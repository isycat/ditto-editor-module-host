@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package toolkit.ui.host

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.future.await
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.DialogState
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowScope
import androidx.compose.ui.window.WindowState
import java.awt.EventQueue
import java.awt.Frame
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.util.concurrent.CountDownLatch
import javax.swing.JDialog
import javax.swing.JFrame
import kotlin.math.roundToInt

/**
 * The applications' windows, drawn by the one-window host ([SceneWindow]), which draws each window's menus, popups and
 * views in the window itself. Their content sees the window as the frame or dialog it is.
 */
interface AppWindowScope : WindowScope {
    override val window: JFrame
}

interface AppDialogScope : WindowScope {
    override val window: JDialog
}

/**
 * Runs an application's windows until it exits ([ApplicationScope.exitApplication]): blocks the calling thread, which is
 * not AWT's, until every window it opened has closed.
 * A failure composing it (a window that cannot be made, as where the system has no OpenGL for the interface) or in an
 * effect or a scope of its windows, which ends their composition, ends it, as does a window's layout that fails, or its
 * drawing that goes on failing for two seconds (one that passes before is reported, and the application goes on). It
 * is thrown here, as Compose's own does, so the program says why and ends rather than waiting on windows that never come.
 */
fun runApplication(content: @Composable ApplicationScope.() -> Unit) = runApplication(onFailure = {}, content)

/**
 * [runApplication], told of the failure that ends it by [onFailure] before its windows go, so that a program can save what
 * is unsaved. The interface composes and draws no more, and the scopes and effects made in it have ended (but not where a
 * layout or drawing failed), but what the program has in memory is as it was. On AWT's event thread, as the interface's own code;
 * it may wait for work on other threads, but not for more of the event thread's. A failure of its own is added to the one thrown here, and where it
 * takes longer than [FAILURE_WAIT_SECONDS] the application ends without it, its windows standing until the process ends.
 */
fun runApplication(onFailure: (Throwable) -> Unit, content: @Composable ApplicationScope.() -> Unit) {
    check(!EventQueue.isDispatchThread()) { "an application runs from a thread of its own, not AWT's" }
    // Compose's Skia implementations of its graphics and text, as Compose's own application registers them: a program
    // may make graphics before any window exists (a vector painter as a window's icon).
    androidx.compose.ui.platform.registerSkikoComposeImplementation()
    // The interface's OpenGL context made while the first window's content is composed, so that window does not wait
    // for the graphics driver; once AWT's toolkit has started, so the two never open their connections to the window
    // system at the same time.
    java.awt.Toolkit.getDefaultToolkit()
    GlContext.prepare()
    val ended = CountDownLatch(1)
    var failed: Throwable? = null
    lateinit var composition: Composition
    EventQueue.invokeAndWait {
        // Ahead of the work the program starts beside it before its first window is drawn (InterfaceFrames keeps it so).
        UiThreadPriority.keep()
        InterfaceFrames.failed = false
        InterfaceFrames.onFailure = { failure ->
            InterfaceFrames.failed = true
            // The first is what ended it; later ones come of a composition already ended.
            if (failed == null) failed = failure
            ended.countDown()
        }
        var open by mutableStateOf(true)
        val scope = object : ApplicationScope {
            override fun exitApplication() {
                open = false
            }
        }
        composition = Composition(NoNodes, InterfaceFrames.recomposer.compositionContext)
        composition.setContent {
            if (open) {
                // What the application reads before it is in a window, as the icons it gives them: the main screen's.
                val screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.defaultTransform.scaleX.toFloat()
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalDensity provides androidx.compose.ui.unit.Density(screen),
                    LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr,
                ) { scope.content() }
            } else {
                // Its windows have left the composition, closing as they did.
                SideEffect { ended.countDown() }
            }
        }
        InterfaceFrames.request()
    }
    ended.await()
    failed?.let { failure ->
        if (!told(onFailure, failure)) {
            System.err.println("what the program does as its interface fails took longer than $FAILURE_WAIT_SECONDS s: it ends without it")
            // The event thread may never be free again: nothing waits for it.
            EventQueue.invokeLater {
                InterfaceFrames.onFailure = null
                InterfaceFrames.dropWindows()
            }
            throw failure
        }
    }
    EventQueue.invokeAndWait {
        InterfaceFrames.onFailure = null
        // A composition that failed is not disposed of: its effects' ends would run on a composition in pieces.
        // Its windows go, so none stands dead, nor keeps the process from ending once its main does.
        if (failed == null) composition.dispose() else InterfaceFrames.dropWindows()
    }
    failed?.let { throw it }
}

/** Tells [hearer] of [failure] on AWT's event thread; whether it was done within [FAILURE_WAIT_SECONDS]. */
private fun told(hearer: (Throwable) -> Unit, failure: Throwable): Boolean {
    val done = CountDownLatch(1)
    EventQueue.invokeLater {
        try {
            hearer(failure)
        } catch (another: Throwable) {
            if (another !== failure) failure.addSuppressed(another)
        } finally {
            done.countDown()
        }
    }
    return done.await(FAILURE_WAIT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
}

/** How long a program may take over a failure of its interface ([runApplication]) before it ends regardless. */
const val FAILURE_WAIT_SECONDS = 10L

/** An application composes no nodes of its own: only windows, which are effects. */
private object NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
}

/**
 * A top-level window, as Compose's `Window`: placed, sized and maximised as [state] says, which follows the window as
 * the person moves, resizes and maximises it. Not [visible] from the start, it is made ahead ([SceneWindow.ready]): its
 * content is composed, laid out at the size the window opens at and drawn, while the system has no window to show, and
 * the same content shows once it is [visible]. [onSeen] runs once, when its first frame is on the screen.
 */
@Composable
fun AppWindow(
    onCloseRequest: () -> Unit,
    state: WindowState,
    title: String,
    icon: Painter? = null,
    visible: Boolean = true,
    undecorated: Boolean = false,
    resizable: Boolean = true,
    focusable: Boolean = true,
    alwaysOnTop: Boolean = false,
    onPreviewKeyEvent: (KeyEvent) -> Boolean = { false },
    onKeyEvent: (KeyEvent) -> Boolean = { false },
    /** The window's file dialogs, where its own code asks for files too ([toolkit.ui.rememberFileDialogs]); its own otherwise. */
    fileDialogs: toolkit.ui.FileDialogs? = null,
    /** The taskbar group it joins apart from the app's own (its Windows app id, [TaskbarEntry.follow]); the app's where null. */
    taskbarGroup: String? = null,
    /**
     * Whether its tab bar will stand in for its title bar ([toolkit.ui.CustomTitleBar.install]): where the system
     * then makes it without a frame ([toolkit.ui.CustomTitleBar.undecorates]), it is made so.
     */
    ownTitleBar: Boolean = false,
    /** Whether the window's program has a use of its own for a key now, which F12's bug report then leaves to it. */
    ownsKey: (KeyEvent) -> Boolean = { false },
    onSeen: () -> Unit = {},
    content: @Composable AppWindowScope.() -> Unit,
) {
    val undecorated = undecorated || (ownTitleBar && toolkit.ui.CustomTitleBar.undecorates)
    // A project browser under 600 wide has the bar and the sizes of one, as the editor's own window does.
    if (ownTitleBar) remember { toolkit.ui.InterfaceLook.opensFirst(if (state.placement == WindowPlacement.Floating) state.size.width else androidx.compose.ui.unit.Dp.Infinity) }
    val frame = remember { JFrame().also { TaskbarEntry.follow(it, taskbarGroup) } }
    val scope = remember { object : AppWindowScope { override val window: JFrame = frame } }
    // F12 files or submits a bug report of what the window shows, read back from its own surface, where the program has
    // no use of its own for it.
    val reporter = rememberWindowBugReporter(frame)
    val host = hosted(frame, scope, fileDialogs, content, reporter = reporter)
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    SideEffect {
        frame.title = title
        frame.iconImage = icon?.toAwtImage(density, direction)
        if (!frame.isDisplayable) frame.isUndecorated = undecorated
        frame.isResizable = resizable
        frame.focusableWindowState = focusable
        frame.isAlwaysOnTop = alwaysOnTop
        host.onCloseRequest = onCloseRequest
        host.onPreviewKeyEvent = { reporter.holds(it) || !ownsKey(it) && reporter.key(it) || reporter.leaves(it) && onPreviewKeyEvent(it) }
        host.onKeyEvent = { reporter.leaves(it) && onKeyEvent(it) }
        host.keysTaken = { reporter.takesKeys }
        host.onSeen = onSeen
    }
    Placed(host, frame, state.size, state.position, visible, state)
}

/**
 * A dialog over the window it is opened from, as Compose's `DialogWindow`: modal to that window, as Compose's are, unless
 * not [modal]. Unlike Compose's, one aligned ([WindowPosition.Aligned]) is so on that window, and whole on its screen.
 */
@Composable
fun AppDialog(
    onCloseRequest: () -> Unit,
    state: DialogState,
    title: String,
    icon: Painter? = null,
    visible: Boolean = true,
    undecorated: Boolean = false,
    transparent: Boolean = false,
    resizable: Boolean = true,
    focusable: Boolean = true,
    modal: Boolean = true,
    onPreviewKeyEvent: (KeyEvent) -> Boolean = { false },
    onKeyEvent: (KeyEvent) -> Boolean = { false },
    content: @Composable AppDialogScope.() -> Unit,
) {
    val owner = LocalSceneWindow.current?.window
    val dialog = remember { JDialog(owner, if (modal) java.awt.Dialog.ModalityType.DOCUMENT_MODAL else java.awt.Dialog.ModalityType.MODELESS) }
    val scope = remember { object : AppDialogScope { override val window: JDialog = dialog } }
    // F12 works inside dialogs (Preferences, Shortcuts, Save prompt) too, capturing the dialog window whole.
    val reporter = rememberWindowBugReporter(dialog)
    val host = hosted(dialog, scope, null, content, modal = modal, reporter = reporter)
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    SideEffect {
        dialog.title = title
        dialog.setIconImage(icon?.toAwtImage(density, direction))
        if (!dialog.isDisplayable) dialog.isUndecorated = undecorated
        dialog.isResizable = resizable
        dialog.focusableWindowState = focusable
        host.onCloseRequest = onCloseRequest
        host.onPreviewKeyEvent = { reporter.key(it) || reporter.leaves(it) && onPreviewKeyEvent(it) }
        host.onKeyEvent = { reporter.leaves(it) && onKeyEvent(it) }
        host.keysTaken = { reporter.takesKeys }
    }
    Placed(host, dialog, state.size, state.position, visible, null)
}

/**
 * Whether [event] is still the window's program's: from F12 until its card is put away, what is pressed is the card's,
 * typed into it or not. A key let go stays the program's, which may have had it held as the card opened.
 */
private fun toolkit.ui.BugReporter.leaves(event: KeyEvent): Boolean = !takesKeys || event.type == KeyEventType.KeyUp

/** Bug reporter wired for any desktop window or dialog ([AppWindow], [AppDialog]), supporting both Save and Submit to dittoSPACE. */
@Composable
private fun rememberWindowBugReporter(window: java.awt.Window): toolkit.ui.BugReporter {
    val reporting = rememberCoroutineScope()
    return remember(window) {
        toolkit.ui.BugReporter(
            reporting,
            capture = { checkNotNull(SceneWindow.of(window)) { "the window is not drawn yet" }.capturePixels().await() },
            filer = { toolkit.bugs.BugFiling.filer ?: toolkit.bugs.BugReports().filer },
            source = { toolkit.bugs.BugReports.source },
            reveal = { directory -> toolkit.shell.Outside.reveal(java.nio.file.Path.of(directory)) },
            spelling = toolkit.ui.spell.SystemSpell::find,
            submitter = { toolkit.bugs.defaultBugSubmitter() },
        )
    }
}

/**
 * [window]'s host, made once, composing [content] in this composition's context, with the file dialogs the window uses
 * ([toolkit.ui.WindowFileDialogs]); closed as it leaves.
 */
@Composable
private fun <S : WindowScope> hosted(
    window: java.awt.Window, scope: S, fileDialogs: toolkit.ui.FileDialogs?, content: @Composable S.() -> Unit,
    /** It keeps the window it is over from input. */
    modal: Boolean = false,
    /** Its feedback, whose card it draws over its content. */
    reporter: toolkit.ui.BugReporter,
): SceneWindow {
    val parent = rememberCompositionContext()
    val current by rememberUpdatedState(content)
    val host = remember {
        SceneWindow(window, parent = parent) {
            // Its popups' and notices' places, which the content and what is drawn over it both keep.
            CompositionLocalProvider(toolkit.ui.LocalPopupPlaces provides remember { toolkit.ui.PopupPlaces() }) {
                toolkit.ui.WindowFileDialogs(fileDialogs, remember { toolkit.ui.FileWindow(modal, seen = window::isShowing, raise = { if (!toolkit.ui.OffScreen.running) window.toFront() }) }) {
                    // What the window draws over its content blurs it, as the file picker does (toolkit.ui.ProvideFileDialogs).
                    CompositionLocalProvider(toolkit.ui.LocalBugReporter provides reporter) { scope.current() }
                    toolkit.ui.BugReportLayer(reporter)
                }
            }
        }
    }
    DisposableEffect(host) { onDispose { host.close() } }
    return host
}

/**
 * Places [window] where [size] and [position] say as it first shows, shows and hides it as [visible] says, made ahead
 * while it is not yet to be visible ([SceneWindow.ready]), and keeps
 * [state] (a frame's) following it as the person moves, resizes, maximises and minimises it, and it following [state]
 * as the application changes it.
 *
 * The window follows a size, position or placement only when it differs from the one last applied or followed
 * ([Applied]), as Compose's own windows do, never because it differs from where the window is now: while a person drags
 * or resizes a window, the system moves it before AWT reports the move, so a frame can compose a state one move behind
 * the window, and putting the window back there each frame shook it for the whole drag.
 *
 * Nor does the state follow the size a window has while the window manager frames it. On X11 AWT asks for a window's
 * inside by the frame's edges it guesses, and once the window manager says its frame's own, corrects them and asks again
 * for the size it was given; a configure of the first asking that comes after the correction shows the window at the
 * inside it asked with the real edges around it (492x395 for 500x400 under Openbox), and the next shows it put back. A
 * size that is the one last applied with its inside kept and only its edges changed is that, and is not followed.
 */
@Composable
private fun Placed(host: SceneWindow, window: java.awt.Window, size: DpSize, position: WindowPosition, visible: Boolean, state: WindowState?) {
    val applied = remember(window) { Applied() }
    DisposableEffect(window, state) {
        val follow = object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) = record()
            override fun componentMoved(e: ComponentEvent) = record()

            fun record() {
                state ?: return
                val frame = window as? Frame
                if (frame != null && frame.extendedState and Frame.MAXIMIZED_BOTH != 0) return
                val edges = window.insets
                if (applied.reframed(window.width, window.height, edges)) return
                state.size = DpSize(window.width.dp, window.height.dp)
                state.position = WindowPosition(window.x.dp, window.y.dp)
                applied.size = state.size
                applied.position = state.position
                applied.edges = edges
            }
        }
        val placement = java.awt.event.WindowStateListener { event ->
            state ?: return@WindowStateListener
            // Made ahead and not shown yet, no one changed it: Windows has a hidden window's every resize, as its caption
            // coming off, say that it is not maximised.
            if (host.waits) return@WindowStateListener
            state.placement = if (event.newState and Frame.MAXIMIZED_BOTH == Frame.MAXIMIZED_BOTH) WindowPlacement.Maximized else WindowPlacement.Floating
            state.isMinimized = event.newState and Frame.ICONIFIED != 0
            applied.extendedState = extendedState(state.placement == WindowPlacement.Maximized, state.isMinimized)
        }
        window.addComponentListener(follow)
        window.addWindowStateListener(placement)
        onDispose {
            window.removeComponentListener(follow)
            window.removeWindowStateListener(placement)
        }
    }
    // Read here, in composition, so a change to them (the title bar's maximise button, a minimise) composes this again:
    // what a SideEffect reads composes nothing again.
    val maximised = state?.placement == WindowPlacement.Maximized
    val iconified = state?.isMinimized == true
    SideEffect {
        if (size.isSpecified && size != applied.size) {
            window.setSize(size.width.value.roundToInt(), size.height.value.roundToInt())
            applied.size = size
            applied.edges = window.insets
        }
        if (position != applied.position) {
            when (position) {
                is WindowPosition.Absolute -> window.setLocation(position.x.value.roundToInt(), position.y.value.roundToInt())
                is WindowPosition.Aligned -> align(window, position.alignment)
                // The platform places a window only as it first shows.
                else -> if (!window.isShowing) window.isLocationByPlatform = true
            }
            applied.position = position
        }
        val frame = window as? Frame
        host.opensMaximised = maximised
        if (frame != null && state != null) {
            val wanted = extendedState(maximised, iconified)
            if (wanted != applied.extendedState) {
                if (frame.extendedState != wanted) frame.extendedState = wanted
                applied.extendedState = wanted
            }
        }
        // Shown after the frame applying this, as an event of its own: showing a modal dialog runs AWT's events until it
        // closes, which must not be inside a frame.
        if (visible) host.aboutToShow()
        if (if (visible) !window.isShowing else !host.made) EventQueue.invokeLater {
            if (window.isShowing || host.closed) return@invokeLater
            // A window that cannot be made (no OpenGL for its surface) ends the application, saying why.
            try {
                // Its state as it opens, which the system may have dropped while it was hidden (the state's listener above).
                if (visible && host.waits && frame != null && state != null) {
                    val wanted = extendedState(maximised, iconified)
                    if (frame.extendedState != wanted) frame.extendedState = wanted
                }
                if (!visible) host.ready() else if (host.shown) window.isVisible = true else host.show()
                // Made, it has the frame's edges AWT guesses until the window manager frames it.
                applied.edges = window.insets
            } catch (failure: Exception) {
                InterfaceFrames.fail(failure)
            } catch (failure: LinkageError) {
                InterfaceFrames.fail(failure)
            }
        } else if (!visible && window.isShowing) {
            window.isVisible = false
        }
    }
}

/** The size, position and frame state a window last had applied from its state, or reported back to it. On AWT's event thread. */
private class Applied {
    var size: DpSize? = null
    var position: WindowPosition? = null
    var extendedState: Int? = null

    /** The frame's edges around the window as [size] was applied or followed: what AWT asked for its inside by. */
    var edges: java.awt.Insets? = null

    /**
     * Whether a window at [width] x [height] within [now] is the window manager framing it: the inside [size] was
     * applied with, its edges changed, which AWT puts back at [size] (Placed).
     */
    fun reframed(width: Int, height: Int, now: java.awt.Insets): Boolean {
        val size = size ?: return false
        val edges = edges ?: return false
        if (now == edges || !size.isSpecified) return false
        val wide = size.width.value.roundToInt()
        val high = size.height.value.roundToInt()
        return (width != wide || height != high) &&
            width - now.left - now.right == wide - edges.left - edges.right &&
            height - now.top - now.bottom == high - edges.top - edges.bottom
    }
}

private fun extendedState(maximised: Boolean, iconified: Boolean) =
    (if (maximised) Frame.MAXIMIZED_BOTH else 0) or (if (iconified) Frame.ICONIFIED else 0)

/**
 * Places [window] on its screen as [alignment] says, as Compose's windows align theirs; a dialog on the window it opens
 * from, where that shows, moved to be whole on that one's screen.
 */
private fun align(window: java.awt.Window, alignment: Alignment) {
    val owner = window.owner?.takeIf { it.isShowing && (it as? Frame)?.extendedState?.and(Frame.ICONIFIED) != Frame.ICONIFIED }
    if (owner != null) {
        val on = owner.bounds
        val at = alignment.align(IntSize(window.width, window.height), IntSize(on.width, on.height), androidx.compose.ui.unit.LayoutDirection.Ltr)
        window.location = whole(java.awt.Rectangle(on.x + at.x, on.y + at.y, window.width, window.height), free(owner.graphicsConfiguration))
        return
    }
    val screen = (window.graphicsConfiguration ?: java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration).bounds
    val at = alignment.align(IntSize(window.width, window.height), IntSize(screen.width, screen.height), androidx.compose.ui.unit.LayoutDirection.Ltr)
    window.setLocation(screen.x + at.x, screen.y + at.y)
}

/** What a screen has free of its taskbars and menu bars. */
private fun free(screen: java.awt.GraphicsConfiguration): java.awt.Rectangle {
    val edges = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(screen)
    return screen.bounds.apply {
        x += edges.left
        y += edges.top
        width -= edges.left + edges.right
        height -= edges.top + edges.bottom
    }
}

/** The corner nearest to [window]'s that has it whole on [area]; one larger than that has its title bar on it. */
internal fun whole(window: java.awt.Rectangle, area: java.awt.Rectangle) = java.awt.Point(
    window.x.coerceAtMost(area.x + area.width - window.width).coerceAtLeast(area.x),
    window.y.coerceAtMost(area.y + area.height - window.height).coerceAtLeast(area.y),
)

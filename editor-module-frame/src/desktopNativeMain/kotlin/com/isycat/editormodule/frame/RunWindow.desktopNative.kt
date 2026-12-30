package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import toolkit.files.programDirectory
import toolkit.ui.FileWindow
import toolkit.ui.FilesInWindow
import toolkit.ui.LocalFilesInWindow
import toolkit.ui.WindowControls
import toolkit.ui.WindowFileDialogs

/** A program's own window, as [runWindow] gives it to what it draws. */
class OwnWindow internal constructor(
    /** Closes the window, on the main thread whatever thread calls it; [runWindow] then returns. */
    val quit: () -> Unit,
    /** Its controls where its caption came off (Windows, Linux, and macOS by its buttons; [runWindow]'s ownCaption), for a title bar of its own; null where the system keeps its own. */
    val controls: WindowControls?,
    private val contents: WindowContents,
    /** What the window is to become, while this one's content is still on its way ([become]): what it asks of the frame and the title waits for the window to be its own. */
    coming: WindowChange? = null,
) {
    private var coming: WindowChange? by mutableStateOf(coming)

    /**
     * Whether the person sees this content: not while it is composed ahead ([prepare]), when its effects run already. What
     * is for the content they see, as asking for the keyboard, waits for this. A composition that reads it hears of it.
     */
    val seen: Boolean get() = coming == null

    /**
     * What the program does as the system ends it: a log-off, a shutdown or restart, SIGTERM (Linux and macOS; on Linux
     * SIGHUP and Ctrl+C too), the X server going away. Called once, on the main thread, which it holds: the program writes
     * its state and returns, within 5 seconds, asking the person nothing and waiting for nothing that itself needs the main
     * thread. It is this content's, called only while the window shows it. Any thread may set it.
     *
     * Once it returns, or at once where there is none, the run counts as ended well ([toolkit.crash.Crashes.ended]), so the
     * next start tells of no crash; one that throws is reported. Then the window closes, but the system may end the process
     * before [runWindow] returns (Windows), or always does (macOS). On macOS a content without one is asked by its
     * onCloseRequest at a log-off, as at Quit, which stops the log-off.
     */
    @Volatile
    var onSystemEnd: (() -> Unit)? = null

    /**
     * Asked first where the system asks before it ends the program (Windows, macOS; never by a signal): why it is not to end
     * yet, as work that would be lost, or null where it may. A reason holds the log-off or shutdown up, Windows showing it
     * to the person, who may go on all the same, and the content's onCloseRequest is called, to ask them. On the main
     * thread, at once: the system waits. Without one the program may end.
     */
    @Volatile
    var holdsSystemEnd: (() -> String?)? = null

    /**
     * What the program does as an error in its interface ends it, after its crash report is written ([catchCrashes]): keep
     * its unsaved work, as `runBlocking { withTimeoutOrNull(5.seconds) { documents.keepAfterFailure() } }` does
     * ([com.isycat.editormodule.host.HostDocuments.keepAfterFailure]). Called once, on the main thread, with the error. The
     * interface is gone by then: nothing here may wait for it. What it throws is added to the error, and after 10 seconds
     * the process ends all the same. It is this content's, called only while the window shows it. Any thread may set it.
     */
    @Volatile
    var onFailure: ((Throwable) -> Unit)? = null

    private var frameAsked: (() -> Unit)? = null
    private var titleAsked: String? = null

    /** The window is this one's content's now, titled [title] unless that asked for another. */
    internal fun arrived(title: String) {
        coming = null
        NativeDesktop.entitle(titleAsked ?: title)
        frameAsked?.invoke()
    }

    /** Colours the system's frame of the window: [caption] under its edges, with [text] and [border], where it takes colours. */
    fun colourFrame(caption: Color, text: Color, border: Color) {
        val colour = { NativeDesktop.colourFrame(caption, text, border) }
        if (coming != null) frameAsked = colour else colour()
    }

    /** How long ago the process started, in milliseconds, by the system's own record of it. */
    fun millisSinceStart(): Long = NativeDesktop.millisSinceStart()

    /** Titles the window [title], as the system shows it: in its own title bar, on the taskbar, among the windows. */
    fun entitle(title: String) {
        if (coming != null) titleAsked = title else NativeDesktop.entitle(title)
    }

    /**
     * Where the window stands now, to be given back to [become] another time; null where the system does not say. Asked on
     * the main thread, before the window closes. A content not yet seen ([become]) is told where it comes to, never where
     * the one before it stands.
     */
    fun place(): WindowPlace? = coming?.let { NativeDesktop.placeAfter(it) } ?: NativeDesktop.place()

    /**
     * Whether the window is on the screen, as it is from the start. Set false, it leaves the screen and the taskbar and
     * gets no input, as a project browser behind the editor it opened, but stays open: its content keeps its composition
     * and state, its effects go on, and [runWindow] returns only once it closes ([quit]). Set true, it is back where it
     * stood, maximised where it was, in front and with the keyboard. Any thread may set it; a composition that reads it
     * hears of it. One that is to [become] another while it is hidden shows first.
     */
    var visible: Boolean
        get() = contents.visible
        set(value) {
            contents.visible = value
            // What was asked last, as two may ask at once.
            CoroutineScope(NativeDesktop.mainThread).launch { NativeDesktop.show(contents.visible) }
        }

    /**
     * The window's picture as it is now, its child views in it, in device pixels: what a program tests its own interface
     * by. Its dialogs, as the keyboard shortcuts and Preferences, are windows of their own with pictures of their own
     * ([others]). It is whole, whatever covers the window (X11 without a compositing manager: where libXcomposite is there).
     * On Windows it is drawn for this, a frame at once, and read back from that; a child view, as an editor of the JVM's, is
     * Windows' own picture of it, and left out where Windows gives something else than this window. On the main thread, outside a frame, as from an effect after a frame was drawn. It fails where
     * there is no picture of this content: before the window opened, and while another content still shows ([seen]). Of a
     * window off the screen ([visible]) not every system has one.
     */
    fun capture(): org.jetbrains.skia.Bitmap {
        check(seen) { "this content does not show yet: the window has not become it" }
        return NativeDesktop.captureWindow()
    }

    /**
     * The program's open windows but this one, for it to test what they show by ([WindowBeside.capture]): panels' and
     * those of tabs dragged out, then dialogs, each kind the newest last. A window opens a moment after what it is for
     * asks for it, so one just asked for may be missing. On the main thread, outside a frame.
     */
    fun others(): List<WindowBeside> = NativeDialogs.all()

    /**
     * The texts the window shows, its menus' and popups' after its own: for the program to test what it says by. Only what
     * lies in the window and is not scrolled out of sight, though another part of the interface may cover it. On the main
     * thread, outside a frame.
     */
    fun texts(): List<ShownText> = StagedHand.window(null)?.texts().orEmpty()

    /**
     * The interface's semantics as it stands, the main content's owner first and each layer over it after, as the JVM's
     * SceneWindow tells them: what a check finds a piece of the interface by, where [texts] do not say enough.
     */
    val semanticsOwners: List<androidx.compose.ui.semantics.SemanticsOwner> get() = StagedHand.window(null)?.semanticsOwners.orEmpty()

    /**
     * A staged hand on the window, for the program's own checks: pointer, wheel and keys that reach its content alone and
     * never the system's pointer or keyboard. Asking for one has the program driven by it from then on ([StagedInput]);
     * a program that never asks has none.
     */
    fun stagedInput(): StagedInput = StagedInput { StagedHand.window(null) }

    /**
     * Turns this window into another one of the program's, as a project browser into its editor, in less time than a new
     * window takes to open, and with nothing blank between: [content] is composed, laid out and drawn at the size it comes to while
     * the window still shows what it did. Then its [title], caption, place and content change as one, and the old content
     * leaves the composition. The frames wait while [content] composes, as for any content: what takes long to load is
     * loaded before, off the main thread.
     *
     * It goes to [place], where a screen still shows that, maximised where it was; without one its content takes [size],
     * in the middle of the screen it is on where [centred], else around the middle of where it stands. [ownCaption] and
     * [onCloseRequest] are as [runWindow]'s, and the old ones end with the old content. [content] is given an [OwnWindow]
     * of its own, whose [controls] go with its caption. Any thread may call it; of two calls at once, the last one's
     * content stays.
     *
     * Where a system's window manager gives windows their size (X11), the old content stays until it did.
     */
    fun become(
        title: String,
        size: DpSize,
        place: WindowPlace? = null,
        ownCaption: Boolean = false,
        centred: Boolean = false,
        onCloseRequest: ((quit: () -> Unit) -> Unit)? = null,
        content: @Composable (OwnWindow) -> Unit,
    ) = coming(title, size, place, ownCaption, centred, onCloseRequest, content).become()

    /**
     * Composes and lays out what this window is to [become], while it still shows and answers with what it has, so that
     * [NextWindow.become] only has to show it. It is done in the time between the window's frames, and piece by piece: Compose
     * may stop between two composables, not within one, nor within the layout, so a long one of those holds a frame up. Then
     * it is drawn once off screen (Linux, Windows), at the size it comes to: what a first drawing makes, the GPU's programs
     * and the text's glyphs, is there before it shows. That holds one frame up too.
     * Until it is shown nobody sees [content] and it gets neither input nor the keyboard, but its effects run once it is
     * composed ([OwnWindow.seen]). The rest is as [become]'s. Of a window that closes, nothing prepared stays.
     */
    fun prepare(
        title: String,
        size: DpSize,
        place: WindowPlace? = null,
        ownCaption: Boolean = false,
        centred: Boolean = false,
        onCloseRequest: ((quit: () -> Unit) -> Unit)? = null,
        content: @Composable (OwnWindow) -> Unit,
    ): NextWindow = coming(title, size, place, ownCaption, centred, onCloseRequest, content).also { it.prepare() }

    private fun coming(
        title: String,
        size: DpSize,
        place: WindowPlace?,
        ownCaption: Boolean,
        centred: Boolean,
        onCloseRequest: ((quit: () -> Unit) -> Unit)?,
        content: @Composable (OwnWindow) -> Unit,
    ): NextWindow {
        val scale = contents.scale
        val change = WindowChange((size.width.value * scale).toInt(), (size.height.value * scale).toInt(), place, ownCaption, centred)
        val window = OwnWindow(quit, if (ownCaption) NativeDesktop.captionControls() else null, contents, change)
        return NextWindow(title, change, window, contents, WindowContent(onCloseRequest) { Seen(window) { Filed(window, contents.files) { content(window) } } }.also { it.window = window })
    }
}

/** How wide a window opens at [size], or where [place] says, whose units are device pixels but on macOS. */
@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
private fun openingWidth(size: DpSize, place: WindowPlace?, density: Float): Dp = when {
    place == null -> size.width
    place.maximised -> Dp.Infinity
    Platform.osFamily == OsFamily.MACOSX -> place.width.dp
    else -> (place.width / density).dp
}

/** What a program's window is to become, composed before it does ([OwnWindow.prepare]). Any thread may call it. */
class NextWindow internal constructor(
    private val title: String,
    private val change: WindowChange,
    private val window: OwnWindow,
    private val contents: WindowContents,
    private val content: WindowContent,
) {
    private val main = CoroutineScope(NativeDesktop.mainThread)

    /** Asked to be shown, or let go of: on the main thread. */
    private var over = false

    internal fun prepare() {
        main.launch { if (!over) contents.ahead(content, NativeDesktop.contentSize(change)) }
    }

    /** Shows it, as [OwnWindow.become] does, with what is composed of it already; does nothing the second time, or once let go of. */
    fun become() = become(null)

    /**
     * As [become], and [onSteps] is told once, on the main thread, when each of its steps was done, after the frame that
     * shows this content alone: for a program that logs how long its window takes. Not where it does nothing, nor where
     * another content took the window meanwhile.
     */
    fun become(onSteps: (List<WindowStep>) -> Unit) = become(WindowSteps(onSteps))

    private fun become(steps: WindowSteps?) {
        main.launch {
            if (over) return@launch
            over = true
            steps?.done("taken up")
            // On the screen first: a system may have a hidden window draw nothing, and this waits for a frame.
            if (!contents.visible) {
                contents.visible = true
                NativeDesktop.show(true)
            }
            // Drawn ahead, the window changes now, before a frame under the old content comes between. Otherwise after that
            // frame has ended, as the change draws one itself (Windows).
            if (contents.prepare(content, NativeDesktop.contentSize(change), steps) { main.launch { change(steps) } }) change(steps)
        }
    }

    private suspend fun change(steps: WindowSteps?) {
        if (!contents.awaits(content)) return
        steps?.done("ready to change")
        contents.changing()
        NativeDesktop.change(change) { steps?.done(it) }
        if (!contents.awaits(content)) return
        steps?.done("window changed")
        window.arrived(title)
        // Another window of the program's opens, in this one's place.
        toolkit.ui.InterfaceLook.opens((NativeDesktop.contentSize(change).width / contents.scale).dp)
        contents.arrived { main.launch { steps?.run { done("alone"); report() } } }
    }

    /** Lets go of it, where it will not be shown; one asked to be shown already stays. */
    fun dispose() {
        main.launch {
            if (over) return@launch
            over = true
            contents.drop(content)
        }
    }
}

/**
 * Runs a program's own window natively, not the standard frame ([runEditor]): one window titled [title] at [size],
 * wearing [icon], drawing [content] alone, as a project browser that opens before its program's editor, which the same
 * window may then become ([OwnWindow.become]). It is hidden
 * until its first frame is on it, as every window of the host's (docs/window-start.md). It runs the system's event loop
 * on the main thread and returns once the window closes, through [OwnWindow.quit] or the person closing it, which calls
 * [onCloseRequest] first where it is given (that decides whether to quit). [content] and every content the window becomes
 * ask for files in the window itself (`LocalFileDialogs`, a toolkit.ui.FilePicker), as a JVM window does, with the places
 * and icons [files] gives; its places are asked for as the picker opens, so one serves the browser and the editor of
 * whichever project is open. What a content opens through
 * [LocalFrameWindows] is a window of its own over this one, wearing [icon]; an [EditorWindow] drawn in it is given
 * those as its `windows`, and opens its panels out of their docks and the tabs dragged off its bar in windows of their
 * own, once the content it is in is seen ([OwnWindow.seen]) and for as long as this one is on the screen. The interface's
 * fonts are read from beside the program, as [runEditor] reads them ([readFonts]).
 */
fun runWindow(
    title: String,
    size: DpSize,
    icon: Painter?,
    onCloseRequest: ((quit: () -> Unit) -> Unit)? = null,
    /** Whether it draws its own title bar where the system lets it ([OwnWindow.controls]); the system's stays where not. */
    ownCaption: Boolean = false,
    /** Whether it opens in the middle of the main screen, where the system lets a program place its window ([NativeDesktop.window]). */
    centred: Boolean = false,
    /**
     * Where it opens, as [OwnWindow.place] told it another time, where a screen still shows that: maximised where it was,
     * [size] and [centred] then not used, as in [OwnWindow.become]. A window manager may place it its own way (X11).
     */
    place: WindowPlace? = null,
    /** The program's places and file icons in the file picker its contents draw; the system's places alone where null. */
    files: FilesInWindow? = null,
    /**
     * Runs once on the main thread after the system's window is made, before [content] is first composed and before the
     * window is seen: where a program waits for what it reads on another thread meanwhile, so that its first frame has it.
     * The state it and that thread set by then is what [content] reads.
     */
    beforeContent: (() -> Unit)? = null,
    /**
     * Work of the program's own that the window's first OpenGL frame waits for, on Windows: what has to reach the graphics
     * driver before the window's first OpenGL programs do. The window opens as early as without it, the CPU drawing its
     * frames until the work has ended, however it ended: done, failed or cancelled. It is waited for 10 seconds at most.
     * Content shown from the graphics card (`SharedView`) shows once OpenGL draws. Linux and macOS don't wait for it.
     */
    openGlAfter: Job? = null,
    content: @Composable (OwnWindow) -> Unit,
) {
    // This run claimed from its launcher at once, so a program it starts in turn never takes its splash.
    toolkit.shell.LauncherSplash.launched
    // Every process it starts ends with it, however it ends (toolkit.shell.OwnProcesses).
    toolkit.shell.OwnProcesses.contain()
    readFonts()
    var quitting: () -> Unit = {}
    var window: OwnWindow? = null
    lateinit var contents: WindowContents
    val windows = NativeWindows(icon)
    NativeDialogs.begin()
    contents = WindowContents(WindowContent(onCloseRequest) { val own = checkNotNull(window); Seen(own) { Filed(own, files) { content(own) } } }, files)
    InterfaceFailure.during({ contents.shown.window?.onFailure }) {
        NativeDesktop.window(title, size, icon, onCloseRequest = { RunEnd.asked(RunEnd.WINDOW); contents.shown.onCloseRequest?.invoke(quitting) ?: quitting() }, ownCaption = ownCaption, centred = centred, place = place, made = { beforeContent?.let { Snapshot.global(it) } }, systemEnd = SystemEnd({ contents.shown.window?.onSystemEnd }, { contents.shown.window?.holdsSystemEnd?.invoke() }), openGlAfter = openGlAfter) { quit ->
            quitting = quit
            WatchAnswers()
            val density = androidx.compose.ui.platform.LocalDensity.current.density
            remember { toolkit.ui.InterfaceLook.opens(openingWidth(size, place, density)) }
            // One for as long as it shows its content, which may become the next from an effect of its own.
            window = remember { OwnWindow({ RunEnd.asked(RunEnd.PROGRAM); quit() }, NativeDesktop.controls, contents).also { contents.shown.window = it } }
            CompositionLocalProvider(toolkit.ui.LocalPopupPlaces provides remember { toolkit.ui.PopupPlaces() }) {
                WithDialogWindows(windows) { contents.Show() }
            }
        }
    }
}

/** [content] of [window], whose windows beside it open only while the person sees it. */
@Composable
private fun Seen(window: OwnWindow, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalContentSeen provides remember(window) { { window.seen && window.visible } }, content = content)

/** [content] of [window] with its file dialogs: a picker of its own with what the program gave ([files]), as the JVM's AppWindow. */
@Composable
internal fun Filed(window: OwnWindow, files: FilesInWindow?, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalFilesInWindow provides remember(files) { files ?: FilesInWindow() }) {
        WindowFileDialogs(null, remember(window) { FileWindow(seen = { window.seen && window.visible }, raise = NativeDesktop::raiseWindow) }, content)
    }

/** 0.26.4's [runWindow], kept in the binary for programs built against it. */
@Deprecated("Kept for programs built against 0.26.4", level = DeprecationLevel.HIDDEN)
fun runWindow(
    title: String,
    size: DpSize,
    icon: Painter?,
    onCloseRequest: ((quit: () -> Unit) -> Unit)? = null,
    ownCaption: Boolean = false,
    content: @Composable (OwnWindow) -> Unit,
) = runWindow(title, size, icon, onCloseRequest, ownCaption, centred = false, place = null, files = null, beforeContent = null, openGlAfter = null, content)

/** 0.38.0's [runWindow], kept in the binary for programs built against it. */
@Deprecated("Kept for programs built against 0.38.0", level = DeprecationLevel.HIDDEN)
fun runWindow(
    title: String,
    size: DpSize,
    icon: Painter?,
    onCloseRequest: ((quit: () -> Unit) -> Unit)? = null,
    ownCaption: Boolean = false,
    centred: Boolean = false,
    content: @Composable (OwnWindow) -> Unit,
) = runWindow(title, size, icon, onCloseRequest, ownCaption, centred, place = null, files = null, beforeContent = null, openGlAfter = null, content)

/** 0.45.0's [runWindow], kept in the binary for programs built against it. */
@Deprecated("Kept for programs built against 0.45.0", level = DeprecationLevel.HIDDEN)
fun runWindow(
    title: String,
    size: DpSize,
    icon: Painter?,
    onCloseRequest: ((quit: () -> Unit) -> Unit)? = null,
    ownCaption: Boolean = false,
    centred: Boolean = false,
    place: WindowPlace? = null,
    files: FilesInWindow? = null,
    beforeContent: (() -> Unit)? = null,
    content: @Composable (OwnWindow) -> Unit,
) = runWindow(title, size, icon, onCloseRequest, ownCaption, centred, place, files, beforeContent, openGlAfter = null, content)

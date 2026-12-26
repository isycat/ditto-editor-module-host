package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import com.isycat.editormodule.extension.EditorDocument
import toolkit.files.Preferences
import toolkit.text.loc
import androidx.compose.foundation.layout.fillMaxSize
import toolkit.ui.CustomTitleBar
import toolkit.ui.EditorTheme
import toolkit.ui.LocalInterfaceSize
import toolkit.ui.OffScreen
import toolkit.ui.SwingPainting
import toolkit.ui.TabWindow
import toolkit.ui.Theme
import toolkit.ui.TitleBar
import toolkit.ui.host.AppWindow
import toolkit.ui.host.AppWindowScope
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.WindowBounds
import com.isycat.editormodule.host.hostKey
import com.isycat.editormodule.host.hostKeys
import com.isycat.editormodule.host.swallowsChordSpace
import toolkit.ui.AwtWindowControls
import com.isycat.editormodule.host.hostTitle

/**
 * The window of a program on the host where it was left ([preferences]' [WINDOW]), following it as the person moves,
 * resizes and maximises it: maximised the first time; a screen's size off the screen ([OffScreen]), as a check runs
 * it, where nothing is kept.
 */
@Composable
fun rememberHostWindowState(preferences: Preferences?): WindowState {
    val offScreen = OffScreen.running
    val kept = remember { if (offScreen) null else preferences?.read(WINDOW)?.let(WindowBounds::read)?.onScreen(screens()) }
    val state = remember {
        if (offScreen) WindowState(placement = WindowPlacement.Floating, position = WindowPosition(OffScreen.spot.dp, OffScreen.spot.dp), size = SIZE)
        else if (kept == null) WindowState(placement = WindowPlacement.Maximized, size = SIZE)
        else WindowState(
            placement = if (kept.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
            position = WindowPosition(kept.x.dp, kept.y.dp),
            size = DpSize(kept.width.dp, kept.height.dp),
        )
    }
    if (!offScreen && preferences != null) LaunchedEffect(state) {
        var floating = kept
        snapshotFlow { Triple(state.placement, state.position, state.size) to state.isMinimized }.collect { (shape, minimized) ->
            val (placement, position, size) = shape
            if (placement == WindowPlacement.Floating && !minimized && position is WindowPosition.Absolute && size.isSpecified) {
                floating = WindowBounds(false, position.x.value.toInt(), position.y.value.toInt(), size.width.value.toInt(), size.height.value.toInt())
            }
            floating?.let { preferences.write(WINDOW, it.copy(maximized = placement == WindowPlacement.Maximized).write()) }
        }
    }
    return state
}

/**
 * A program's windows on the host: its main one, placed as [windowState] says, and one for each tab dragged out of it,
 * each closing back into it, all in the program's taskbar group and wearing [icon]. Each holds its tab bar, which takes
 * the caption's place where the system lets it, the document in front ([HostScreen]), quick search, and the save prompt
 * while they are about it. Every key pressed in a window reaches the program ([hostKey]), which acts on the window in
 * use ([HostDocuments.active]); Preferences and the shortcuts window open over the main one. [around] wraps what each
 * window holds, as a host with more to give its documents provides it; [main] is composed in the main window, before
 * what it holds, which is laid out once the window stands where it opens ([LocalWindowLaidOut]). [fileTypes], where the
 * program makes one, is the offer to open its files when they are double-clicked, which the main window shows in a bar.
 *
 * A program that shows something else first (a project browser) makes its windows ahead with [visible] false: the main
 * window's content is composed, laid out at the size the window opens at, maximised too, and drawn, while the system
 * has no window to show, nor an entry on the taskbar. Once [visible], the same content shows ([LocalWindowLaidOut] is
 * false until then). [onSeen] runs once, when the main window's first frame is on the screen.
 * Nothing it holds is composed again for that, unless the program has it so: [around] runs again where it is a lambda
 * written in a composition that captures something, though the same object is passed, and all it holds with it where it
 * provides another value of a `staticCompositionLocalOf`; of a `compositionLocalOf`, only what reads it.
 */
@Composable
fun HostWindows(
    state: HostDocuments,
    program: EditorProgram,
    windowState: WindowState,
    icon: Painter?,
    fileTypes: toolkit.appshell.FileTypesOffer? = null,
    around: @Composable (content: @Composable () -> Unit) -> Unit = { it() },
    visible: Boolean = true,
    onSeen: () -> Unit = {},
    main: @Composable AppWindowScope.() -> Unit = {},
) {
    var searching by remember { mutableStateOf(false) }
    val search = rememberHostSearch(state, program) { searching = true }
    val windows = remember(icon) { AwtWindows(icon) }
    remember(program, state) {
        if (toolkit.bugs.BugFiling.source == null) {
            toolkit.bugs.BugFiling.source = toolkit.bugs.BugSource(
                app = program.id,
                version = "desktop",
                name = program.name,
                reportsTo = program.reportsTo,
                project = { ReportedDocuments.shown?.front?.file?.text },
            )
        }
    }
    ReportsTellOf(state, visible)
    // Each window's keys, routed with its own text field's.
    val mainKeys = remember(state) { InputRouter(state, toolkit.ui.TextFocus(), search) }
    CompositionLocalProvider(LocalInterfaceSize provides state.settings.interfaceSize.toFloat(), *programColors(program)) {
        AppWindow(
            onCloseRequest = state::quit,
            ownTitleBar = true,
            state = windowState,
            title = hostTitle(program, state),
            icon = icon,
            // Off the screen, it never takes the keyboard from what the person is using.
            focusable = !OffScreen.running,
            onKeyEvent = hostKeys(mainKeys),
            ownsKey = mainKeys::binds,
            visible = visible,
            onSeen = onSeen,
        ) {
            // Made ahead, it is laid out at the size it opens at while nothing shows it.
            val ahead = remember { !visible }
            var asked by remember { mutableStateOf(visible) }
            if (visible) asked = true
            // Laid out once the window stands where it opens: never first at its size before it is maximised.
            // Until then the window draws nothing and stays hidden: its first frame on the screen holds what it shows.
            val scene = toolkit.ui.host.LocalSceneWindow.current
            val placed = rememberAtOpeningPlace(window, windowState) { scene?.givenItsSize != false }
            androidx.compose.runtime.SideEffect { scene?.awaitsContent = asked && !placed }
            CompositionLocalProvider(LocalWindowLaidOut provides (asked && placed), LocalFrameWindows provides windows) { main() }
            HostFrame(state, program, null, mainKeys, windowState, windows, search, searching, around, fileTypes, laidOut = placed || ahead) { searching = false }
        }
        // The modules' panels dragged out of the main window, each in a window of its own.
        for (panel in state.docks.detached.toList()) androidx.compose.runtime.key(panel) {
            // Its keys as every window's: the program's commands act from it, quick search opening in the window in use.
            val panelKeys = rememberPanelKeys(state, panel, search)
            DetachedPanel(
                panel, state.docks, panel.title.loc, icon ?: remember(panel, program) { com.isycat.editormodule.app.appIconPainter(panel.icon, program.accent) }, panelKeys,
                turnedTo = rememberPanelTurns(state, panel),
            ) {
                // What the program provides its windows' content, its panels' too.
                CompositionLocalProvider(toolkit.ui.LocalCommandFailures provides state.log.failures) {
                    val window = toolkit.ui.host.LocalSceneWindow.current?.window
                    PanelKeyboard(state, panel, raise = { if (!OffScreen.running) window?.toFront() }) {
                        around { panel.panel.Content(state.panelPlace, androidx.compose.ui.Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        for (torn in state.windows.windows.toList()) androidx.compose.runtime.key(torn) {
            val tornState = androidx.compose.ui.window.rememberWindowState(
                position = OffScreen.position(torn.at?.let { WindowPosition((it.x - TORN_GRIP_X).dp, (it.y - TORN_GRIP_Y).dp) } ?: WindowPosition.PlatformDefault),
                size = DpSize(TORN_WIDTH.dp, TORN_HEIGHT.dp),
            )
            val tornKeys = remember(state, torn) { InputRouter(state, toolkit.ui.TextFocus(), search) }
            AppWindow(
                onCloseRequest = { state.closeWindow(torn) },
                ownTitleBar = true,
                state = tornState,
                title = hostTitle(program, state),
                icon = icon,
                // Off the screen, it never takes the keyboard from what the person is using.
                focusable = !OffScreen.running,
                onKeyEvent = hostKeys(tornKeys),
                ownsKey = tornKeys::binds,
            ) {
                HostFrame(state, program, torn, tornKeys, tornState, windows, search, searching, around, null, laidOut = true) { searching = false }
            }
        }
    }
}

/**
 * Every key pressed in the window reaches the program through [keys], whatever has the keyboard: a view of a document's
 * own, or nothing at all, as after a press on such a view, which takes none.
 */
@Composable
internal fun AppWindowScope.KeysReach(keys: InputRouter) {
    DisposableEffect(window, keys) {
        val window = window
        val grabs = GrabsWhileHeld(keys)
        val dispatcher = java.awt.KeyEventDispatcher { key ->
            if (javax.swing.SwingUtilities.getWindowAncestor(key.component) !== window && key.component !== window) return@KeyEventDispatcher false
            // Pressed while F12's card shows, it is the card's; one let go may be one the program had held.
            if (key.id != java.awt.event.KeyEvent.KEY_RELEASED && toolkit.ui.host.SceneWindow.of(window)?.keysTaken?.invoke() == true) return@KeyEventDispatcher false
            // The key goes to what has the keyboard: the interface's surface, which the scene then hands it to, or else
            // the window itself or a view of a document's own.
            hostKey(keys, key, interfaceHasKeys = toolkit.ui.host.SceneWindow.drawsInterface(key.component)).also { grabs.follow() }
        }
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(dispatcher)
        // A press or a turn of the wheel anywhere in the program, a view of a document's own or a menu's window too.
        val presses = java.awt.event.AWTEventListener { event ->
            if (event.id == java.awt.event.MouseEvent.MOUSE_PRESSED || event.id == java.awt.event.MouseEvent.MOUSE_WHEEL) keys.interrupted()
        }
        java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(presses, java.awt.AWTEvent.MOUSE_EVENT_MASK or java.awt.AWTEvent.MOUSE_WHEEL_EVENT_MASK)
        onDispose {
            java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(dispatcher)
            java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(presses)
            grabs.end()
        }
    }
}

/** Cancels the modifier key held in the window of [keys] as a window manager takes the keyboard, which AWT tells nothing of. */
private class GrabsWhileHeld(private val keys: InputRouter) {
    private var watch: AutoCloseable? = null

    /** After each key: watches from the press that began a hold to the key that ended it. */
    fun follow() {
        if (!keys.holding) return end()
        if (watch != null) return
        // One that the mouse ended meanwhile is no longer this watch's to end.
        var mine: AutoCloseable? = null
        mine = toolkit.ui.host.KeyboardGrabs.watch { java.awt.EventQueue.invokeLater { if (watch === mine) { end(); keys.keyboardLeft() } } }
        watch = mine
    }

    fun end() {
        watch?.close()
        watch = null
    }
}

/** What one of a program's windows holds, the main one's ([torn] null) or one tabs were dragged out to ([HostWindows]). */
@Composable
private fun AppWindowScope.HostFrame(
    state: HostDocuments,
    program: EditorProgram,
    torn: TabWindow<EditorDocument>?,
    keys: InputRouter,
    windowState: WindowState,
    windows: FrameWindows,
    search: () -> Unit,
    searching: Boolean,
    around: @Composable (content: @Composable () -> Unit) -> Unit,
    fileTypes: toolkit.appshell.FileTypesOffer?,
    laidOut: Boolean,
    onSearched: () -> Unit,
) {
    // Dark behind all it holds from its first paint, whatever Compose made it with.
    remember(window) {
        for (behind in listOf(window, window.rootPane, window.layeredPane, window.contentPane)) behind.background = SwingPainting.BEHIND
    }
    KeysReach(keys)
    // Turned to, it is the window in use, whose document in front the program's commands act on.
    DisposableEffect(window) {
        val window = window
        val turned = object : java.awt.event.WindowAdapter() {
            override fun windowActivated(event: java.awt.event.WindowEvent) {
                state.active = torn
            }
        }
        window.addWindowListener(turned)
        onDispose { window.removeWindowListener(turned) }
    }
    val raised = torn?.raised ?: state.windows.mainRaised
    LaunchedEffect(raised) { if (raised > 0) window.toFront() }
    // Whether the window's caption came off, its tab bar then its title bar.
    var ownTitleBar by remember { mutableStateOf(false) }
    DisposableEffect(window) {
        val window = window
        val opened = object : java.awt.event.WindowAdapter() {
            override fun windowOpened(event: java.awt.event.WindowEvent) {
                ownTitleBar = CustomTitleBar.install(window)
            }
        }
        if (window.isDisplayable) ownTitleBar = CustomTitleBar.install(window) else window.addWindowListener(opened)
        onDispose {
            window.removeWindowListener(opened)
            CustomTitleBar.remove(window)
        }
    }
    // Its keys from the start; what it holds, composed and drawn, once it is [laidOut]: the main window draws nothing before.
    if (laidOut) {
        val canvas = toolkit.ui.host.LocalSceneWindow.current?.canvas
        val parent = remember(canvas) {
            { if (canvas != null && canvas.isDisplayable) com.sun.jna.Native.getComponentID(canvas) else 0L }
        }
        CompositionLocalProvider(LocalEditorParent provides parent, toolkit.ui.LocalPopupPlaces provides remember { toolkit.ui.PopupPlaces() }, toolkit.ui.LocalCommandFailures provides state.log.failures, toolkit.ui.LocalTextFocus provides keys.text) {
        around {
            EditorTheme {
                TitleBar(Theme.colors.header)
                val controls = if (ownTitleBar) remember(window, windowState) { AwtWindowControls(window, windowState) } else null
                val keymap = state.settings.keymap
                EditorWindow(
                    state, program, windows, keys, composeKeys = false, search, searching, onSearched, torn, controls,
                    // The space Alt+Space types after a chord the keymap runs is the chord's.
                    onPreviewKey = { swallowsChordSpace(keymap, it) },
                    fileTypes = fileTypes,
                )
                // What an earlier run crashed of, where the program catches its crashes ([catchCrashes]) and has not shown it itself.
                if (torn == null) toolkit.ui.LastCrashNotice(program.name)
            }
        }
        }
    }
}

/** The preference keeping where a program's window was. */
private const val WINDOW = "window"

/**
 * The desktop's dialogs: each a window of its own over the program's, which stays over it, wearing [icon]; off the
 * screen it never takes the keyboard from what the person is using.
 */
private class AwtWindows(private val icon: Painter?) : FrameWindows {
    override val tearsOff: Boolean get() = true

    @Composable
    override fun Dialog(
        title: String,
        size: DpSize,
        titleColor: androidx.compose.ui.graphics.Color,
        resizable: Boolean,
        onClose: () -> Unit,
        onPreviewKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean,
        content: @Composable (androidx.compose.ui.Modifier) -> Unit,
    ) {
        toolkit.ui.host.AppDialog(
            onCloseRequest = onClose, title = title,
            state = androidx.compose.ui.window.rememberDialogState(position = OffScreen.dialogPosition, size = toolkit.ui.scaled(size)),
            icon = icon, resizable = resizable, focusable = !OffScreen.running, onPreviewKeyEvent = onPreviewKey,
        ) {
            EditorTheme {
                TitleBar(titleColor)
                content(androidx.compose.ui.Modifier.fillMaxSize())
            }
        }
    }
}

/** The size a program's window opens at the first time, and off the screen. */
private val SIZE = DpSize(1500.dp, 920.dp)

/** The screens' bounds, in window units, the first being the main one. */
private fun screens(): List<java.awt.Rectangle> {
    val environment = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
    val main = environment.defaultScreenDevice
    return (listOf(main) + environment.screenDevices.filter { it != main }).map { it.defaultConfiguration.bounds }
}

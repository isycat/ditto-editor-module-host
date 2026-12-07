package editormodule.chrome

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
import editormodule.extension.EditorDocument
import toolkit.files.Preferences
import toolkit.text.SourceText
import toolkit.text.tr
import androidx.compose.foundation.layout.fillMaxSize
import toolkit.ui.CustomTitleBar
import toolkit.ui.EditorTheme
import toolkit.ui.LocalInterfaceSize
import toolkit.ui.NativeDialogs
import toolkit.ui.OffScreen
import toolkit.ui.SwingPainting
import toolkit.ui.TabWindow
import toolkit.ui.Theme
import toolkit.ui.TitleBar
import toolkit.ui.host.AppWindow
import toolkit.ui.host.AppWindowScope
import java.nio.file.Path
import editormodule.host.EditorProgram
import editormodule.host.HostDialogs
import editormodule.host.HostDocuments
import editormodule.host.WindowBounds
import editormodule.host.hostKey
import editormodule.host.hostKeys
import editormodule.host.hostSearchables
import editormodule.host.hostTitle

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
 * while they are about it. Every key pressed in a window reaches the program ([hostKey]), which acts on the window in use
 * ([HostDocuments.active]); Preferences and the shortcuts window open over the main one. [around] wraps what each
 * window holds, as a host with more to give its documents provides it; [main] is composed in the main window, before
 * what it holds.
 */
@Composable
fun HostWindows(
    state: HostDocuments,
    program: EditorProgram,
    windowState: WindowState,
    icon: Painter?,
    around: @Composable (content: @Composable () -> Unit) -> Unit = { it() },
    main: @Composable AppWindowScope.() -> Unit = {},
) {
    var searching by remember { mutableStateOf(false) }
    val search = {
        state.lookForFiles()
        searching = true
    }
    CompositionLocalProvider(LocalInterfaceSize provides state.settings.interfaceSize.toFloat()) {
        AppWindow(
            onCloseRequest = state::quit,
            ownTitleBar = true,
            state = windowState,
            title = hostTitle(program, state.workspace),
            icon = icon,
            // Off the screen, it never takes the keyboard from what the person is using.
            focusable = !OffScreen.running,
            onKeyEvent = hostKeys(state, search),
        ) {
            main()
            HostFrame(state, program, null, windowState, search, searching, around) { searching = false }
            if (state.preferencesOpen) {
                toolkit.appshell.PreferencesWindow(hostPreferencesPages(state, program), icon = icon, focusable = !OffScreen.running) { state.preferencesOpen = false }
            }
            if (state.shortcutsOpen) {
                ShortcutsWindow(state.settings.keymap, shortcutGroups(HOST_SHORTCUTS, state.extensions.shortcuts), focusable = !OffScreen.running) { state.shortcutsOpen = false }
            }
        }
        // The modules' panels dragged out of the main window, each in a window of its own.
        for (panel in state.docks.detached.toList()) androidx.compose.runtime.key(panel) {
            DetachedPanel(panel, state.docks, tr(panel.title), icon ?: androidx.compose.ui.graphics.vector.rememberVectorPainter(panel.icon)) {
                CompositionLocalProvider(toolkit.ui.LocalCommandFailures provides state.log.failures) {
                    panel.panel.Content(state.panelPlace, androidx.compose.ui.Modifier.fillMaxSize())
                }
            }
        }
        for (torn in state.windows.windows.toList()) androidx.compose.runtime.key(torn) {
            val tornState = androidx.compose.ui.window.rememberWindowState(
                position = OffScreen.position(torn.at?.let { WindowPosition((it.x - TORN_GRIP_X).dp, (it.y - TORN_GRIP_Y).dp) } ?: WindowPosition.PlatformDefault),
                size = DpSize(TORN_WIDTH.dp, TORN_HEIGHT.dp),
            )
            AppWindow(
                onCloseRequest = { state.closeWindow(torn) },
                ownTitleBar = true,
                state = tornState,
                title = hostTitle(program, state.workspace),
                icon = icon,
                // Off the screen, it never takes the keyboard from what the person is using.
                focusable = !OffScreen.running,
                onKeyEvent = hostKeys(state, search),
            ) {
                HostFrame(state, program, torn, tornState, search, searching, around) { searching = false }
            }
        }
    }
}

/** What one of a program's windows holds, the main one's ([torn] null) or one tabs were dragged out to ([HostWindows]). */
@Composable
private fun AppWindowScope.HostFrame(
    state: HostDocuments,
    program: EditorProgram,
    torn: TabWindow<EditorDocument>?,
    windowState: WindowState,
    search: () -> Unit,
    searching: Boolean,
    around: @Composable (content: @Composable () -> Unit) -> Unit,
    onSearched: () -> Unit,
) {
    // Dark behind all it holds from its first paint, whatever Compose made it with.
    remember(window) {
        for (behind in listOf(window, window.rootPane, window.layeredPane, window.contentPane)) behind.background = SwingPainting.BEHIND
    }
    // Every key pressed in the window reaches the program, whatever has the keyboard: a view of a document's own, or
    // nothing at all, as after a press on such a view, which takes none.
    DisposableEffect(window) {
        val window = window
        val dispatcher = java.awt.KeyEventDispatcher { key ->
            val focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
            if (javax.swing.SwingUtilities.getWindowAncestor(key.component) !== window && key.component !== window) return@KeyEventDispatcher false
            hostKey(state, key, interfaceHasKeys = focus != null && interfaceOwns(focus), search)
        }
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(dispatcher)
        onDispose { java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(dispatcher) }
    }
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
    CompositionLocalProvider(toolkit.ui.LocalCommandFailures provides state.log.failures) {
        around {
            EditorTheme {
                TitleBar(Theme.colors.header)
                HostScreen(state, program, window.takeIf { ownTitleBar }, windowState, search, searching, torn)
                if (searching && state.active === torn) {
                    toolkit.ui.QuickSearchLayer({ hostSearchables(state, program, search) }, state.log.failures,
                        scale = window.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0, finds = tr(FINDS), onDismiss = onSearched)
                }
                toolkit.appshell.SavePrompt(state.open, torn)
            }
        }
    }
}

/** Whether [component] is the interface's, Compose's drawing layer or within it, rather than a view of a document's own. */
private fun interfaceOwns(component: java.awt.Component): Boolean =
    generateSequence(component) { it.parent }.any { it is org.jetbrains.skiko.SkiaLayer }

/** The system's own file dialogs, as a program on the host asks where to open and save. */
object SystemDialogs : HostDialogs {
    override suspend fun openFile(title: String, folder: Path?, patterns: List<String>, description: String) = NativeDialogs.openFile(title, folder, patterns, description)

    override suspend fun saveFile(title: String, suggested: Path, patterns: List<String>, description: String) = NativeDialogs.saveFile(title, suggested, patterns, description)

    override suspend fun chooseFolder(title: String, folder: Path?) = NativeDialogs.chooseFolder(title, folder)
}

/** The preference keeping where a program's window was. */
private const val WINDOW = "window"

/** What quick search finds besides commands ([hostSearchables]). */
private const val FINDS: SourceText = "files opened lately"

/** The size a program's window opens at the first time, and off the screen. */
private val SIZE = DpSize(1500.dp, 920.dp)

/** Where on a window dragged out its tab's pointer lies from its corner, and how large it opens. */
private const val TORN_GRIP_X = 140
private const val TORN_GRIP_Y = 20
private const val TORN_WIDTH = 1200
private const val TORN_HEIGHT = 800

/** The screens' bounds, in window units, the first being the main one. */
private fun screens(): List<java.awt.Rectangle> {
    val environment = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
    val main = environment.defaultScreenDevice
    return (listOf(main) + environment.screenDevices.filter { it != main }).map { it.defaultConfiguration.bounds }
}

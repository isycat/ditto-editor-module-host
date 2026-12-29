package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.app.appIconPainter
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.FloatingPlace
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.hostTitle
import com.isycat.editormodule.host.routesKeys
import toolkit.bugs.BugFiling
import toolkit.text.loc
import toolkit.ui.EditorTheme
import toolkit.ui.LocalBugReporter
import toolkit.ui.LocalCommandFailures
import toolkit.ui.LocalLayerKeys
import toolkit.ui.LocalLayerPresses
import toolkit.ui.LocalTextFocus
import toolkit.ui.TabWindow
import toolkit.ui.TextFocus
import toolkit.ui.Theme
import toolkit.ui.WindowControls
import toolkit.ui.scaled
import kotlin.math.roundToInt

/** How a window beside the main one looks as it opens: [size] is the whole window's, its frame included, as AWT sizes a window. */
internal class BesideLook(
    val title: String,
    val size: DpSize,
    val icon: Painter?,
    /** Where it stood another time, where a screen still shows that; [size] then not used. */
    val place: WindowPlace?,
    /** Where the pointer let go of the tab it opens for, on the screen in the system's units; before [place] says it, but for the size. */
    val at: IntOffset?,
    /** Where that is on the window, from its corner, in dp: the pointer has hold of its title bar. */
    val grip: IntOffset,
    /** Whether it draws its own title bar where the system lets it, as the main window does. */
    val ownCaption: Boolean,
    val caption: Color,
    val text: Color,
    val border: Color,
) {
    /**
     * Where it opens, its frame included, on a system of [scale] of its units per dp, with [screens] as far as windows may
     * stand on them; null where the system is to place it, at [sized]. Let go by its tab, it is whole on [onto], what the
     * screen under the pointer has free, however near its edge that was.
     */
    fun bounds(scale: Float, screens: List<Bounds>, onto: (IntOffset) -> Bounds?): Bounds? {
        val size = sized(scale)
        if (at != null) {
            val there = Bounds(at.x - (grip.x * scale).roundToInt(), at.y - (grip.y * scale).roundToInt(), size.width, size.height)
            return onto(at)?.let { there.resized(size.width, size.height, it) } ?: there
        }
        val stood = place?.let { Bounds(it.x, it.y, it.width, it.height) } ?: return null
        return stood.takeIf { screens.any(stood::reachableOn) }
    }

    /** As large as it stood, or as it is the first time. */
    fun sized(scale: Float): androidx.compose.ui.unit.IntSize = place?.let { androidx.compose.ui.unit.IntSize(it.width, it.height) }
        ?: androidx.compose.ui.unit.IntSize((size.width.value * scale).roundToInt(), (size.height.value * scale).roundToInt())

    /** Let go somewhere by its tab, it opens there, whatever it was when it closed. */
    val maximised: Boolean get() = at == null && place?.maximised == true
}

/** A window of the program's beside its main one, as large and as free as that: a panel's or one of tabs. */
internal class OpenBeside(val look: BesideLook, val shows: Any) : OpenWindow(look.title) {
    var turnedTo: (Boolean) -> Unit by mutableStateOf({})
    var content: @Composable (WindowControls?) -> Unit by mutableStateOf({})

    /** What its window holds, whose caption came off where it has [controls]. */
    @Composable
    fun Show(controls: WindowControls?) = Holds {
        val inUse = LocalWindowUse.current.inUse
        DisposableEffect(inUse) {
            if (inUse) {
                NativeDialogs.turnedTo(this@OpenBeside)
                turnedTo(true)
            }
            onDispose { if (inUse) turnedTo(false) }
        }
        content(controls)
    }
}

/**
 * Whether the person sees the content this is in, as a composition hears it: windows beside it open only then. Not while
 * it is composed ahead of its being shown ([OwnWindow.prepare]), nor while its window is off the screen.
 */
internal val LocalContentSeen = staticCompositionLocalOf<() -> Boolean> { { true } }

/**
 * A window beside the program's main one for as long as this is composed. It opens with [title] as [look] says at that
 * time; the person's asking the system to close it calls [onClose] alone, [turnedTo] hears whether it is the window in
 * use, [shows] is what [WindowBeside.shows] says of it, and [opened] is told of it, for as long as it is there, and null as it goes.
 */
@Composable
private fun Beside(
    title: String,
    shows: Any,
    look: () -> BesideLook,
    onClose: () -> Unit,
    turnedTo: (Boolean) -> Unit,
    opened: (OpenBeside?) -> Unit = {},
    raised: Int = 0,
    content: @Composable (WindowControls?) -> Unit,
) {
    if (!LocalContentSeen.current()) return
    val window = remember { OpenBeside(look(), shows) }
    window.TakesLocals()
    SideEffect {
        window.onClose = onClose
        window.turnedTo = turnedTo
        window.content = content
        window.titled(title)
    }
    val told by rememberUpdatedState(opened)
    DisposableEffect(window) {
        NativeDialogs.open(window)
        told(window)
        onDispose {
            told(null)
            NativeDialogs.close(window)
        }
    }
    LaunchedEffect(raised) { if (raised > 0) window.raise() }
}

/** [content] of a window beside the main one, in its theme, with F12's report of that window over it, and [keys] as its text keys. */
@Composable
private fun WithReports(keys: InputRouter, content: @Composable (reportKey: (KeyEvent) -> Boolean) -> Unit) {
    CompositionLocalProvider(LocalTextFocus provides keys.text) {
        EditorTheme {
            val window = LocalOpenWindow.current
            // The last crash is the main window's to tell.
            val reports = rememberWindowReports(crashes = false, source = { BugFiling.source }) { checkNotNull(window?.window) { "the window is not open" }.capture() }
            CompositionLocalProvider(LocalBugReporter provides reports.reporter) { content { reports.holds(it) || !keys.binds(it) && reports.key(it) } }
            reports.Show()
        }
    }
}

/**
 * A panel in a window of its own, as the JVM's [DetachedPanel]; closing the window docks it back where it came from. Its
 * keys reach the program through [keys], as those of the program's other windows do. [turnedTo] hears whether it is the
 * window in use, as the person turns to it and from it: the editing keys are then the panel's, never the document's in
 * front of another window. It opens where the panel's tab was let go ([Docks.floatingAt]), or where it last stood
 * ([Docks.places]).
 *
 * An [EditorWindow] in a native program's window shows its own panels so. A program that draws [Docks] of its own
 * composes one for each of [Docks.detached], and provides [LocalOpensWindows] true to its docks.
 */
@Composable
fun <P : DockPanel> DetachedPanel(
    panel: P, docks: Docks<P>, title: String, icon: Painter, keys: InputRouter, turnedTo: (Boolean) -> Unit, content: @Composable () -> Unit,
) {
    val size = scaled(PANEL_WINDOW)
    val colors = Theme.colors
    Beside(
        title,
        panel,
        look = {
            val place = docks.places[panel]?.let { WindowPlace(it.x, it.y, it.width, it.height, it.maximised) }
            val at = docks.floatingAt[panel]?.let { IntOffset(it.x.value.roundToInt(), it.y.value.roundToInt()) }
            BesideLook(title, size, icon, place, at, IntOffset(PANEL_GRIP_X, PANEL_GRIP_Y), ownCaption = false, colors.header, colors.text, colors.border)
        },
        onClose = { docks.attach(panel) },
        turnedTo = turnedTo,
        opened = { window ->
            if (window != null) {
                docks.placedBy(panel) { window.window?.place()?.let { FloatingPlace(it.x, it.y, it.width, it.height, it.maximised) } }
            } else {
                // Still out of its docks, its window closing for a while: it opens again where it stands now.
                if (panel in docks.detached) docks.keepPlace(panel)
                docks.placedBy(panel, null)
            }
        },
    ) {
        WithReports(keys) { reportKey ->
            EndsHeldKeys(keys)
            val layerKeys = remember(reportKey, keys) { { event: KeyEvent -> reportKey(event) || keys.overheard(event) } }
            CompositionLocalProvider(LocalLayerKeys provides layerKeys, LocalLayerPresses provides keys::interrupted) {
                Box(Modifier.fillMaxSize().background(Theme.colors.panel).onPreviewKeyEvent(reportKey).routesKeys(keys)) {
                    DetachedPanelBody(panel, docks, content)
                }
            }
        }
    }
}

/** The program's windows beside its main one, in whose composition this is ([BesideWindows.Beside]). */
@Composable
internal fun OpensBeside(
    windows: NativeWindows, icon: Painter?, state: HostDocuments, program: EditorProgram, search: () -> Unit, searching: Boolean, onSearched: () -> Unit,
) {
    // Turned to, the main window is the one in use, whose document in front the program's commands act on.
    val inUse = LocalWindowUse.current.inUse
    LaunchedEffect(inUse) {
        if (!inUse) return@LaunchedEffect
        NativeDialogs.turnedTo(null)
        state.active = null
    }
    val raised = state.windows.mainRaised
    LaunchedEffect(raised) {
        if (raised > 0) {
            NativeDesktop.raiseWindow()
            StagedHand.raised(null)
        }
    }
    CompositionLocalProvider(LocalCommandFailures provides state.log.failures) {
        for (panel in state.docks.detached.toList()) key(panel) {
            DetachedPanel(
                panel, state.docks, panel.title.loc, icon ?: remember(panel, program) { appIconPainter(panel.icon, program.accent) },
                rememberPanelKeys(state, panel, search), rememberPanelTurns(state, panel),
            ) {
                val raise = LocalHostFocus.current
                PanelKeyboard(state, panel, raise) { PanelWithRow(state, panel) }
            }
        }
        for (torn in state.windows.windows.toList()) key(torn) { Torn(windows, icon, state, program, torn, search, searching, onSearched) }
    }
}

/** What the system calls the program's windows: what the program says in its title bar, or what it works on and its name. */
@Composable
internal fun systemTitle(program: EditorProgram, state: HostDocuments): String = program.titleBar?.invoke(state)?.text ?: hostTitle(program, state)

/** A window that tabs were dragged out to: a tab bar of its own, on Windows its title bar, and its document in front. */
@Composable
private fun Torn(
    windows: NativeWindows, icon: Painter?, state: HostDocuments, program: EditorProgram, torn: TabWindow<EditorDocument>,
    search: () -> Unit, searching: Boolean, onSearched: () -> Unit,
) {
    val keys = remember(state, torn) { InputRouter(state, TextFocus(), search) }
    // As the main window's, so that the system lists both in one form.
    val title = systemTitle(program, state)
    val colors = Theme.colors
    Beside(
        title,
        torn,
        look = {
            BesideLook(
                title, DpSize(TORN_WIDTH.dp, TORN_HEIGHT.dp), icon, place = null, at = torn.at, IntOffset(TORN_GRIP_X, TORN_GRIP_Y),
                ownCaption = true, colors.header, colors.text, colors.border,
            )
        },
        onClose = { state.closeWindow(torn) },
        turnedTo = { inUse -> if (inUse) state.active = torn },
        raised = torn.raised,
    ) { controls ->
        WithReports(keys) { reportKey ->
            EditorWindow(state, program, windows, keys, composeKeys = true, search, searching, onSearched, torn, controls, onPreviewKey = reportKey)
        }
    }
}

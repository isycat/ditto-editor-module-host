package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.LocalPreferencesContent
import com.isycat.editormodule.host.hostSearchables
import toolkit.appshell.PreferencesContent
import toolkit.appshell.SavePromptBody
import toolkit.appshell.preferencesPageNamed
import toolkit.text.SourceText
import toolkit.text.loc
import toolkit.ui.EditorPopup
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.Separator
import toolkit.ui.TabWindow
import toolkit.ui.Theme
import toolkit.ui.WindowControls

/**
 * What a platform gives the frame for what a program's window opens over itself: a window of its own where the platform
 * opens windows (the desktop's, the JVM's and the native programs'), a layer of the window where it has one surface
 * ([LayerWindows]: a page). The frame's content is the same on every platform ([EditorWindow]); only this differs.
 */
interface FrameWindows {
    /** Whether a tab pulled off the bar goes to a window of its own, or to another of the program's windows. */
    val tearsOff: Boolean

    /**
     * Whether menus and quick search are layers of the window, which a view of another process embedded in it would
     * cover, as they are wherever [Dialog] is one too ([LayerWindows]), and in a native program, whose dialogs are windows.
     */
    val popupsAreLayers: Boolean get() = this === LayerWindows

    /**
     * [content] as a dialog over its window, [title]d on [titleColor], [size] large at first: the keyboard
     * shortcuts, the save prompt. Where it is a window, the person resizes it where [resizable]. It closes by Escape, by
     * [onClose], and, as a layer, by a click outside it; [onPreviewKey] sees its keys first.
     */
    @Composable
    fun Dialog(
        title: String,
        size: DpSize,
        titleColor: Color,
        resizable: Boolean,
        onClose: () -> Unit,
        onPreviewKey: (KeyEvent) -> Boolean,
        content: @Composable (Modifier) -> Unit,
    )
}

/**
 * How the program's window opens what opens over it ([FrameWindows.Dialog]), as the frame's own shortcuts: a program's
 * own dialogs (a game editor's export, its project's settings) open through it, as windows on the desktop and layers on
 * a page alike. Provided in each window a program's frame holds, to its content and to what [HostWindows]'s main slot
 * composes, and in a native program's own window (`runWindow`); layers where none is.
 */
val LocalFrameWindows = androidx.compose.runtime.staticCompositionLocalOf<FrameWindows> { LayerWindows }

/**
 * The windows of a frame whose main window's composition opens the program's others itself, as a native program's does:
 * one for each panel out of the docks and one for each window tabs were dragged out to. The JVM's [HostWindows] opens
 * its own.
 */
internal interface BesideWindows : FrameWindows {
    /** The program's windows beside the main one, whose composition this is in; [search] and the rest are as [EditorWindow]'s. */
    @Composable
    fun Beside(state: HostDocuments, program: EditorProgram, search: () -> Unit, searching: Boolean, onSearched: () -> Unit)
}

/** Dialogs as layers over the one window or page, each with its title above its content and a close button. */
object LayerWindows : FrameWindows {
    override val tearsOff: Boolean get() = false

    @Composable
    override fun Dialog(
        title: String,
        size: DpSize,
        titleColor: Color,
        resizable: Boolean,
        onClose: () -> Unit,
        onPreviewKey: (KeyEvent) -> Boolean,
        content: @Composable (Modifier) -> Unit,
    ) {
        val dialogShape = RoundedCornerShape(10.dp)
        EditorPopup(
            onDismissRequest = onClose, alignment = Alignment.Center, focusable = true,
            onPreviewKeyEvent = { event ->
                onPreviewKey(event) || (event.type == KeyEventType.KeyDown && event.key == Key.Escape).also { if (it) onClose() }
            },
        ) {
            Column(
                Modifier.size(size)
                    .clip(dialogShape)
                    .background(Theme.colors.panel)
                    .border(1.dp, Theme.colors.borderStrong, dialogShape),
            ) {
                Row(
                    Modifier.fillMaxWidth().background(titleColor).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Label(title, Modifier.weight(1f), style = Theme.type.label)
                    IconButton(Icons.Close, "Close".loc, onClick = onClose)
                }
                Separator()
                Box(Modifier.weight(1f).fillMaxWidth()) { content(Modifier.fillMaxSize()) }
            }
        }
    }
}

/**
 * What each of a program's windows holds, the same on every platform: its screen ([HostScreen]: the tab bar, with
 * [controls] where the window's caption came off, and the document in front), quick search over it while [searching]
 * in it, and the save prompt while closing asks about its documents; over the main one ([torn] null),
 * the keyboard shortcuts while they are open. What opens over it opens as [windows] show it. Its keys reach the program
 * through [keys]: through Compose where [composeKeys] (a page, a native window), else the platform's own hook takes them
 * before (AWT's); [onPreviewKey] sees each first. [banner] stands under the tab bar.
 */
@Composable
fun EditorWindow(
    state: HostDocuments,
    program: EditorProgram,
    windows: FrameWindows,
    keys: InputRouter,
    composeKeys: Boolean,
    search: () -> Unit,
    searching: Boolean,
    onSearched: () -> Unit,
    torn: TabWindow<EditorDocument>? = null,
    controls: WindowControls? = null,
    onPreviewKey: (KeyEvent) -> Boolean = { false },
    banner: @Composable () -> Unit = {},
) {
    // Outside what this window provides its own content below: only what the program provides holds in the others too.
    val beside = windows as? BesideWindows
    if (torn == null) beside?.Beside(state, program, search, searching, onSearched)
    val focusHost = LocalHostFocus.current
    val nowSearching = androidx.compose.runtime.rememberUpdatedState(searching)
    // Whether anything is open over this window, followed only by what gives way to it: all the window holds is composed
    // again with whatever changes in what is provided to it below.
    // The save prompt is over this window only while it asks: no question is over the main window too ([torn] null).
    val dialogsOpen = remember(state, torn) {
        androidx.compose.runtime.derivedStateOf {
            (torn == null && state.shortcutsOpen) || state.open.asking?.let { it.over === torn } == true
        }
    }
    val popupsOpen = remember(state, torn) {
        androidx.compose.runtime.derivedStateOf { (nowSearching.value && state.active === torn) || state.menuOpen }
    }
    val overlaid = remember(dialogsOpen, popupsOpen) { androidx.compose.runtime.derivedStateOf { dialogsOpen.value || popupsOpen.value } }
    // The document whose embedded editor had the keyboard as a key pressed in it opened an overlay: it gets it back after.
    val lender = remember(state) { mutableStateOf<EditorDocument?>(null) }
    androidx.compose.runtime.LaunchedEffect(overlaid.value) {
        if (overlaid.value) return@LaunchedEffect
        val document = lender.value ?: return@LaunchedEffect
        lender.value = null
        if (state.front === document) document.takeKeyboard()
    }
    // A document covered by Preferences has the keyboard again as those go.
    val prefers = state.frontOf(torn) is com.isycat.editormodule.host.PreferencesDocument
    val preferred = remember { booleanArrayOf(false) }
    androidx.compose.runtime.LaunchedEffect(prefers) {
        if (preferred[0] && !prefers && state.active === torn) state.front?.takeKeyboard()
        preferred[0] = prefers
    }
    val obscured = remember(windows, dialogsOpen, popupsOpen) {
        { windows.popupsAreLayers && popupsOpen.value || windows === LayerWindows && dialogsOpen.value }
    }
    val embeddedKey = remember(state, keys, overlaid, focusHost) { { chord: toolkit.appshell.keys.KeyChord, preview: Boolean ->
        val beforeFront = state.front
        val beforeOverlay = overlaid.value
        val handled = if (preview) keys.first(chord) else keys.only(chord)
        val afterOverlay = overlaid.value
        val command = state.settings.keymap.command(chord)
        val keepsFocus = command == com.isycat.editormodule.Command.SAVE ||
            command == com.isycat.editormodule.Command.UNDO ||
            command == com.isycat.editormodule.Command.REDO
        if (handled && (!keepsFocus || state.front !== beforeFront || (!beforeOverlay && afterOverlay))) {
            if (!beforeOverlay && afterOverlay) lender.value = beforeFront
            focusHost()
        }
    } }
    // A menu or quick search has the keyboard to itself: what sees each of the window's keys first sees theirs too.
    val seesFirst = androidx.compose.runtime.rememberUpdatedState(onPreviewKey)
    val layerKeys = remember { { event: KeyEvent -> seesFirst.value(event) } }
    CompositionLocalProvider(
        toolkit.ui.LocalLayerKeys provides if (composeKeys) layerKeys else toolkit.ui.LocalLayerKeys.current,
        toolkit.ui.LocalCommandFailures provides state.log.failures,
        toolkit.ui.LocalTextFocus provides keys.text,
        LocalFrameWindows provides windows,
        LocalPreferencesContent provides { modifier -> PreferencesPages(state, program, modifier) },
        LocalOpensWindows provides (beside != null || LocalOpensWindows.current),
        LocalEmbeddedObscured provides obscured,
        LocalEmbeddedKeyHandler provides embeddedKey,
        toolkit.ui.LocalPopupPlaces provides remember { toolkit.ui.PopupPlaces() },
    ) {
        HostScreen(
            state, program, controls, search, torn, onPreviewKey,
            keys = keys.takeIf { composeKeys }, banner = banner, tearsOff = tearsOffIn(windows, program),
        )
        // A two-key chord's first key, pressed: what the next key is for, as VS Code says it in its status bar.
        keys.pending?.let { first -> PendingChordNote(state.settings.keymap.text(first)) }
        // Over the window under its bar, quick search not shown, while the program still opens what the window shows.
        state.waitingFor?.let { what -> WaitingOver(what) }
        if (searching && state.active === torn && state.takesInput) {
            // Its own key pressed again puts it away (perform), however the window's keys reach the program.
            val dismiss = androidx.compose.runtime.rememberUpdatedState(onSearched)
            androidx.compose.runtime.DisposableEffect(state) {
                val put = { dismiss.value() }
                state.searchDismiss = put
                onDispose { if (state.searchDismiss === put) state.searchDismiss = null }
            }
            // The text staged for it, taken as it opens.
            val query = remember { state.searchQuery.also { state.searchQuery = "" } }
            toolkit.ui.QuickSearchLayer(
                { hostSearchables(state, program, search) + program.searchables(state) }, state.log.failures, query,
                finds = program.searchFinds ?: FINDS.loc, shades = program.overText,
                // Where the window's keys come through Compose, quick search's own window sees them first: the program's
                // keys that act whatever has the keyboard (its own key among them) reach the program from there too.
                onPreviewKey = { event -> composeKeys && keys.routesFirst(event) },
                onDismiss = onSearched,
            )
        }
        if (torn == null && state.shortcutsOpen) {
            windows.Dialog("Keyboard shortcuts".loc, DpSize(560.dp, 640.dp), Theme.colors.panel, resizable = true, onClose = { state.shortcutsOpen = false }, onPreviewKey = onPreviewKey) { modifier ->
                ShortcutsContent(state.settings.keymap, shortcutGroups(HOST_SHORTCUTS, state.extensions.shortcuts), modifier)
            }
        }
        state.open.asking?.takeIf { it.over === torn }?.let { asked ->
            val names = asked.documents.map(state.open::title)
            windows.Dialog(
                "Unsaved changes".loc, DpSize(460.dp, if (names.size == 1) 180.dp else 230.dp), Theme.colors.panel, resizable = false, onClose = state.open::cancelAsked,
                onPreviewKey = { event ->
                    onPreviewKey(event) || when {
                        event.type != KeyEventType.KeyDown -> false
                        event.key == Key.Enter || event.key == Key.NumPadEnter -> true.also { state.open.saveAsked() }
                        event.key == Key.Escape -> true.also { state.open.cancelAsked() }
                        else -> false
                    }
                },
            ) { modifier ->
                SavePromptBody(names, state.open::saveAsked, state.open::discardAsked, state.open::cancelAsked, modifier)
            }
        }
    }
}

/** Preferences' pages in its tab ([com.isycat.editormodule.host.PreferencesDocument]), at the page it was asked for or turned to. */
@Composable
private fun PreferencesPages(state: HostDocuments, program: EditorProgram, modifier: Modifier) {
    val pages = hostPreferencesPages(state, program)
    PreferencesContent(pages, preferencesPageNamed(pages, state.preferencesFirst), modifier) { state.turnPreferences(it.id) }
}

/** What quick search finds besides commands ([hostSearchables]). */
private const val FINDS: SourceText = "files opened lately"

/** Says that [first], a two-key chord's first key, was pressed and the next key finishes it, low in the window. */
@Composable
private fun PendingChordNote(first: String) {
    androidx.compose.foundation.layout.Box(
        androidx.compose.ui.Modifier.fillMaxSize().padding(bottom = 28.dp),
        contentAlignment = androidx.compose.ui.Alignment.BottomCenter,
    ) {
        toolkit.ui.Label(
            "{keys} pressed: waiting for the second key".loc("keys" to first),
            androidx.compose.ui.Modifier.testTag("pending chord").clip(toolkit.ui.Shape).background(toolkit.ui.Theme.colors.panelRaised)
                .border(1.dp, toolkit.ui.Theme.colors.border, toolkit.ui.Shape).padding(horizontal = 10.dp, vertical = 5.dp),
            style = toolkit.ui.Theme.type.small, color = toolkit.ui.Theme.colors.textSecondary, maxLines = 1,
        )
    }
}

/**
 * Over a window, under its bar, while the program still opens [what] it shows ([HostDocuments.waitingFor]): takes
 * every press, wheel and move, so none reaches what is under it, and, once it has waited [WAITING_SAID], says low in
 * the window what is being opened, so a slow one does not look like a window that hangs. An opening done sooner says
 * nothing. The bar is left to itself: it moves, puts away and closes the window meanwhile, and does nothing else.
 */
@Composable
private fun WaitingOver(what: String) {
    var said by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(WAITING_SAID)
        said = true
    }
    Box(
        Modifier.fillMaxSize().padding(top = com.isycat.compose.ditto.titleBarHeight).testTag("waiting").pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }.padding(bottom = 28.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (said) Label(
            "Opening {what}…".loc("what" to what),
            Modifier.testTag("waiting said").clip(toolkit.ui.Shape).background(Theme.colors.panelRaised)
                .border(1.dp, Theme.colors.border, toolkit.ui.Shape).padding(horizontal = 10.dp, vertical = 5.dp),
            style = Theme.type.small, color = Theme.colors.textSecondary, maxLines = 1,
        )
    }
}

/** How long a window waits for what the program still opens before it says so ([WaitingOver]). */
private val WAITING_SAID = kotlin.time.Duration.parse("400ms")

/** Whether a tab pulled off the bar goes to a window of its own: where [windows] opens them and [program] lets it. */
internal fun tearsOffIn(windows: FrameWindows, program: EditorProgram): Boolean = windows.tearsOff && program.tearsOff

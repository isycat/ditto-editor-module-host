package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import com.isycat.compose.ditto.DialogFrame
import toolkit.appshell.SavePrompt
import toolkit.ui.OverWindow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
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
import toolkit.appshell.preferencesPageNamed
import toolkit.text.SourceText
import toolkit.text.loc
import toolkit.ui.Label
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
     * [content] as a dialog over its window, [title]d on [titleColor], [size] large at first: a program's
     * own, as its export. Where it is a window, the person resizes it where [resizable]. It closes by Escape, by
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
        OverWindow(onPreviewKey) {
            DialogFrame(title, onClose, Modifier.width(size.width), closes = true) { content(Modifier.fillMaxWidth().height(size.height)) }
        }
    }
}

/**
 * What each of a program's windows holds, the same on every platform: its screen ([HostScreen]: the tab bar, with
 * [controls] where the window's caption came off, and the document in front), quick search over it while [searching]
 * in it, the keyboard shortcuts while they are open and it is the one in use, and the save prompt while closing asks
 * about its documents. What opens over it opens as [windows] show it. Its keys reach the program
 * through [keys]: through Compose where [composeKeys] (a page, a native window), else the platform's own hook takes them
 * before (AWT's); [onPreviewKey] sees each first. [fileTypes] is the offer
 * to open the program's files on a double-click, a notice of the main window.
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
    fileTypes: toolkit.appshell.FileTypesOffer? = null,
) {
    // Outside what this window provides its own content below: only what the program provides holds in the others too.
    val beside = windows as? BesideWindows
    if (torn == null) beside?.Beside(state, program, search, searching, onSearched)
    // Feedback asked for in the menu or quick search is about the window in use.
    val reporter = toolkit.ui.LocalBugReporter.current
    androidx.compose.runtime.LaunchedEffect(state, reporter, torn) {
        if (reporter == null) return@LaunchedEffect
        val open = { reporter.start() }
        try {
            androidx.compose.runtime.snapshotFlow { state.active === torn }.collect { inUse -> if (inUse) state.feedback = open.takeIf { toolkit.bugs.BugFiling.source != null } }
        } finally {
            if (state.feedback === open) state.feedback = null
        }
    }
    val focusHost = LocalHostFocus.current
    val nowSearching = androidx.compose.runtime.rememberUpdatedState(searching)
    // Whether anything is open over this window, followed only by what gives way to it: all the window holds is composed
    // again with whatever changes in what is provided to it below.
    // The save prompt is over this window only while it asks: no question is over the main window too ([torn] null).
    val dialogsOpen = remember(state, torn) {
        androidx.compose.runtime.derivedStateOf {
            (state.shortcutsOpen && state.active === torn) || state.open.asking?.let { it.over === torn } == true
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
    // A document covered by Preferences, or another that covers it, has the keyboard again as those go.
    val prefers = state.frontOf(torn)?.coversWindow == true
    val preferred = remember { booleanArrayOf(false) }
    androidx.compose.runtime.LaunchedEffect(prefers) {
        if (preferred[0] && !prefers && state.active === torn) state.front?.takeKeyboard()
        preferred[0] = prefers
    }
    val obscured = remember(windows, dialogsOpen, popupsOpen) {
        { windows.popupsAreLayers && popupsOpen.value || dialogsOpen.value }
    }
    val embeddedKey = remember(state, keys, overlaid, focusHost) { EmbeddedKeyHandler { chord, preview ->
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
        handled
    } }
    val saysOver = LocalSaidOver.current
    val saidOver = remember(state, keys, saysOver) { { saysOver() || keys.pending != null || state.waitingFor != null } }
    // A menu or quick search has the keyboard to itself: what sees each of the window's keys first sees theirs too.
    val seesFirst = androidx.compose.runtime.rememberUpdatedState(onPreviewKey)
    val layerKeys = remember(keys) { { event: KeyEvent -> seesFirst.value(event) || keys.overheard(event) } }
    EndsHeldKeys(keys)
    CompositionLocalProvider(
        toolkit.ui.LocalLayerKeys provides if (composeKeys) layerKeys else toolkit.ui.LocalLayerKeys.current,
        toolkit.ui.LocalLayerPresses provides keys::interrupted,
        toolkit.ui.LocalCommandFailures provides state.log.failures,
        toolkit.ui.LocalTextFocus provides keys.text,
        com.isycat.compose.ditto.LocalRenameKey provides toolkit.appshell.keys.rememberRenameKey(state.settings.keymap),
        LocalFrameWindows provides windows,
        LocalPreferencesContent provides { modifier -> PreferencesPages(state, program, modifier) },
        LocalOpensWindows provides (beside != null || LocalOpensWindows.current),
        LocalEmbeddedObscured provides obscured,
        LocalSaidOver provides saidOver,
        LocalEmbeddedKeyHandler provides embeddedKey,
        toolkit.ui.LocalPopupPlaces provides (toolkit.ui.LocalPopupPlaces.current ?: remember { toolkit.ui.PopupPlaces() }),
    ) {
        PanelPlacesKept(state, null) {
            HostScreen(
                state, program, controls, search, torn, onPreviewKey,
                keys = keys.takeIf { composeKeys }, fileTypes = fileTypes, tearsOff = tearsOffIn(windows, program),
            )
        }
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
                { frameSearchables(state, program, search) + program.searchables(state) }, state.log.failures, query,
                finds = program.searchFinds ?: FINDS.loc, shades = program.overText,
                // Where the window's keys come through Compose, quick search's own window sees them first: the program's
                // keys that act whatever has the keyboard (its own key among them) reach the program from there too.
                onPreviewKey = { event -> composeKeys && keys.routesFirst(event) },
                onDismiss = onSearched,
            )
        }
        if (state.shortcutsOpen && state.active === torn) {
            // Asked for in the window of a panel out of the docks, they are over the one in use, which comes forward.
            androidx.compose.runtime.LaunchedEffect(Unit) { if (state.docks.detached.isNotEmpty()) state.windows.raiseActive() }
            val groups = remember(program, state.extensions) { shortcutGroups(program.shortcuts ?: HOST_SHORTCUTS, state.extensions.shortcuts) }
            ShortcutsDialog(state.settings.keymap, groups, onPreviewKey) { state.shortcutsOpen = false }
        }
        SavePrompt(state.open, torn) { tabIcon(program, it) }
        // The window a guest is in asks these itself.
        if (state is com.isycat.editormodule.host.GuestDocuments) return@CompositionLocalProvider
        if (torn == null && state.aboutOpen) AboutProgram(state, program)
        if (torn == null && state.takesInput) AsksActionBar(state, program)
        if (torn == null && state.updates != null) AsksToUpdate(state, program)
    }
}

/** Whether the window this is in has the keyboard, where its system tells the frame rather than Compose (macOS's native window); null elsewhere. */
internal val LocalKeyboardHere = androidx.compose.runtime.staticCompositionLocalOf<(() -> Boolean)?> { null }

/** What this system does not tell a window of a held modifier key's end ([InputRouter.holdWatch]); null where it tells all. */
internal expect val holdWatch: toolkit.appshell.keys.HoldWatch?

/** Cancels the modifier key held in the window of [keys] as that loses the keyboard, or goes ([InputRouter.keyboardLeft]): its letting go may never be heard. */
@Composable
internal fun EndsHeldKeys(keys: InputRouter) {
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    val here = LocalKeyboardHere.current
    androidx.compose.runtime.SideEffect { keys.holdWatch = holdWatch }
    androidx.compose.runtime.LaunchedEffect(keys, window, here) {
        androidx.compose.runtime.snapshotFlow { window.isWindowFocused && here?.invoke() != false }.collect { if (!it) keys.keyboardLeft() }
    }
    androidx.compose.runtime.DisposableEffect(keys) { onDispose(keys::keyboardLeft) }
}

/** Preferences' pages in its tab ([com.isycat.editormodule.host.PreferencesDocument]), at the page it was asked for or turned to. */
@Composable
private fun PreferencesPages(state: HostDocuments, program: EditorProgram, modifier: Modifier) {
    val pages = hostPreferencesPages(state, program)
    val density = LocalDensity.current
    PreferencesContent(
        pages, preferencesPageNamed(pages, state.preferencesFirst), modifier.onSizeChanged { state.preferencesOneAtATime = it.width < with(density) { ONE_AT_A_TIME.toPx() } },
        listed = state.preferencesListed, onListed = { state.preferencesListed = it },
    ) { state.turnPreferences(it.id) }
    PageBack(state.preferencesOneAtATime && !state.preferencesListed) { state.preferencesListed = true }
}

/** Under which width Preferences shows its list or a page, as compose-lib's [com.isycat.compose.ditto.Preferences] has it. */
private val ONE_AT_A_TIME = 600.dp

/** What quick search finds besides commands ([hostSearchables]). */
internal const val FINDS: SourceText = "files opened lately"

/** Says that [first], a two-key chord's first key, was pressed and the next key finishes it, low in the window. */
@Composable
private fun PendingChordNote(first: String) {
    androidx.compose.foundation.layout.Box(
        androidx.compose.ui.Modifier.fillMaxSize().padding(bottom = 28.dp),
        contentAlignment = androidx.compose.ui.Alignment.BottomCenter,
    ) {
        com.isycat.compose.ditto.KeyedText(
            "{keys} pressed: waiting for the second key".loc("keys" to first),
            androidx.compose.ui.Modifier.testTag("pending chord").clip(toolkit.ui.Shape).background(toolkit.ui.Theme.colors.panelRaised)
                .border(1.dp, toolkit.ui.Theme.colors.border, toolkit.ui.Shape).padding(horizontal = 10.dp, vertical = 5.dp),
            style = toolkit.ui.Theme.type.small, color = toolkit.ui.Theme.colors.textSecondary, keys = listOf(first),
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

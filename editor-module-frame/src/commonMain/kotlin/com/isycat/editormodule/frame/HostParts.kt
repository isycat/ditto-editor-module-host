package com.isycat.editormodule.frame

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.isycat.compose.ditto.AroundView
import com.isycat.compose.ditto.ViewPanels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.ViewSwitch
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.LocalDocumentShown
import com.isycat.editormodule.ui.LocalDocumentTabs
import com.isycat.editormodule.host.DockGeometry
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostPanel
import toolkit.text.loc
import toolkit.ui.LocalNoticeClearance
import toolkit.ui.NOTICE_TOP
import toolkit.ui.NoticeClearance
import toolkit.ui.NoticePlace
import toolkit.ui.NoticeShown
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.Tone

// The parts of a program's window every frame draws alike, the desktop's and a browser page's: what runs behind it,
// its tab bar's end, and the document in front with the modules' panels docked round it.

/**
 * What runs behind a program's main window ([torn] null): documents saving by themselves where Preferences say so, as
 * the window loses the keyboard, as another document comes forward and once edits have rested; and what the program's
 * modules say went wrong shown as the host's own problems are, where the program asks.
 */
@Composable
fun HostEffects(state: HostDocuments, program: EditorProgram, front: EditorDocument?, torn: toolkit.ui.TabWindow<EditorDocument>?) {
    if (torn == null) {
        val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
        androidx.compose.runtime.LaunchedEffect(focused) { if (!focused) state.autoSave() }
        androidx.compose.runtime.LaunchedEffect(front) { state.autoSave() }
        androidx.compose.runtime.LaunchedEffect(state) { state.saveRestedEdits() }
    }
    // What the program's modules say went wrong (a file that could not be made, a build that could not be read) shows as
    // the host's own problems do, the latest across the top, from the moment the window shows, where the program asks.
    if (torn == null && program.showsWarnings) androidx.compose.runtime.LaunchedEffect(state) {
        // The log folds a repeat into its last entry, a new entry each time, and drops its oldest when full: what is
        // new is what comes after the last entry seen, or, where that is gone, the last entry.
        var seen = state.log.entries.lastOrNull()
        androidx.compose.runtime.snapshotFlow { state.log.entries }.collect { entries ->
            val after = entries.indexOfLast { it === seen }.let { if (it >= 0) it + 1 else entries.size - 1 }.coerceAtLeast(0)
            val said = entries.drop(after).lastOrNull { it.level != com.isycat.editormodule.Log.Level.INFO }
            seen = entries.lastOrNull()
            if (said != null) { if (said.level == com.isycat.editormodule.Log.Level.WARNING) state.warn(said.message) else state.problem = said.message }
        }
    }
}

/**
 * Below the tab bar: the document in front, or the program's start, and over it the one notice there is, [fileTypes]'
 * offer among them, in the middle of the window; in the main window ([torn] null) with the modules' panels docked round it and what they draw over it. Preferences,
 * or a document of the program's that does as much ([EditorDocument.coversWindow]), covers the document and the panels there, which stay composed out of sight, as they were. Where a notice that stays
 * would cover what is worked in, they all stand below it ([UnderNotice]). While a question stands over the view worked in, it waits ([ViewQuestions]).
 */
@Composable
fun ColumnScope.HostBody(
    state: HostDocuments,
    program: EditorProgram,
    front: EditorDocument?,
    torn: toolkit.ui.TabWindow<EditorDocument>?,
    fileTypes: toolkit.appshell.FileTypesOffer? = null,
) {
    val covers = torn == null && front?.coversWindow == true
    val questions = remember { ViewQuestions() }
    SideEffect { questions.keepOnly { it !is EditorDocument || it in state.documents } }
    // The view worked in, whose question keeps the window's notice back.
    val asks = { questions.stands(front ?: state.middle.takeIf { torn == null }) }
    // Come forward, such a document has the editing keys, as a document has them.
    androidx.compose.runtime.LaunchedEffect(covers) { if (covers) state.keysToFront = true }
    UnderNotice(
        // Over the document or Preferences, whichever shows. A press on it leaves the editing keys where they were.
        notice = { placed -> NoticePlace(program.noticeTop(state)) { Box(placed.pressesLeaveKeys(state).keysGoBack(asks)) { if (!asks()) WindowNotice(state, program, torn, fileTypes) } } },
        top = { program.noticeTop(state) },
        goes = { noticeGoes(state, torn) },
        Modifier.weight(1f).fillMaxWidth(),
    ) {
        InSight(!covers, Modifier.fillMaxSize()) {
            DocumentShown(!covers) {
                CompositionLocalProvider(LocalViewQuestions provides questions) {
                    Column(Modifier.fillMaxSize()) { WorkArea(state, program, if (covers) state.worksOnIn(null) else front, torn, covers) }
                }
            }
        }
        if (covers) Box(Modifier.fillMaxSize().windowArea(WindowArea.VIEW).pressesGiveKeys(state, toFront = true)) {
            AroundView(Modifier.fillMaxSize(), LocalAreas.current?.floatingOverCover ?: remember { ViewPanels() }) { key(front) { PanelPlacesKept(state, front?.editor) { CompositionLocalProvider(LocalViewQuestions provides questions) { if (front != null) AsksOver(front) { front.Content(Modifier.fillMaxSize()) } } } } }
        }
        // What the modules draw over the main window, whichever of their panels show, and over Preferences (EditorExtensionHost.layer).
        if (torn == null) for (layer in state.extensions.layers) layer(state.panelPlace)
    }
}

/**
 * [content] with the window's [notice] over it, or below it for as long as it stays, where it would cover what is worked
 * in: in a window narrower than [SMALL_WINDOW], where it spans nearly all of it, over the document's first lines and its
 * view switch; and in any other where it meets what is marked [toolkit.ui.clearOfNotice], such as a find panel. One that
 * [goes] by itself moves nothing, and nor does one the program places itself, further down than [NOTICE_TOP]
 * ([EditorProgram.noticeTop], given as [top]), where it covers what it may.
 */
@Composable
private fun UnderNotice(notice: @Composable BoxScope.(placed: Modifier) -> Unit, top: () -> Dp, goes: () -> Boolean, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val clearance = remember { NoticeClearance() }
    // Where the notice is in its row, which starts where the content does while nothing makes room.
    var at by remember { mutableStateOf(Rect.Zero) }
    val row = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Layout(
        content = {
            CompositionLocalProvider(LocalNoticeClearance provides clearance) { Box(clearance.measured.fillMaxSize(), content = content) }
            Box(Modifier.fillMaxWidth().onPlaced { row[0] = it }) {
                notice(Modifier.onGloballyPositioned { bar -> row[0]?.takeIf { it.isAttached }?.let { at = it.localBoundingBoxOf(bar) } })
            }
        },
        modifier = modifier,
    ) { (body, over), constraints ->
        val told = over.measure(constraints.copy(minHeight = 0))
        // With nothing told, all it has is its distance from the title bar.
        val shows = told.height > top().coerceAtLeast(0.dp).roundToPx()
        val moves = shows && top() <= NOTICE_TOP && !goes() && (constraints.maxWidth < SMALL_WINDOW.roundToPx() || clearance.meets(at))
        val room = if (moves) told.height + NOTICE_TOP.roundToPx() else 0
        val under = body.measure(Constraints.fixed(constraints.maxWidth, (constraints.maxHeight - room).coerceAtLeast(0)))
        layout(constraints.maxWidth, constraints.maxHeight) {
            under.place(0, constraints.maxHeight - under.height)
            told.place(0, 0)
        }
    }
}

/** The design's small window: side panels give way under this width, and so does what a notice would cover. */
private val SMALL_WINDOW = 900.dp

/** Whether the notice [WindowNotice] shows goes by itself after a few seconds. */
private fun noticeGoes(state: HostDocuments, torn: toolkit.ui.TabWindow<EditorDocument>?): Boolean {
    if (state.problem != null) return false
    state.told(torn)?.let { return it.goes }
    // What the program tells comes after the questions, which stay.
    return torn == null && state.leftTitles.isEmpty() && !state.settings.keymap.asking && state.notice?.goes == true
}

/**
 * The one notice a window shows, the first there is of: what went wrong last, what
 * a document or module tells there ([HostDocuments.told]), and in the main window ([torn] null) the work
 * the program's last run left unsaved, which keys the person wants, whether the program opens its files
 * ([fileTypes]), what the program itself tells ([HostDocuments.notice]), and in a page the program's desktop app
 * ([DesktopAppOffer]), once the question how many buttons it has is answered.
 */
@Composable
private fun WindowNotice(state: HostDocuments, program: EditorProgram, torn: toolkit.ui.TabWindow<EditorDocument>?, fileTypes: toolkit.appshell.FileTypesOffer?) {
    val problem = state.problem
    val told = state.told(torn)
    val notice = state.notice
    val desktopApp = LocalDesktopAppOffer.current
    when {
        problem != null -> NoticeBar(problem, tone = if (state.problemWarns) Tone.Warning else Tone.Failed, onClose = { state.problem = null })
        told != null -> NoticeShown(told) { state.putAway(told) }
        torn != null -> Unit
        state.leftTitles.isNotEmpty() -> LeftUnsavedBar(state)
        state.settings.keymap.asking -> toolkit.appshell.keys.KeySchemeBar(state.settings.keymap, program.name)
        fileTypes?.asking == true -> toolkit.appshell.FileTypesBar(fileTypes) { lines -> lines.forEach(state.log::info) }
        notice != null -> NoticeShown(notice) { if (state.notice === notice) state.notice = null }
        desktopApp?.asking == true && !(program.actionBar != null && state.settings.interfaceSettings.asksActionBar) -> DesktopAppBar(desktopApp, program.name)
    }
}

/** What [HostBody] shows but what covers the window; [covered] while that is over it. */
@Composable
private fun ColumnScope.WorkArea(state: HostDocuments, program: EditorProgram, front: EditorDocument?, torn: toolkit.ui.TabWindow<EditorDocument>?, covered: Boolean) {
    val panels = remember(state) {
        KeptPanels(state) { panel ->
            // One docked in the middle has the keyboard as a document does.
            if (panel.document) panel.panel.Content(state.panelPlace, Modifier.fillMaxSize())
            else PanelKeyboard(state, panel) { PanelWithRow(state, panel) }
        }
    }
    val middle: @Composable () -> Unit = {
        DocumentSides(state, torn, LocalWindowSides.current, front, covered) { second, shown, inUse, hidden ->
            // F6 goes to the side in use, and to the panels over its view.
            val floating = remember { ViewPanels() }
            val areas = LocalAreas.current
            SideEffect { if (inUse) areas?.floating = floating }
            Box(Modifier.fillMaxSize().then(if (covered) Modifier else Modifier.windowArea(WindowArea.VIEW, inUse))) {
                // Each document in a composition of its own: what it remembers, a view's own window among it, is its own,
                // never the document shown before it in the same place.
                AroundView(Modifier.fillMaxSize(), floating) {
                    ShownOrKept(state, shown, torn, second, panels, hidden) { if (state is com.isycat.editormodule.host.GuestDocuments) Unit else if (program.start != null) program.start!!.invoke(state) else HostStart(state, program) }
                }
            }
        }
    }
    // The main window's documents with the modules' panels docked round them, in what the program wraps its work area
    // in, its status bar below; a window tabs were dragged out to, its documents alone.
    Box(Modifier.weight(1f).fillMaxWidth()) {
        if (torn == null) program.body {
            Box(Modifier.fillMaxSize()) {
                if (state.docks.panels.isNotEmpty()) {
                    val geometry = remember(state) { DockGeometry<HostPanel>() }
                    Column(Modifier.fillMaxSize()) {
                        // A dock of one panel shows it alone, no tab strip over it, unless the program asks for its tab.
                        DockedPanels(state.docks, geometry, centre = middle, loneTabs = program.loneTabs, keeps = panels::keeps) { panel -> panels.Content(panel) }
                    }
                    DockDropHighlight(state.docks, geometry)
                } else {
                    middle()
                }
            }
        } else {
            middle()
        }
    }
    if (torn == null) program.statusBar?.let { bar -> Box(Modifier.windowArea(WindowArea.STATUS)) { bar(state) } }
}

/**
 * A panel's [content], which takes the keyboard as its show command asks ([HostDocks.keyboardAsked]): the first thing in
 * it that can, as IntelliJ IDEA's tool windows do, else the panel itself, [raise] first bringing a window of its own to
 * the front. It tells the docks while the keyboard is in it ([HostDocks.keyboardIn]), for the command to hide it then.
 */
@Composable
internal fun PanelKeyboard(state: HostDocuments, panel: HostPanel, raise: () -> Unit = {}, content: @Composable () -> Unit) {
    val docks = state.docks
    val inside = remember { FocusRequester() }
    val itself = remember { FocusRequester() }
    // The panel itself takes the keyboard only where nothing in it does: Tab never stops at it.
    val alone = remember { booleanArrayOf(false) }
    val asked = docks.keyboardAsked
    androidx.compose.runtime.LaunchedEffect(asked) {
        // Once: the panel shown again later, by the person, keeps the keyboard where it is.
        if (asked?.panel != panel) return@LaunchedEffect
        docks.keyboardAsked = null
        raise()
        if (!inside.requestFocus(FocusDirection.Enter)) {
            alone[0] = true
            itself.requestFocus()
            alone[0] = false
        }
    }
    androidx.compose.runtime.DisposableEffect(panel) { onDispose { if (docks.keyboardIn == panel) docks.keyboardIn = null } }
    Box(
        Modifier.fillMaxSize()
            .focusRequester(inside)
            .onFocusChanged { focus -> if (focus.hasFocus) docks.keyboardIn = panel else if (docks.keyboardIn == panel) docks.keyboardIn = null }
            .focusGroup(),
    ) {
        content()
        Box(Modifier.focusRequester(itself).focusProperties { canFocus = alone[0] }.focusTarget())
    }
}

/** Work the program's last run left unsaved as it ended, crashed or killed: what it is, and whether to open it or let it go. */
@Composable
private fun LeftUnsavedBar(state: HostDocuments) {
    val left = state.leftTitles
    val said = if (left.size == 1) {
        "{file} had changes not saved when {program} last ended.".loc("file" to left[0], "program" to state.programName)
    } else {
        "{count} {files} had changes not saved when {program} last ended.".loc(left.size, "{count} {files} had changes not saved when {program} last ended.", "files" to state.filesName, "program" to state.programName)
    }
    NoticeBar(
        said, tone = Tone.Warning,
        actions = listOf(
            NoticeAction(if (left.size == 1) "Let it go".loc else "Let them go".loc, ButtonKind.Plain) { state.letLeftUnsavedGo() },
            NoticeAction(if (left.size == 1) "Open it".loc else "Open them".loc, ButtonKind.Main) { state.openLeftUnsaved() },
        ),
    )
}

/**
 * What opens quick search in [program]'s window, as its keys, search box and menu do and as a document asks
 * ([com.isycat.editormodule.extension.DocumentContext.quickSearch]): the program's own ([EditorProgram.search]), given
 * what the host's would find, else the host's, as [opens] shows it.
 */
@Composable
fun rememberHostSearch(state: HostDocuments, program: EditorProgram, opens: () -> Unit): () -> Unit {
    val shows = androidx.compose.runtime.rememberUpdatedState(opens)
    val search = androidx.compose.runtime.remember(state, program) { hostSearch(state, program) { shows.value() } }
    androidx.compose.runtime.LaunchedEffect(state.searchAsked) {
        if (state.searchAsked) {
            state.searchAsked = false
            search()
        }
    }
    return search
}

private fun hostSearch(state: HostDocuments, program: EditorProgram, opens: () -> Unit): () -> Unit {
    val own = program.search ?: return {
        state.lookForFiles()
        opens()
    }
    lateinit var search: () -> Unit
    search = {
        state.lookForFiles()
        own { frameSearchables(state, program, search) }
    }
    return search
}

/** The document last shown that keeps itself composed ([EditorDocument.keptComposed]), while it is still open. */
private class KeptDocument {
    var document: EditorDocument? = null
}

/**
 * The document in front; with none, the panel docked in the middle the main window ([torn] null) shows, else the
 * program's [start]; and those kept out of sight: the document last shown that keeps itself composed, in the main
 * window, and the middle's panels that do ([panels]). Such a document stays composed while another shows, unplaced, so
 * it takes no pointer and draws nothing, and is laid out and drawn again as it shows, nothing composed anew; kept behind,
 * it tells the semantics nothing. Each document in a composition of its own: what it remembers, a view's own window among
 * it, is its own, never the document shown before it in the same place. Over a document a panel designs stands the
 * choice between design and code ([DesignChoice]). Of a window that shows two documents side by side, one side: its
 * [second], or its first, which alone has the middle's panels and the start.
 */
@Composable
private fun ShownOrKept(state: HostDocuments, front: EditorDocument?, torn: toolkit.ui.TabWindow<EditorDocument>?, second: Boolean?, panels: KeptPanels, covered: Boolean, start: @Composable () -> Unit) {
    val kept = remember { KeptDocument() }
    // In design, its designing panel shows in its place (EditorPanel.designs).
    val designer = front?.let(state.docks::designerOf)
    if (torn == null) kept.document = (front?.takeIf { it.keptComposed && designer == null } ?: kept.document)?.takeIf { it in if (second == null) state.documentsIn(null) else state.documentsIn(null, second) }
    // One that carries something of its own over another's tab goes on with that behind it ([com.isycat.editormodule.ui.DocumentTabs]).
    val carrier = LocalCarryHere.current?.carrier?.takeIf { it !== front && it in if (second == null) state.documentsIn(torn) else state.documentsIn(torn, second) }
    val keptShown = !covered && front != null && designer == null && front === kept.document
    val middle = state.middle.takeIf { torn == null && second != true && front == null }
    // Come forward, it has the editing keys, until a press elsewhere takes them.
    androidx.compose.runtime.LaunchedEffect(front) { state.keysToFront = true }
    androidx.compose.ui.layout.Layout(
        content = {
            // Kept behind, nothing of it is told to the semantics: not to a screen reader, not to a test.
            OneShown(listOfNotNull(carrier?.takeIf { torn == null && it.keptComposed }, kept.document).distinct(), kept.document.takeIf { keptShown }, Modifier.fillMaxSize(), behind = carrier) { document ->
                DocumentShown(keptShown && document === kept.document) {
                    PanelPlacesKept(state, document.editor) { CarriesToTabs(document) { AsksOver(document) { document.Content(Modifier.fillMaxSize()) } } }
                }
            }
            Box(Modifier.fillMaxSize()) {
                if (front == null && middle == null) start()
                // Covered, one that does not keep itself composed goes, as with any other tab in front.
                val here = front.takeIf { !keptShown && !covered }
                OneShown(listOfNotNull(carrier?.takeIf { torn != null || !it.keptComposed }, here), here, Modifier.fillMaxSize(), behind = carrier) { document ->
                    DocumentShown(document === here && LocalDocumentShown.current) {
                        PanelPlacesKept(state, document.editor) {
                            CarriesToTabs(document) {
                                AsksOver(document) {
                                    if (designer != null && document === front) designer.panel.Content(state.designPlaceOf(document), Modifier.fillMaxSize()) else document.Content(Modifier.fillMaxSize())
                                }
                            }
                        }
                    }
                }
            }
            val docked = if (torn == null && second != true) state.docks.tabs.getValue(com.isycat.editormodule.host.Dock.CENTER).filter { it === middle || panels.keeps(it) } else emptyList()
            OneShown(docked, middle, Modifier.fillMaxSize()) { panel -> AsksOver(panel, panel === middle && LocalDocumentShown.current) { panels.Content(panel) } }
            Box { if (front != null && !covered && state.docks.designs(front)) DesignChoice(state, front) }
        },
        modifier = Modifier.fillMaxSize().pressesGiveKeys(state, toFront = true),
    ) { screens, constraints ->
        val showing = if (keptShown) 0 else if (middle != null) 2 else 1
        val carrying = if (carrier == null) null else if (torn == null && carrier.keptComposed) 0 else 1
        val under = carrying?.takeIf { it != showing }?.let { screens[it].measure(constraints) }
        val shown = screens[showing].measure(constraints)
        val choice = screens[3].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val top = front?.let { designer?.panel?.designTop(state.designPlaceOf(it)) } ?: 0.dp
        layout(constraints.maxWidth, constraints.maxHeight) {
            under?.place(0, 0)
            shown.place(0, 0)
            choice.place(constraints.maxWidth - choice.width - CHOICE_INSET.roundToPx(), (top + CHOICE_INSET).roundToPx())
        }
    }
}

/** [content] of [document], which can carry something of its own to the window's other tabs; gone, it carries nothing any more. */
@Composable
private fun CarriesToTabs(document: EditorDocument, content: @Composable () -> Unit) {
    val carry = LocalCarryHere.current
    val tabs = remember(carry, document) { carry?.tabsFor(document) }
    androidx.compose.runtime.DisposableEffect(tabs) { onDispose { tabs?.left() } }
    CompositionLocalProvider(LocalDocumentTabs provides tabs, content = content)
}

/** How far the choice between design and code stands from the right and top of what it is over. */
private val CHOICE_INSET = 16.dp

/** The choice of whether [document], which a panel designs ([com.isycat.editormodule.extension.EditorPanel.designs]), shows in design or as its code. */
@Composable
private fun DesignChoice(state: HostDocuments, document: EditorDocument) = ViewSwitch(
    listOf(
        Choice(true, "Design".loc, tip = "Edit what it makes as it looks".loc),
        Choice(false, "Code".loc, tip = "Edit it as it is written".loc),
    ),
    state.docks.designerOf(document) != null, { state.docks.design(document, it) },
)

/**
 * A press here says where the editing keys go ([HostDocuments.keysToFront]): to the document in front for a press in
 * its area, from it for one elsewhere in the window. Heard before what is pressed hears it, the window's whole content
 * first and the document's area, inside it, after, so the nearer has the last word. The window's search box and menu
 * leave the keys where they were ([pressesLeaveKeys]).
 */
internal fun Modifier.pressesGiveKeys(state: HostDocuments, toFront: Boolean, before: KeysBeforePress? = null): Modifier = pointerInput(state, toFront) {
    awaitPointerEventScope {
        while (true) {
            if (awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).type == androidx.compose.ui.input.pointer.PointerEventType.Press) {
                before?.toFront = state.keysToFront
                state.keysToFront = toFront
                // A press anywhere lets the panel stepping Back and Forward go, before the panel pressed in takes them.
                if (!toFront) toolkit.ui.BackForwardFocus.letGo()
            }
        }
    }
}

/** Whether the document in front had the editing keys as the press now heard began, in the window it is in ([pressesLeaveKeys]). */
internal class KeysBeforePress {
    var toFront = true
}

/** The window's [KeysBeforePress], which its whole content's [pressesGiveKeys] keeps; null outside a window's screen. */
internal val LocalKeysBeforePress = androidx.compose.runtime.staticCompositionLocalOf<KeysBeforePress?> { null }

/** Once a key pressed on a notice's button has put the notice away, and the button that had the keyboard with it, the view has it again, or the question it now [asks]. */
@Composable
private fun Modifier.keysGoBack(asks: () -> Boolean): Modifier {
    val areas = LocalAreas.current ?: return this
    var gone by remember { mutableStateOf(0) }
    val pressed = remember { booleanArrayOf(false) }
    androidx.compose.runtime.LaunchedEffect(gone) { if (gone > 0 && !asks()) areas.backToView() }
    return onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown) pressed[0] = true
        false
    }.onSizeChanged {
        if (it.height > 0) return@onSizeChanged
        if (pressed[0]) gone++
        pressed[0] = false
    }
}

/**
 * A press here, in the window's bar or on a notice, leaves the editing keys where they were: what it opens, quick search
 * or the menu, is put away again, as the notice is, and the person goes on where they were.
 */
@Composable
internal fun Modifier.pressesLeaveKeys(state: HostDocuments): Modifier {
    val before = LocalKeysBeforePress.current ?: return this
    return pointerInput(state, before) {
        awaitPointerEventScope {
            while (true) {
                if (awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).type == androidx.compose.ui.input.pointer.PointerEventType.Press) state.keysToFront = before.toFront
            }
        }
    }
}

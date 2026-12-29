package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.AnnotatedString
import com.isycat.compose.ditto.TabSet
import com.isycat.compose.ditto.TitleBar
import com.isycat.compose.ditto.TitleMenu
import com.isycat.editormodule.Command
import com.isycat.editormodule.host.keepsKeyboard
import toolkit.appshell.keys.Keymap
import toolkit.appshell.keys.chordOf
import toolkit.text.loc
import toolkit.ui.InterfaceLook
import toolkit.ui.LocalAppIcon
import toolkit.ui.LocalCommandFailures
import toolkit.ui.MenuItem
import toolkit.ui.QuickSearchLayer
import toolkit.ui.SearchBar
import toolkit.ui.SearchKind
import toolkit.ui.SearchResult
import toolkit.ui.Theme
import toolkit.ui.WindowControls
import toolkit.ui.inDitto
import toolkit.ui.keyCaps
import toolkit.ui.leavesKeyboard
import toolkit.ui.rememberTitleWindow
import toolkit.ui.runCommand
import toolkit.ui.titleHistory

/**
 * What is open of a [StartTitleBar], and its keys: the program hands each key pressed in its window to [key], from the
 * window's own hook (`AppWindow(onPreviewKeyEvent = bar::key)`) or, on native, [routesKeys] around all the window holds.
 */
@Stable
class StartBar {
    internal var searching: Boolean by mutableStateOf(false)
    internal var menuOpen: Boolean by mutableStateOf(false)
    internal var keys: (KeyEvent) -> Boolean = { false }

    /** Opens quick search. */
    fun search() {
        menuOpen = false
        searching = true
    }

    /**
     * Takes [event] where it is one of the bar's: quick search's keys, New's, and those the menu's rows name. True where
     * it did. None does while the program opens something.
     */
    fun key(event: KeyEvent): Boolean = keys(event)
}

/** Hands [bar] every key pressed in the window this is around all of, also while nothing in it has the keyboard, as after a dialog has closed. */
fun Modifier.routesKeys(bar: StartBar): Modifier = onPreviewKeyEvent(bar::key).keepsKeyboard()

/** The [StartBar] of the window this is composed in. */
@Composable
fun rememberStartBar(): StartBar = remember { StartBar() }

/**
 * The title bar of a program's window that opens before anything is open in it, as a project browser: the same bar
 * [EditorWindow] draws, with the program's [mark] and [name], its [menu], + where [onNew] is given, quick search, undo and
 * redo with nothing in them, and the window's buttons where its caption came off ([controls]). For a window without
 * [com.isycat.editormodule.host.HostDocuments]; one that has them has its bar from [EditorWindow].
 *
 * It goes across the top of the window, over what the program shows, within its theme. [bar] has its keys.
 */
@Composable
fun StartTitleBar(
    name: String,
    bar: StartBar,
    /** Tells which keys act and how they are written, the person's own among them. */
    keymap: Keymap<*>,
    /** What the program can do here: New, Open, Recent, Preferences, About, Quit. Read as it opens. */
    menu: () -> List<MenuItem>,
    /** What the window's X does. */
    onClose: () -> Unit,
    /** The window's, from [OwnWindow.controls] or `rememberWindowControls`; null where the system keeps its own caption. */
    controls: WindowControls?,
    modifier: Modifier = Modifier,
    mark: Painter? = LocalAppIcon.current,
    /** The colour of a [mark] that has none of its own. */
    markTint: Color = Color.Unspecified,
    /** What the + does, and New's keys; no + where null. */
    onNew: (() -> Unit)? = null,
    /** Whether the program has a start tab ([com.isycat.editormodule.host.EditorProgram.startTab]), which is then in front: this is the start. */
    startTab: Boolean = true,
    /** What quick search finds beside the menu's rows, as the projects opened lately. */
    found: () -> List<SearchResult> = { emptyList() },
    /** What that is, in quick search's empty field. */
    finds: String = FINDS.loc,
    /** Whether the window's buttons stand as far apart as Windows spaces its own ([toolkit.appshell.InterfaceSettings.wideWindowButtons]). */
    wideWindowButtons: Boolean = false,
    /** While the program opens what was chosen: the window can be moved, put away and closed, and nothing else in the bar acts. */
    waiting: Boolean = false,
) {
    val failures = LocalCommandFailures.current
    SideEffect {
        bar.keys = keys@{ event ->
            if (waiting || event.type != KeyEventType.KeyDown) return@keys false
            val chord = chordOf(event) ?: return@keys false
            when {
                chord in keymap.chords(Command.QUICK_SEARCH) -> if (bar.searching) bar.searching = false else bar.search()
                bar.searching || bar.menuOpen -> return@keys false
                onNew != null && chord in keymap.chords(Command.NEW) -> onNew()
                else -> {
                    val named = keymap.text(chord)
                    val row = rows(menu()).firstOrNull { (item) -> item.enabled && item.shortcut == named }?.first ?: return@keys false
                    runCommand(row.label, failures, row.action)
                }
            }
            true
        }
    }
    TitleBar(
        AnnotatedString(name), modifier, mark, markTint,
        window = if (controls == null) null else rememberTitleWindow(controls, wideWindowButtons, onClose),
        menu = { menu().inDitto(failures) },
        menuState = TitleMenu(bar.menuOpen, { bar.menuOpen = it }, tag = HOST_MENU_TAG),
        onHome = if (startTab) ({}) else null, atHome = true,
        tabs = if (onNew == null) null else TabSet(emptyList(), null, onFront = {}, onAdd = onNew, look = InterfaceLook.tabs, ground = Theme.colors.window),
        onSearch = if (SearchBar.shown) bar::search else null, searchKeys = keyCaps(keymap.label(Command.QUICK_SEARCH)),
        history = titleHistory(null, keymap.label(Command.UNDO), keymap.label(Command.REDO), onUndo = {}, onRedo = {}),
        waiting = waiting,
        doors = Modifier.leavesKeyboard(),
    )
    if (bar.searching && !waiting) QuickSearchLayer(
        {
            rows(menu()).map { (item, within) ->
                SearchResult(item.searchAs ?: item.label.orEmpty(), within ?: name, SearchKind.COMMAND, item.icon, item.shortcut, item.enabled, run = item.action)
            } + found()
        },
        failures, finds = finds,
        // Its own key pressed again puts it away, where the window's keys come through Compose.
        onPreviewKey = bar::key,
        onDismiss = { bar.searching = false },
    )
}

/** The rows of [menu] that do something, those of its submenus too, each with the name of the submenu it is in. */
private fun rows(menu: List<MenuItem>, within: String? = null): List<Pair<MenuItem, String?>> = menu.flatMap { item ->
    when {
        item.label == null || item.header -> emptyList()
        !item.children.isNullOrEmpty() -> rows(item.children.orEmpty(), item.label)
        else -> listOf(item to within)
    }
}

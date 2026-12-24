package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import toolkit.text.loc
import toolkit.ui.model.UndoStack

/** A document an app shows in a tab of its own: its name, its icon, its unsaved mark, its undo, and what it shows. */
interface ShellDocument {
    val title: String

    /** Its tab's icon; the app's where null. */
    val icon: ImageVector? get() = null

    /** Whether it has changes its file does not hold. */
    val dirty: Boolean

    val undo: UndoStack

    /**
     * Its own commands, made as the menu opens: what makes something of the whole document or brings something into
     * it (an export). They stand behind the hamburger under its name and quick search finds them
     * (docs/ux-standards.md W7), never as buttons in its panes.
     */
    fun commands(): List<MenuItem> = emptyList()

    @Composable
    fun Content(modifier: Modifier)

    /** Lets go of what it holds (its sound, its threads) as its tab closes. */
    fun close()
}

/**
 * The documents an app's page holds, as a desktop app's window holds its own: those
 * open, in their tabs' order, the one in [front] (none shows the app's start), and what went wrong last ([problem]).
 * Closing one with changes not saved asks first ([confirm]).
 */
class ShellState<D : ShellDocument>(private val confirm: (question: String) -> Boolean) {
    val documents = mutableStateListOf<D>()

    var front: D? by mutableStateOf(null)

    var problem: String? by mutableStateOf(null)

    /** What was just done that the person should know, as a link copied; put away as the problem is. */
    var notice: String? by mutableStateOf(null)

    var menuOpen: Boolean by mutableStateOf(false)

    /** Whether quick search is open, over the page, finding the app's commands. */
    var searching: Boolean by mutableStateOf(false)

    /** Whether any document has changes not saved. */
    val unsaved: Boolean get() = documents.any { it.dirty }

    /** Brings [document] forward, its tab added after the others' where it has none. */
    fun show(document: D) {
        if (documents.none { it === document }) documents += document
        front = document
    }

    /** Shows the app's start: what begins a new document, and what opens one. */
    fun showStart() {
        front = null
    }

    /** Closes [document], asking first where it has changes not saved; whether it closed. */
    fun close(document: D): Boolean {
        if (document.dirty && !confirm("{document} has changes not saved. Close it and lose them?".loc("document" to document.title))) return false
        val at = documents.indexOfFirst { it === document }
        if (at < 0) return true
        documents.removeAt(at)
        document.close()
        if (front === document) front = documents.getOrNull(at.coerceAtMost(documents.size - 1))
        return true
    }
}

/**
 * An app's page as its desktop window shows it: the tab bar (the [menu] behind its hamburger, the start tab, a tab for
 * each document with its unsaved mark, [actions], quick search's box and the front document's undo and redo), and
 * below it the document in front, or the app's [start]; across its top, what went wrong last, until it is put away.
 * [undoKeys] and [redoKeys] name the keys undo and redo take, [searchKeys] those that open quick search
 * ([ShellState.searching]), which finds the [menu]'s commands as the desktop app's finds its own.
 */
@Composable
fun <D : ShellDocument> AppShell(
    state: ShellState<D>,
    appIcon: ImageVector,
    menu: List<MenuItem>,
    undoKeys: String?,
    redoKeys: String?,
    searchKeys: String?,
    modifier: Modifier = Modifier,
    /** What quick search says its commands are from: the app's name. */
    appName: String = "",
    startTip: String = "Start: a new document, or one to open".loc,
    /**
     * Documents drawn once, unseen, before the app shows (then closed), so that what a document's first frame stops to
     * make is made then: one of each kind the app opens, as a new one opens.
     */
    warmWith: () -> List<D> = { emptyList() },
    actions: @Composable RowScope.() -> Unit = {},
    start: @Composable () -> Unit,
) {
    val front = state.front
    var warming by remember { mutableStateOf(emptyList<D>()) }
    // The shell's first frames drawn, the documents to warm with drawn among them: a page showing the app shows it
    // now, rather than while it draws them.
    LaunchedEffect(Unit) {
        try {
            warming = runCatching(warmWith).getOrElse { emptyList() }
            repeat(2) { withFrameNanos {} }
            val drawn = warming
            warming = emptyList()
            drawn.forEach { runCatching { it.close() } }
            // What the warming left to do (letting go of what it made) done unseen too.
            steadyFrames()
        } finally {
            // Whatever ends the warming, the documents it drew let go and the app shown.
            warming.forEach { runCatching { it.close() } }
            shellDrawn()
        }
    }
    Column(modifier.fillMaxSize().background(Theme.colors.window)) {
        TabBar(
            menu = {
                Box {
                    IconButton(Icons.Menu, "The menu: new, open, save and close".loc, Modifier.leavesKeyboard(), selected = state.menuOpen, size = 30.dp) { state.menuOpen = !state.menuOpen }
                    if (state.menuOpen) PopupMenu(withCommands(menu, front), onDismiss = { state.menuOpen = false }, below = true)
                }
            },
            tabs = {
                for (document in state.documents) key(document) {
                    BarTab(
                        document.title, document.icon ?: appIcon, front === document, document.title,
                        dirty = document.dirty, onClose = { state.close(document) },
                    ) { state.show(document) }
                }
            },
            actions = {
                actions()
                if (SearchBar.shown) {
                    SearchPill(searchKeys, hidden = state.searching) { state.searching = true }
                    Spacer(Modifier.width(6.dp))
                }
                // The buttons follow the front document's edits, as its tab's mark does.
                front?.dirty
                UndoRedoButtons(front?.undo, undoKeys, redoKeys, onUndo = { front?.undo?.undo() }, onRedo = { front?.undo?.redo() })
            },
            startTab = StartTab(startTip, shown = front == null) { state.showStart() },
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            for (document in warming) key(document) { document.Content(Modifier.fillMaxSize()) }
            // Each document in a composition of its own: what it remembers is its own, never the document shown before it.
            if (front != null) key(front) { front.Content(Modifier.fillMaxSize()) } else start()
            state.problem?.let { problem -> ProblemBar(problem, Modifier.align(Alignment.TopCenter)) { state.problem = null } }
                ?: state.notice?.let { notice -> ProblemBar(notice, Modifier.align(Alignment.TopCenter), icon = Icons.Check) { state.notice = null } }
        }
    }
    if (state.searching) {
        QuickSearchLayer({ menuSearchables(withCommands(menu, front), appName) }, failures = null, onDismiss = { state.searching = false })
    }
}

/** The app's [menu], then the [front] document's own commands under its name, where it has any. */
fun withCommands(menu: List<MenuItem>, front: ShellDocument?): List<MenuItem> {
    val own = front?.commands().orEmpty()
    return if (own.isEmpty()) menu else menu + MenuItem.SEPARATOR + MenuItem.heading(front!!.title, front.icon) + own
}

/** The frames in a row, each at most [STEADY_FRAME_NANOS] after the last, that say the shell is drawing steadily. */
private const val STEADY_FRAMES = 3
private const val STEADY_FRAME_NANOS = 34_000_000L

/** The longest the shell waits for steady frames before it is shown all the same. */
private const val MOST_SETTLING_NANOS = 3_000_000_000L

/** Returns once frames come steadily, or have not for [MOST_SETTLING_NANOS]. */
private suspend fun steadyFrames() {
    val begun = withFrameNanos { it }
    var last = begun
    var steady = 0
    while (steady < STEADY_FRAMES && last - begun < MOST_SETTLING_NANOS) {
        val now = withFrameNanos { it }
        steady = if (now - last <= STEADY_FRAME_NANOS) steady + 1 else 0
        last = now
    }
}

/** What the platform does once an app's shell has drawn its first frames: a page shows the app ([showWebApp]). */
internal var shellDrawn: () -> Unit = {}

/**
 * Says the app is drawn once its first frames come steadily, for a page to take its loading note away ([showWebApp]): in
 * the content of an app whose shell is its own, once. [AppShell] says so itself.
 */
@Composable
fun AppDrawn() = LaunchedEffect(Unit) {
    try {
        steadyFrames()
    } finally {
        shellDrawn()
    }
}

/**
 * What quick search finds in an app's [menu]: its commands, a submenu's by their own names said to be from it, as the
 * desktop app's quick search finds them, from [app].
 */
fun menuSearchables(menu: List<MenuItem>, app: String): List<SearchResult> = buildList {
    for (item in menu) {
        val label = item.label ?: continue
        val children = item.children
        if (children == null) {
            add(SearchResult((item.searchAs ?: label).removeSuffix("…"), app, SearchKind.COMMAND, item.icon, item.shortcut, item.enabled, run = item.action))
            continue
        }
        for (child in children) {
            val name = child.searchAs ?: child.label ?: continue
            add(SearchResult(name.removeSuffix("…"), "$app › $label", SearchKind.COMMAND, child.icon ?: item.icon, enabled = child.enabled, run = child.action))
        }
    }
}

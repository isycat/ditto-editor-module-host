package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import toolkit.text.SourceText
import toolkit.text.loc

// Quick search, as every app has it: what it finds and how it ranks it, the panel that shows it, the box in
// the tab bar that opens it, and the panel as a layer of the app's own window where it has no window of its own.

/** What quick search finds, in the order it ranks them when they match equally well. */
enum class SearchKind(val label: SourceText) { COMMAND("Command"), ENTITY("Entity"), ASSET("Asset") }

/** One thing quick search finds, and what choosing it does. */
class SearchResult(
    val title: String,
    /** Where it lives: a command's menu, an entity's parents, an asset's directory. */
    val detail: String,
    val kind: SearchKind,
    val icon: ImageVector?,
    val shortcut: String? = null,
    val enabled: Boolean = true,
    /** What choosing it does, as the footer says of Enter: "runs" a command, "selects" an entity, "opens" an environment. */
    val verb: String = "runs".loc(context = "what Enter does to a command"),
    /** What it is, as its row's last column says: "Command", "Entity", or an asset's kind, "Environment". */
    val what: String = kind.label.loc,
    /**
     * Whether it is an action of what is in front, as the tab's or the chosen tool's own: listed first with nothing
     * typed, and ranked a little above an equal match otherwise.
     */
    val local: Boolean = false,
    val run: () -> Unit,
)

/**
 * How well [query] matches [text], higher better, or null when it does not. Every letter of the query must appear in
 * the text in order; one unbroken run scores best, at the start of the text or of a word better still, and shorter
 * texts rank above longer ones.
 */
fun matchScore(query: String, text: String): Int? {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return 0
    val t = text.lowercase()
    fun wordStart(i: Int) = i == 0 || !t[i - 1].isLetterOrDigit()
    val run = t.indexOf(q)
    if (run >= 0) return RUN + (if (run == 0) START else if (wordStart(run)) WORD else 0) - run - t.length
    var score = 0
    var from = 0
    var previous = -2
    for (c in q) {
        if (c.isWhitespace()) continue
        val at = t.indexOf(c, from)
        if (at < 0) return null
        score += when {
            at == previous + 1 -> 8
            wordStart(at) -> 6
            else -> 1
        }
        previous = at
        from = at + 1
    }
    return score - t.length
}

/**
 * Where in [text] the letters of [query] were found, as [matchScore] finds them, so a result can show why it
 * matched: the unbroken run when there is one, otherwise each letter where it first follows the one before.
 */
fun matchPositions(query: String, text: String): List<Int> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    val t = text.lowercase()
    val run = t.indexOf(q)
    if (run >= 0) return (run until run + q.length).filter { !t[it].isWhitespace() }
    val found = ArrayList<Int>()
    var from = 0
    for (c in q) {
        if (c.isWhitespace()) continue
        val at = t.indexOf(c, from)
        if (at < 0) return emptyList()
        found += at
        from = at + 1
    }
    return found
}

/**
 * The candidates matching [query] that can run now, best first, then commands before entities before assets, at most
 * [limit]; one that cannot ([SearchResult.enabled] false) is not listed, nothing greyed (docs/ux-standards.md K10). What is
 * in front's own actions ([SearchResult.local]) come first with nothing typed, and gain [LOCAL] otherwise: above an
 * equal match, never above a better kind of match.
 */
fun search(all: List<SearchResult>, query: String, limit: Int = 60): List<SearchResult> {
    val candidates = all.filter { it.enabled }
    if (query.isBlank()) return candidates.filter { it.kind == SearchKind.COMMAND }.sortedByDescending { it.local }.take(limit)
    return candidates.mapNotNull { candidate -> matchScore(query, candidate.title)?.let { candidate to it + if (candidate.local) LOCAL else 0 } }
        .sortedWith(compareByDescending<Pair<SearchResult, Int>> { it.second }.thenBy { it.first.kind.ordinal })
        .take(limit)
        .map { it.first }
}

/**
 * Quick search's query and the result chosen among what it finds, apart from the window that shows them: the window's
 * key handler is set once, as the window is made, and acts through this on whatever is shown at the time.
 */
class QuickSearchState(private val candidates: List<SearchResult>, initialQuery: String = "") {
    /** What the person has typed. */
    var query by mutableStateOf(initialQuery)
        private set

    /** Where the chosen result is in [results]: Enter runs it. */
    var chosen by mutableIntStateOf(0)
        private set

    /** What [query] finds, best first. */
    val results: List<SearchResult> by derivedStateOf { search(candidates, query) }

    /** The chosen result, if anything matches. */
    val choice: SearchResult? get() = results.getOrNull(chosen)

    /** Searches for [text] instead, choosing its best match. */
    fun type(text: String) {
        query = text
        chosen = 0
    }

    /** Chooses the result at [index], as pointing at it does. */
    fun choose(index: Int) {
        if (index in results.indices) chosen = index
    }

    /** Moves the choice [steps] results down, or up when negative, round from one end to the other. */
    fun move(steps: Int) {
        if (results.isNotEmpty()) chosen = ((chosen + steps) % results.size + results.size) % results.size
    }
}

/** What quick search finds besides commands, by default: the editor's entities and assets. */
const val QUICK_SEARCH_FINDS: SourceText = "entities and assets"

/**
 * Quick search as it shows: its field, as tall as the tab bar's box it stands in for and with as much room on every
 * side, its results, and what the keys do.
 */
@Composable
fun QuickSearchPanel(
    state: QuickSearchState,
    results: List<SearchResult>,
    list: androidx.compose.foundation.lazy.LazyListState,
    focus: FocusRequester,
    /** What it finds besides commands, as its field and footer say: the editor's entities and assets, the IDE's files. */
    finds: String = QUICK_SEARCH_FINDS.loc,
    choose: (SearchResult) -> Unit,
) {
    val colors = Theme.colors
    Column(Modifier.fillMaxSize().background(colors.panelRaised).border(1.dp, colors.borderStrong)) {
        SearchField(
            state.query, state::type,
            Modifier.fillMaxWidth().padding(QUICK_SEARCH_FIELD_MARGIN.dp).height(QUICK_SEARCH_FIELD_HEIGHT.dp).testTag(QUICK_SEARCH_FIELD_TAG),
            placeholder = "Search commands, {finds}".loc("finds" to finds), focusRequester = focus, large = true,
        )
        AutoFocus(focus)
        Separator()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (results.isEmpty()) {
                Label("Nothing matches “{query}”".loc("query" to state.query.trim()), Modifier.padding(14.dp), color = colors.textMuted)
            } else {
                LazyColumn(Modifier.fillMaxSize().middleButtonAutoScroll(list).padding(vertical = 4.dp), state = list) {
                    itemsIndexed(results) { index, result ->
                        ResultRow(result, state.query, index == state.chosen, onPoint = { state.choose(index) }) { choose(result) }
                    }
                }
            }
        }
        Separator()
        // What Enter does to the chosen result, as its kind has it.
        val enter = "Enter {verb}".loc("verb" to (state.choice?.verb ?: "runs".loc(context = "what Enter does to a command")))
        Label(
            if (state.query.isBlank()) "Type to find {finds} too · ↑ ↓ choose · {enter} · Esc closes".loc("finds" to finds, "enter" to enter)
            else "↑ ↓ choose · {enter} · Esc closes".loc("enter" to enter),
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = Theme.type.small, color = colors.textMuted,
        )
    }
}

@Composable
private fun ResultRow(result: SearchResult, query: String, chosen: Boolean, onPoint: () -> Unit, onClick: () -> Unit) {
    val colors = Theme.colors
    val hover = rememberHover()
    val hovered = hover.hovered
    LaunchedEffect(hovered) { if (hovered) onPoint() }
    Row(
        Modifier.fillMaxWidth().height(28.dp)
            .background(if (chosen) colors.selection else Color.Transparent)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, enabled = result.enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp)) {
            if (result.icon != null) Icon(result.icon, size = 14.dp, tint = if (chosen) colors.accent else colors.textSecondary)
        }
        // The letters the search matched stand out, so it is plain why each result is there.
        val matched = matchPositions(query, result.title)
        val title = buildAnnotatedString {
            append(result.title)
            markSigns(result.title)
            for (at in matched) addStyle(SpanStyle(color = colors.accent, fontWeight = FontWeight.SemiBold), at, at + 1)
        }
        BasicText(title, style = Theme.type.body.copy(color = if (result.enabled) colors.text else colors.textDisabled), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(10.dp))
        // On the chosen row's blue, the quieter grey would sink: details take the labels' grey there.
        val detail = if (chosen) colors.textSecondary else colors.textMuted
        Label(result.detail, Modifier.weight(1f), style = Theme.type.small, color = detail, maxLines = 1)
        if (result.shortcut != null) {
            Spacer(Modifier.width(10.dp))
            Label(result.shortcut, style = Theme.type.small, color = detail)
        }
        Spacer(Modifier.width(12.dp))
        Label(result.what, Modifier.width(76.dp), style = Theme.type.small, color = detail, maxLines = 1)
    }
}

/**
 * Whether windows show the search bar ([SearchPill]) in their title bars, as the person's interface settings say
 * (toolkit.appshell.InterfaceSettings, which every program shares): shown unless turned off. Its keys search either way.
 */
object SearchBar {
    var shown: Boolean by toolkit.text.processStateOf(true)
}

/**
 * Where quick search waits in the tab bar, saying how to reach it from anywhere ([keys]); [hidden] while quick search
 * is open, which keeps its room so nothing in the bar moves. Open, quick search stands in the middle of the window.
 */
@Composable
fun SearchPill(keys: String?, modifier: Modifier = Modifier, hidden: Boolean = false, onClick: () -> Unit) {
    val colors = Theme.colors
    val hover = rememberHover()
    if (hidden) {
        Spacer(modifier.width(SEARCH_PILL_WIDTH).height(24.dp))
        return
    }
    Row(
        modifier.width(SEARCH_PILL_WIDTH).height(24.dp).clip(Shape)
            .background(if (hover.hovered) colors.fieldHover else colors.field)
            .border(1.dp, colors.border, Shape)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onClick)
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Search, size = 12.dp, tint = colors.textMuted)
        Spacer(Modifier.width(6.dp))
        Label("Search".loc, Modifier.weight(1f), style = Theme.type.small, color = colors.textMuted, maxLines = 1)
        keys?.let {
            Spacer(Modifier.width(8.dp))
            Label(it, style = Theme.type.small, color = colors.textMuted, maxLines = 1)
        }
    }
}

/** How wide the tab bar's search box is. */
private val SEARCH_PILL_WIDTH = 250.dp

/**
 * What quick search's keys do to [state]: Escape puts it away ([dismiss]), Up and Down choose, Enter runs the chosen
 * result ([choose]); whether the key was one of those.
 */
fun quickSearchKeys(state: QuickSearchState, event: KeyEvent, dismiss: () -> Unit, choose: (SearchResult) -> Unit): Boolean =
    if (event.type != KeyEventType.KeyDown) {
        false
    } else {
        when (event.key) {
            Key.Escape -> true.also { dismiss() }
            Key.DirectionDown -> true.also { state.move(1) }
            Key.DirectionUp -> true.also { state.move(-1) }
            Key.Enter, Key.NumPadEnter -> true.also { state.choice?.let(choose) }
            else -> false
        }
    }

/**
 * Quick search as a layer of the app's own window, where it has no window of its own (a page, the one-window host):
 * in the middle of the window across and [QUICK_SEARCH_TOP] down it, finding what [found] lists. Choosing a result
 * runs it, saying through [failures] where it fails; Escape or a click elsewhere puts it away ([onDismiss]).
 */
@Composable
fun QuickSearchLayer(
    found: () -> List<SearchResult>,
    failures: CommandFailures?,
    initialQuery: String = "",
    /** The window's scale beyond the interface's size, as a desktop's display has it. */
    scale: Double = 1.0,
    /** What it finds besides commands ([QuickSearchPanel]). */
    finds: String = QUICK_SEARCH_FINDS.loc,
    onDismiss: () -> Unit,
) = QuickSearchLayer(found, failures, initialQuery, scale, finds, onPreviewKey = { false }, onDismiss = onDismiss)

/**
 * [QuickSearchLayer], where [onPreviewKey] sees each key quick search's own keys do not take, before its field does:
 * the window's keys that act whatever has the keyboard, where they reach the program through Compose.
 */
@Composable
fun QuickSearchLayer(
    found: () -> List<SearchResult>,
    failures: CommandFailures?,
    initialQuery: String = "",
    scale: Double = 1.0,
    finds: String = QUICK_SEARCH_FINDS.loc,
    onPreviewKey: (KeyEvent) -> Boolean,
    onDismiss: () -> Unit,
) {
    val state = remember { QuickSearchState(found(), initialQuery) }
    val results = state.results
    val rows = results.size.coerceIn(1, QUICK_SEARCH_MOST_ROWS)
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val dismiss = rememberUpdatedState(onDismiss)
    val size = LocalInterfaceSize.current
    fun choose(result: SearchResult) {
        if (!result.enabled) return
        dismiss.value()
        runCommand(result.title, failures, result.run)
    }
    KeepQuickSearchChoiceInView(state, results, list)
    val provider = remember(size, scale) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
                quickSearchPlace(windowSize, popupContentSize, size, scale)
        }
    }
    Popup(
        popupPositionProvider = provider,
        onDismissRequest = { dismiss.value() },
        properties = PopupProperties(focusable = true),
        onPreviewKeyEvent = { event -> quickSearchKeys(state, event, { dismiss.value() }, ::choose) || onPreviewKey(event) },
    ) {
        EditorTheme {
            Box(Modifier.size(QUICK_SEARCH_WIDTH.dp, (QUICK_SEARCH_OUTSIDE_ROWS + rows * QUICK_SEARCH_ROW).dp).clip(RoundedCornerShape(Metrics.radius))) {
                QuickSearchPanel(state, results, list, focus, finds) { choose(it) }
            }
        }
    }
}

/**
 * Where quick search [content] large stands in a window [window] large, in pixels, at the interface's [size] and the
 * window's [scale]: in the middle of it across and [QUICK_SEARCH_TOP] window units down from its top, wherever the tab
 * bar's box that opens it is.
 */
fun quickSearchPlace(window: IntSize, content: IntSize, size: Float, scale: Double = 1.0): IntOffset =
    IntOffset((window.width - content.width) / 2, (QUICK_SEARCH_TOP * size * scale).toInt())

/** Keeps quick search's chosen row in [list]'s view as the keys move through [results]. */
@Composable
fun KeepQuickSearchChoiceInView(state: QuickSearchState, results: List<SearchResult>, list: androidx.compose.foundation.lazy.LazyListState) {
    LaunchedEffect(state.chosen, results) {
        val chosen = state.chosen
        val visible = list.layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return@LaunchedEffect
        if (chosen < visible.first().index) list.scrollToItem(chosen)
        else if (chosen > visible.last().index) list.scrollToItem(maxOf(0, chosen - visible.size + 2))
    }
}

/** Quick search's width, its height at most, and how far below the window's top it opens, in window units. */
const val QUICK_SEARCH_WIDTH = 600
const val QUICK_SEARCH_HEIGHT = 470
const val QUICK_SEARCH_TOP = 240

/** The field's height, and the room round it, as much on every side. */
const val QUICK_SEARCH_FIELD_HEIGHT = 34
const val QUICK_SEARCH_FIELD_MARGIN = 10

/** What tells quick search's field apart, for tests to find it. */
const val QUICK_SEARCH_FIELD_TAG = "quick-search-field"

/** A result row's height, the most rows the window grows to hold, and the height of all but its rows. */
const val QUICK_SEARCH_ROW = 28
const val QUICK_SEARCH_MOST_ROWS = 14
const val QUICK_SEARCH_OUTSIDE_ROWS = 96

/** What an action of what is in front adds to its match: less than a match at a word's start gains over one inside a word. */
internal const val LOCAL = 50
private const val RUN = 1000
private const val START = 400
private const val WORD = 200
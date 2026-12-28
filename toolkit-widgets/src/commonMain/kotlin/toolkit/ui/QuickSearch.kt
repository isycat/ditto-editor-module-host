package toolkit.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.isycat.compose.ditto.QuickSearch
import com.isycat.compose.ditto.SearchItem
import toolkit.files.FilePath
import toolkit.text.SourceText
import toolkit.text.loc

// Quick search, as every app has it: what it finds, how it ranks it, and the layer of the app's window that shows it.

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
    /** What choosing it does, as the footer says of Enter: "run" a command, "select" an entity, "open" an environment. */
    val verb: String = "run".loc(context = "what Enter does to a command"),
    /** What it is, as its row's last column says: "Command", "Entity", or an asset's kind, "Environment". */
    val what: String = kind.label.loc,
    /**
     * Whether it is an action of what is in front, as the tab's or the chosen tool's own: listed first with nothing
     * typed, and ranked a little above an equal match otherwise.
     */
    val local: Boolean = false,
    /** The file it is, whose icon and colour are then the program's for such a file ([FileIcons]), else [icon]. */
    val file: FilePath? = null,
    /** Whether it may stand among the first with nothing typed: false for what nobody opens quick search for, as a step of the caret, which then comes last. */
    val leads: Boolean = true,
    val run: () -> Unit,
) {
    // Without file and leads, as modules built against 0.45.0 and older call it.
    @Deprecated("Kept for modules built against 0.45.0", level = DeprecationLevel.HIDDEN)
    constructor(
        title: String, detail: String, kind: SearchKind, icon: ImageVector?, shortcut: String? = null, enabled: Boolean = true,
        verb: String = "run".loc(context = "what Enter does to a command"), what: String = kind.label.loc, local: Boolean = false, run: () -> Unit,
    ) : this(title, detail, kind, icon, shortcut, enabled, verb, what, local, null, true, run)
}

/** What a kind of file is shown by in lists of files: its [icon], in [color], or in the list's own where that is not given. */
class FileIcon(val icon: ImageVector, val color: Color = Color.Unspecified)

/**
 * The icon and colour quick search shows a file by, of its kind, as the program's own list of files does, and the colour
 * of its document's icon on its tab: a program, or
 * the module that knows its files, sets [of] once as it starts. Null, for a file or by default, is the plain file's.
 */
object FileIcons {
    var of: (FilePath) -> FileIcon? by toolkit.text.processStateOf { null }
}

/**
 * How well [query] matches [text], higher better, or null when it does not. Every letter of the query must appear in
 * the text in order; one unbroken run scores best, at the start of the text or of a word better still, and shorter
 * texts rank above longer ones.
 */
fun matchScore(query: String, text: String): Int? {
    if (query.isBlank()) return 0
    val lower = text.lowercase().toCharArray()
    return Sought(query).score(lower, 0, lower.size).takeIf { it != NONE }
}

/**
 * The candidates matching [query] that can run now, best first, then commands before entities before assets, at most
 * [limit]; one that cannot ([SearchResult.enabled] false) is not listed, nothing greyed (docs/ux-standards.md K10). What is
 * in front's own actions ([SearchResult.local]) come first with nothing typed, those that do not lead
 * ([SearchResult.leads]) after everything, and gain [LOCAL] otherwise: above an equal match, never above a better kind of
 * match.
 */
fun search(all: List<SearchResult>, query: String, limit: Int = MOST_RESULTS): List<SearchResult> = SearchIndex(all).search(query, limit)

/** What quick search finds besides commands, by default: the editor's entities and assets. */
const val QUICK_SEARCH_FINDS: SourceText = "entities and assets"

/**
 * Whether windows show quick search's box in their title bars, as the person's interface settings say
 * (toolkit.appshell.InterfaceSettings, which every program shares): shown unless turned off. Its keys search either way.
 */
object SearchBar {
    var shown: Boolean by toolkit.text.processStateOf(true)
}

/**
 * Quick search (com.isycat.compose.ditto.QuickSearch) as a layer of the app's own window, finding what [found] lists
 * as [search] ranks it. Choosing a result runs it, saying through [failures] where it fails; Escape clears what is typed,
 * then puts it away, as a click elsewhere does ([onDismiss]).
 */
@Composable
fun QuickSearchLayer(
    found: () -> List<SearchResult>,
    failures: CommandFailures?,
    initialQuery: String = "",
    /** What it finds besides commands: the editor's entities and assets, the IDE's files. */
    finds: String = QUICK_SEARCH_FINDS.loc,
    /** Whether it shades the window behind it a little, as over text; a view stays as it is. */
    shades: Boolean = false,
    /**
     * Sees each key quick search's own keys do not take, before its field does: the window's keys that act whatever has
     * the keyboard, where they reach the program through Compose.
     */
    onPreviewKey: (KeyEvent) -> Boolean = { false },
    onDismiss: () -> Unit,
) {
    // Made as quick search opens, once for every letter typed.
    val index = remember { SearchIndex(found()) }
    val first = LocalLayerKeys.current
    Popup(
        popupPositionProvider = WholeWindow,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
        onPreviewKeyEvent = first,
    ) {
        EditorTheme {
            QuickSearch(
                { query -> index.search(query, MOST_RESULTS).map { it.inDitto(failures) } }, onDismiss, Modifier.typedIn(leaves = false, atOnce = true),
                placeholder = "Search commands, {finds}".loc("finds" to finds), shades = shades, query = initialQuery,
                nothing = { "Nothing matches “{query}”".loc("query" to it.trim()) }, tag = QUICK_SEARCH_FIELD_TAG, onPreviewKey = onPreviewKey,
            )
        }
    }
}

internal fun SearchResult.inDitto(failures: CommandFailures?): SearchItem {
    val ofKind = file?.let(FileIcons.of)
    return SearchItem(
        title, what, ofKind?.icon ?: icon, shortcut.orEmpty(), detail = detail, verb = verb, iconColor = ofKind?.color ?: Color.Unspecified,
    ) { runCommand(title, failures, run) }
}

/** What tells quick search's field apart, for tests to find it. */
const val QUICK_SEARCH_FIELD_TAG = "quick-search-field"

/** How many results quick search lists. */
private const val MOST_RESULTS = 60

/** What an action of what is in front adds to its match: less than a match at a word's start gains over one inside a word. */
internal const val LOCAL = 50
internal const val RUN = 1000
internal const val START = 400
internal const val WORD = 200
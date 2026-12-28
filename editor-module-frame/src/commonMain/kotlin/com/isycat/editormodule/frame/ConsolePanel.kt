package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Checkbox
import com.isycat.compose.ditto.Chip
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Looking
import com.isycat.compose.ditto.lookedAt
import com.isycat.editormodule.CodeLocation
import com.isycat.editormodule.Log
import toolkit.text.loc
import toolkit.ui.EmptyMessage
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.ListScrollbar
import toolkit.ui.SearchField
import toolkit.ui.Separator
import toolkit.ui.Theme
import toolkit.ui.Tip
import toolkit.ui.middleButtonAutoScroll
import toolkit.ui.rememberHover

/**
 * What a console shows of [log]: which levels, which words, and whether repeats are collapsed. A panel holds one and gives it to
 * both its top row ([ConsoleTopRow]) and its content ([ConsolePanel]).
 */
@Stable
class ConsoleView(val log: Log) {
    internal var showInfo by mutableStateOf(true)
    internal var showWarnings by mutableStateOf(true)
    internal var showErrors by mutableStateOf(true)
    internal var query by mutableStateOf("")
    internal var collapsed by mutableStateOf(false)

    /** Whether the filter's field is open where the row has no room for it at all times. */
    internal var filtering by mutableStateOf(false)
}

/**
 * The console: a program's messages, filtered by level and text, repeats collapsed if asked; the
 * chosen message shows whole beneath, with its details, such as a failure's stack, until a press anywhere else or Escape.
 */
@Composable
fun ConsolePanel(
    log: Log,
    modifier: Modifier = Modifier,
    /** Where in source code a message points, if anywhere, and what opens it there. */
    locate: (Log.Entry) -> CodeLocation? = { null },
    openCode: (CodeLocation) -> Unit = {},
    /** The code editor it opens in, for its hint; null opens files as the system does. */
    codeEditor: String? = null,
) {
    val view = remember(log) { ConsoleView(log) }
    Column(modifier.background(Theme.colors.panel)) {
        // In a narrow panel the filter and the bin go on a line of their own.
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), Arrangement.SpaceBetween, Arrangement.spacedBy(6.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) { ConsoleLevels(view) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchField(view.query, { view.query = it }, Modifier.width(FILTER), placeholder = "Filter".loc)
                ConsoleBin(log)
            }
        }
        ConsolePanel(view, Modifier.weight(1f).fillMaxWidth(), locate, openCode, codeEditor)
    }
}

/**
 * What a console is filtered and cleared with, for its panel's own top row ([com.isycat.editormodule.ui.EditorPanel.topRow]), over
 * the [ConsolePanel] of the same [view]. Where there is no room for the filter's field it is a button, which opens the field in
 * place of the levels; the field stays open for as long as it filters.
 */
@Composable
fun RowScope.ConsoleTopRow(view: ConsoleView) {
    BoxWithConstraints(Modifier.weight(1f)) {
        val wide = maxWidth >= FILTER_FITS
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (wide || !view.filtering && view.query.isEmpty()) {
                // Narrower than the levels, they scroll and the filter and the bin stay in reach.
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { ConsoleLevels(view) }
                if (wide) SearchField(view.query, { view.query = it }, Modifier.width(FILTER), placeholder = "Filter".loc)
                else IconButton(Icons.Search, "Filter".loc, size = Ditto.sizes.control) { view.filtering = true }
            } else {
                fun close() {
                    view.query = ""
                    view.filtering = false
                }
                SearchField(view.query, { view.query = it }, Modifier.weight(1f), placeholder = "Filter".loc, onEscape = ::close, autoFocus = view.filtering)
                IconButton(Icons.Close, "Close the filter".loc, size = Ditto.sizes.control) { close() }
            }
            ConsoleBin(view.log)
        }
    }
}

/** How wide the filter's field is in a row with room for it, and how wide such a row is. */
private val FILTER = 200.dp
private val FILTER_FITS = 600.dp

/** Which levels show, and whether repeats are collapsed. */
@Composable
private fun ConsoleLevels(view: ConsoleView) {
    fun count(level: Log.Level) = view.log.entries.count { it.level == level }
    LevelToggle(Log.Level.ERROR, count(Log.Level.ERROR), view.showErrors) { view.showErrors = it }
    LevelToggle(Log.Level.WARNING, count(Log.Level.WARNING), view.showWarnings) { view.showWarnings = it }
    LevelToggle(Log.Level.INFO, count(Log.Level.INFO), view.showInfo) { view.showInfo = it }
    Tip(if (view.collapsed) "Showing each message once, where it last happened: click to show every one".loc else "Show each message once, counting its repeats".loc) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(view.collapsed, { view.collapsed = it }, "Collapse".loc)
            Label("Collapse".loc, Modifier.clickable(null, indication = null) { view.collapsed = !view.collapsed }, style = Ditto.type.caption, color = Theme.colors.textMuted)
        }
    }
}

@Composable
private fun ConsoleBin(log: Log) = IconButton(Icons.Trash, "Clear the console".loc, size = Ditto.sizes.control) { log.clear() }

/** The messages of a console whose filters are elsewhere, as in its panel's top row ([ConsoleTopRow]). */
@Composable
fun ConsolePanel(
    view: ConsoleView,
    modifier: Modifier = Modifier,
    /** Where in source code a message points, if anywhere, and what opens it there. */
    locate: (Log.Entry) -> CodeLocation? = { null },
    openCode: (CodeLocation) -> Unit = {},
    /** The code editor it opens in, for its hint; null opens files as the system does. */
    codeEditor: String? = null,
) {
    var expanded by remember(view) { mutableStateOf<Log.Entry?>(null) }
    val collapsed = view.collapsed
    val query = view.query
    val entries = view.log.entries
    // Collapsed, a message is the same one wherever it showed, so choosing it survives its repeating.
    fun isExpanded(entry: Log.Entry) = expanded.let { it != null && (it === entry || collapsed && it.level == entry.level && it.message == entry.message) }
    val shown = (if (collapsed) Log.collapse(entries) else entries).filter { entry ->
        when (entry.level) {
            Log.Level.INFO -> view.showInfo
            Log.Level.WARNING -> view.showWarnings
            Log.Level.ERROR -> view.showErrors
        } && (query.isBlank() || entry.message.contains(query.trim(), ignoreCase = true))
    }
    val list = rememberLazyListState()
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(list) {
        // The newest message stays in view, however many come at once, until the person scrolls away from it: messages
        // alone make the list longer below what shows and move nothing. While a button is held on the list it stays put:
        // a row that moved away under the pointer would lose its click.
        var following = true
        var left = 0 to 0
        fun position() = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
        snapshotFlow { Triple(position(), list.canScrollForward, list.layoutInfo.totalItemsCount to held) }.collect { (position, below, rest) ->
            val (count, still) = rest
            if (!below) following = true
            else if (position != left) following = false
            if (following && below && !still) {
                // This can be told in the middle of a layout, when a list can't be moved: the next frame can.
                withFrameNanos {}
                // Moved or pressed meanwhile: that is told next, with where it was still in [left].
                if (held || position() != position) return@collect
                list.scrollToItem(count - 1)
            }
            left = position()
        }
    }
    Looking(expanded != null, { expanded = null }, modifier) {
        Column(Modifier.background(Theme.colors.panel)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (shown.isEmpty()) EmptyMessage(if (entries.isEmpty()) "Nothing to report.".loc else "No messages match the filters.".loc, Modifier.fillMaxSize())
                LazyColumn(Modifier.fillMaxSize().whileHeld { held = it }.middleButtonAutoScroll(list), state = list, verticalArrangement = Arrangement.spacedBy(PIECES_APART)) {
                    itemsIndexed(shown) { index, entry ->
                        val location = remember(entry) { locate(entry) }
                        EntryRow(entry, piece(index == 0, index == shown.lastIndex, isExpanded(entry)), isExpanded(entry), location, codeEditor, { location?.let(openCode) }) {
                            expanded = if (isExpanded(entry)) null else entry
                        }
                    }
                }
                ListScrollbar(list)
            }
            // The chosen message whole, however long, and what came with it, to read and copy.
            val chosen = expanded?.let { choice -> shown.lastOrNull { isExpanded(it) } ?: choice }
            if (chosen != null) {
                val scroll = rememberScrollState()
                Separator()
                SelectionContainer {
                    Column(Modifier.fillMaxWidth().heightIn(max = 200.dp).lookedAt().middleButtonAutoScroll(scroll).verticalScroll(scroll).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(2.dp)) {
                        Label(chosen.message, style = Theme.type.mono, color = Theme.colors.text, maxLines = Int.MAX_VALUE)
                        chosen.detail?.let { Label(it, style = Theme.type.mono, color = Theme.colors.textMuted, maxLines = Int.MAX_VALUE) }
                    }
                }
            }
        }
    }
}

/** Tells [held] as a pointer is pressed on this and as none is any more, whatever else takes its presses. */
private fun Modifier.whileHeld(held: (Boolean) -> Unit): Modifier = pointerInput(Unit) {
    try {
        awaitPointerEventScope {
            while (true) held(awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed })
        }
    } finally {
        held(false)
    }
}

/** How far apart the pieces of a list are ([piece]). */
internal val PIECES_APART = 2.dp

/** The ground of a list's row, as a piece of the design's lists: 12 round at the list's two ends and all round the chosen one, 4 between. */
internal fun piece(first: Boolean, last: Boolean, chosen: Boolean): Shape {
    val top = if (first || chosen) 12.dp else 4.dp
    val foot = if (last || chosen) 12.dp else 4.dp
    return RoundedCornerShape(top, top, foot, foot)
}

/**
 * A message's row: a click shows its detail; a message pointing into source code opens there on a double-click, or
 * from the button that shows while the pointer is on the row. Drawn as an ItemList's pieces are, which draws all it has
 * at once and so can't hold a log's thousands.
 */
@Composable
private fun EntryRow(
    entry: Log.Entry,
    shape: Shape,
    chosen: Boolean,
    location: CodeLocation?,
    codeEditor: String?,
    onOpen: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = Ditto.colors
    val hover = rememberHover()
    val (icon, tint) = when (entry.level) {
        Log.Level.INFO -> Icons.Info to colors.tertiary
        Log.Level.WARNING -> Icons.Warning to Theme.colors.warning
        Log.Level.ERROR -> Icons.Error to Theme.colors.error
    }
    val ground = if (chosen) colors.secondaryContainer else Ditto.raised
    Box(
        Modifier.fillMaxWidth().height(Ditto.sizes.item).lookedAt().background(ground, shape).clip(shape).background(if (hover.hovered) colors.stateHover else Color.Transparent)
            .hoverable(hover.source).combinedClickable(hover.source, indication = null, onDoubleClick = if (location != null) onOpen else null, onClick = onClick),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(icon, tint = tint, size = 14.dp)
            Label(timeOfDay(entry.time), Modifier.widthIn(min = 64.dp), style = Theme.type.body.copy(fontFeatureSettings = "tnum"), color = colors.onSurfaceVariant)
            Label(entry.message, Modifier.weight(1f), style = Theme.type.mono, color = if (chosen) colors.onSecondaryContainer else colors.onSurface)
            if (entry.count > 1) Label("× ${entry.count}", style = Ditto.type.caption.copy(fontFeatureSettings = "tnum"), color = colors.onSurfaceVariant)
        }
        // Pointed at, the button comes over the row's end, so the message keeps its width (W3).
        if (location != null && hover.hovered) {
            val where = "${location.file.name}:${location.line}"
            // The grounds are see-through: the panel's lies under them, or the message would show through.
            Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().background(Theme.colors.panel).background(ground).background(colors.stateHover).padding(start = 4.dp, end = 8.dp), Alignment.Center) {
                IconButton(Icons.Detach, if (codeEditor == null) "Open {place}  (double-click)".loc("place" to where) else "Open {place} in {editor}  (double-click)".loc("place" to where, "editor" to codeEditor), size = 24.dp, onClick = onOpen)
            }
        }
    }
}

/** Whether one level of message shows, ticked while it does, with how many there are; of the notes its tip says that. */
@Composable
private fun LevelToggle(level: Log.Level, count: Int, on: Boolean, onChange: (Boolean) -> Unit) {
    val (tip, what) = when (level) {
        Log.Level.INFO -> (if (on) "Showing information: click to hide them".loc else "Hiding information: click to show them".loc) to "information: {count}".loc("count" to count)
        Log.Level.WARNING -> (if (on) "Showing warnings: click to hide them".loc else "Hiding warnings: click to show them".loc) to "warnings: {count}".loc("count" to count)
        Log.Level.ERROR -> (if (on) "Showing errors: click to hide them".loc else "Hiding errors: click to show them".loc) to "errors: {count}".loc("count" to count)
    }
    val name = when (level) {
        Log.Level.INFO -> "Notes".loc
        Log.Level.WARNING -> "Warnings {count}".loc("count" to count)
        Log.Level.ERROR -> "Errors {count}".loc("count" to count)
    }
    Tip(if (level == Log.Level.INFO) "$tip ($count)" else tip) {
        Chip(name, on, onChange, Modifier.semantics { contentDescription = what }, icon = if (on) DittoIcons.Check else null)
    }
}

/** [millis] since 1970 as the time of day where the program runs, to the second: `14:03:27`. */
internal expect fun timeOfDay(millis: Long): String

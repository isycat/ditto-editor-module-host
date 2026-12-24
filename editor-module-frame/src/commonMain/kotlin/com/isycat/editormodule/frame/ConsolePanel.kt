package com.isycat.editormodule.frame

import toolkit.ui.middleButtonAutoScroll
import toolkit.text.loc
import toolkit.ui.EmptyMessage
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LabelledIconButton
import toolkit.ui.ListScrollbar
import toolkit.ui.SearchField
import toolkit.ui.Separator
import toolkit.ui.Shape
import toolkit.ui.Theme
import toolkit.ui.Tip
import toolkit.ui.rememberHover
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.CodeLocation
import com.isycat.editormodule.Log
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * The console: a program's messages, filtered by level and text, repeats collapsed if asked; the
 * chosen message shows whole beneath, with its details, such as a failure's stack.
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
    var showInfo by remember { mutableStateOf(true) }
    var showWarnings by remember { mutableStateOf(true) }
    var showErrors by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var collapsed by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf<Log.Entry?>(null) }
    val entries = log.entries
    // Collapsed, a message is the same one wherever it showed, so choosing it survives its repeating.
    fun isExpanded(entry: Log.Entry) = expanded.let { it != null && (it === entry || collapsed && it.level == entry.level && it.message == entry.message) }
    val shown = (if (collapsed) Log.collapse(entries) else entries).filter { entry ->
        when (entry.level) {
            Log.Level.INFO -> showInfo
            Log.Level.WARNING -> showWarnings
            Log.Level.ERROR -> showErrors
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
            if (following && below && !still) list.scrollToItem(count - 1)
            left = position()
        }
    }
    Column(modifier.background(Theme.colors.panel)) {
        Row(Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icons.Trash, "Clear the console".loc) { log.clear() }
            Spacer(Modifier.width(6.dp))
            LevelToggle(Icons.Info, Log.Level.INFO, entries.count { it.level == Log.Level.INFO }, showInfo, Theme.colors.textSecondary) { showInfo = !showInfo }
            Spacer(Modifier.width(2.dp))
            LevelToggle(Icons.Warning, Log.Level.WARNING, entries.count { it.level == Log.Level.WARNING }, showWarnings, Theme.colors.warning) { showWarnings = !showWarnings }
            Spacer(Modifier.width(2.dp))
            LevelToggle(Icons.Error, Log.Level.ERROR, entries.count { it.level == Log.Level.ERROR }, showErrors, Theme.colors.error) { showErrors = !showErrors }
            Spacer(Modifier.width(8.dp))
            LabelledIconButton(
                Icons.Layout, "Collapse".loc,
                if (collapsed) "Showing each message once, where it last happened: click to show every one".loc else "Show each message once, counting its repeats".loc,
                selected = collapsed,
            ) { collapsed = !collapsed }
            Spacer(Modifier.weight(1f))
            SearchField(query, { query = it }, Modifier.width(220.dp), placeholder = "Filter messages".loc)
        }
        Separator()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (shown.isEmpty()) EmptyMessage(if (entries.isEmpty()) "Nothing to report.".loc else "No messages match the filters.".loc, Modifier.fillMaxSize())
            LazyColumn(Modifier.fillMaxSize().whileHeld { held = it }.middleButtonAutoScroll(list), state = list) {
                itemsIndexed(shown) { index, entry ->
                    val location = remember(entry) { locate(entry) }
                    EntryRow(entry, index % 2 == 1, isExpanded(entry), location, codeEditor, { location?.let(openCode) }) {
                        expanded = if (isExpanded(entry)) null else entry
                    }
                }
            }
            ListScrollbar(list)
        }
        // The chosen message whole, however long, and what came with it, to read and copy.
        val chosen = expanded?.let { choice -> shown.lastOrNull { isExpanded(it) } ?: choice }
        if (chosen != null) {
            Separator()
            SelectionContainer {
                Column(Modifier.fillMaxWidth().heightIn(max = 200.dp).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Label(chosen.message, color = Theme.colors.text, maxLines = Int.MAX_VALUE)
                    chosen.detail?.let { detail ->
                        Spacer(Modifier.height(6.dp))
                        Label(detail, style = Theme.type.mono, color = Theme.colors.textSecondary, maxLines = Int.MAX_VALUE)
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

/**
 * A message's row: a click shows its detail; a message pointing into source code opens there on a double-click, or
 * from the button that shows while the pointer is on the row.
 */
@Composable
private fun EntryRow(
    entry: Log.Entry,
    odd: Boolean,
    expanded: Boolean,
    location: CodeLocation?,
    codeEditor: String?,
    onOpen: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = Theme.colors
    val hover = rememberHover()
    val (icon, tint) = when (entry.level) {
        Log.Level.INFO -> Icons.Info to colors.textMuted
        Log.Level.WARNING -> Icons.Warning to colors.warning
        Log.Level.ERROR -> Icons.Error to colors.error
    }
    val background = if (expanded) colors.selection else if (hover.hovered) colors.hover else if (odd) Color(0x08FFFFFF) else Color.Transparent
    Box(
        Modifier.fillMaxWidth().height(24.dp).background(background).hoverable(hover.source)
            .combinedClickable(hover.source, indication = null, onDoubleClick = if (location != null) onOpen else null, onClick = onClick),
    ) {
    Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, tint = tint, size = 14.dp)
        Spacer(Modifier.width(8.dp))
        Label(timeOfDay(entry.time), style = Theme.type.mono, color = colors.textMuted)
        Spacer(Modifier.width(10.dp))
        Label(entry.message, Modifier.weight(1f), color = if (entry.level == Log.Level.INFO) colors.text else tint)
        if (entry.count > 1) Label("×${entry.count}", style = Theme.type.small, color = colors.textMuted)
    }
    // Pointed at, the button comes over the row's end, so the message keeps its width (W3).
    if (location != null && hover.hovered) {
        val where = "${location.file.name}:${location.line}"
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).background(background)) {
            IconButton(Icons.Detach, if (codeEditor == null) "Open {place}  (double-click)".loc("place" to where) else "Open {place} in {editor}  (double-click)".loc("place" to where, "editor" to codeEditor), size = 24.dp, onClick = onOpen)
        }
    }
    }
}

/** Whether one level of message shows, with how many there are: pressed in while they show, flat while hidden. */
@Composable
private fun LevelToggle(icon: androidx.compose.ui.graphics.vector.ImageVector, level: Log.Level, count: Int, on: Boolean, tint: Color, onClick: () -> Unit) {
    val hover = rememberHover()
    val colors = Theme.colors
    val (tip, what) = when (level) {
        Log.Level.INFO -> (if (on) "Showing information: click to hide them".loc else "Hiding information: click to show them".loc) to "information: {count}".loc("count" to count)
        Log.Level.WARNING -> (if (on) "Showing warnings: click to hide them".loc else "Hiding warnings: click to show them".loc) to "warnings: {count}".loc("count" to count)
        Log.Level.ERROR -> (if (on) "Showing errors: click to hide them".loc else "Hiding errors: click to show them".loc) to "errors: {count}".loc("count" to count)
    }
    Tip(tip) {
        Row(
            Modifier.height(24.dp).clip(Shape)
                .background(if (on) colors.selection else if (hover.hovered) colors.hover else Color.Transparent)
                .border(1.dp, if (on) colors.accentStrong.copy(alpha = 0.5f) else colors.border, Shape)
                .hoverable(hover.source).clickable(hover.source, indication = null, onClick = onClick)
                .semantics { contentDescription = what }
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, tint = if (on) tint else colors.textDisabled, size = 14.dp)
            Spacer(Modifier.width(5.dp))
            Label(count.toString(), style = Theme.type.small, color = if (on) colors.text else colors.textMuted)
        }
    }
}

/** [millis] since 1970 as the time of day where the program runs, to the second: `14:03:27`. */
internal expect fun timeOfDay(millis: Long): String

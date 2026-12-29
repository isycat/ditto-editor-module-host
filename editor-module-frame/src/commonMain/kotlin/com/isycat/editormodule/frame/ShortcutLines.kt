package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.DialogFrame
import com.isycat.compose.ditto.Keycap
import com.isycat.compose.ditto.Keycaps
import com.isycat.editormodule.Command
import com.isycat.editormodule.host.ShortcutRow as Row
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.Keymap
import toolkit.appshell.keys.caps
import toolkit.text.loc
import toolkit.ui.Label
import toolkit.ui.OverWindow
import toolkit.ui.ScrollColumn
import toolkit.ui.SearchField
import toolkit.ui.Theme

/** How large the shortcuts stand. */
internal val SHORTCUTS_SIZE = DpSize(940.dp, 640.dp)

/** One line of the window: its keys, as [keys] says them, and what they do. A gesture has no [chords], but the English it was [written] in. */
private class Line(val group: String, val keys: String, val chords: List<KeyChord>, val does: String, val names: List<String>, val written: String = keys) {
    fun matches(wanted: String) = wanted.isEmpty() || does.contains(wanted, ignoreCase = true) || group.contains(wanted, ignoreCase = true) ||
        names.any { it.contains(wanted, ignoreCase = true) }
}

private fun lines(keymap: Keymap<Command>, groups: List<ShortcutGroup>): List<Line> = groups.flatMap { group ->
    fun of(chords: List<KeyChord>, does: String): Line {
        val texts = chords.map(keymap::text)
        return Line(group.title.loc, texts.joinToString("  ").ifEmpty { "None".loc }, chords, does, texts + chords.map { it.named(keymap.mac) } + chords.map { it.toString() })
    }
    group.rows.mapNotNull { row ->
        when (row) {
            is Row.Gesture -> Line(group.title.loc, row.keys.loc, emptyList(), row.does.loc, listOf(row.keys.loc), row.keys)
            is Row.Of -> of(keymap.chords(row.command), row.command.title.loc)
            is Row.Declared -> of(keymap.chords(row.key), row.key.title.loc)
            Row.Given -> null
        }
    }
}

/** What [ShortcutsContent] shows. */
@Composable
internal fun ShortcutLines(keymap: Keymap<Command>, groups: List<ShortcutGroup>, modifier: Modifier) {
    var query by remember { mutableStateOf("") }
    Column(modifier.background(Theme.colors.panel)) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 8.dp), Arrangement.End) {
            ShortcutSearch(query, Modifier.widthIn(max = 280.dp)) { query = it }
        }
        ShortcutsFound(keymap, groups, query)
    }
}

/** The keyboard shortcuts, [groups], as a dialog over the window it is composed in, the search in its heading; [onPreviewKey] sees its keys first. */
@Composable
internal fun ShortcutsDialog(keymap: Keymap<Command>, groups: List<ShortcutGroup>, onPreviewKey: (KeyEvent) -> Boolean = { false }, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    OverWindow(onPreviewKey) {
        // As high as all its lines take, whatever is found, so that the search stays where it is typed in.
        var whole by remember { mutableStateOf(Dp.Unspecified) }
        val density = LocalDensity.current
        val height = if (query.isEmpty() || whole == Dp.Unspecified) Modifier.heightIn(max = SHORTCUTS_SIZE.height) else Modifier.height(whole)
        DialogFrame(
            "Keyboard shortcuts".loc, onClose,
            Modifier.width(SHORTCUTS_SIZE.width).then(height).onSizeChanged { if (query.isEmpty()) whole = with(density) { it.height.toDp() } }, closes = true,
            // The keyboard begins in it: Escape empties it, and closes the dialog where it is empty.
            heading = { ShortcutSearch(query, Modifier.width(300.dp), onClose) { query = it } },
        ) { ShortcutsFound(keymap, groups, query) }
    }
}

@Composable
private fun ShortcutSearch(query: String, modifier: Modifier, onEscape: (() -> Unit)? = null, onQuery: (String) -> Unit) =
    SearchField(query, onQuery, modifier, placeholder = "Find a command, or keys such as Ctrl+D".loc, onEscape = onEscape)

/** The lines of [groups] that [query] finds, in two columns where there is room. */
@Composable
private fun ColumnScope.ShortcutsFound(keymap: Keymap<Command>, groups: List<ShortcutGroup>, query: String) {
    val shown = lines(keymap, groups).filter { it.matches(query.trim()) }
    ScrollColumn(Modifier.weight(1f, fill = false), Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 22.dp)) {
        if (shown.isEmpty()) Label("No command does “{query}” or runs from those keys.".loc("query" to query), color = Theme.colors.textMuted, maxLines = 2)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < TWO_COLUMNS) ShortcutColumn(shown, null, keymap.mac) else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(32.dp)) {
                val cut = half(shown)
                ShortcutColumn(shown.take(cut), null, keymap.mac, Modifier.weight(1f))
                ShortcutColumn(shown.drop(cut), shown.getOrNull(cut - 1)?.group, keymap.mac, Modifier.weight(1f))
            }
        }
    }
}

/** How many of [lines] stand in the first of two columns: half of them, or a few more or less where a group ends there. */
private fun half(lines: List<Line>): Int {
    val middle = (lines.size + 1) / 2
    val ends = (1 until lines.size).filter { lines[it - 1].group != lines[it].group }
    return ends.minByOrNull { kotlin.math.abs(it - middle) }?.takeIf { kotlin.math.abs(it - middle) <= NEAR_MIDDLE } ?: middle
}

/** [lines] under their groups' names, the first going on with [before] where that is its group. */
@Composable
private fun ShortcutColumn(lines: List<Line>, before: String?, mac: Boolean, modifier: Modifier = Modifier) {
    Column(modifier) {
        for ((at, line) in lines.withIndex()) {
            val last = if (at == 0) null else lines[at - 1].group
            if (line.group != last) Label(
                if (line.group == before && at == 0) "{group}, continued".loc("group" to line.group) else line.group,
                Modifier.padding(top = if (at == 0) 0.dp else 14.dp, bottom = 2.dp), style = Theme.type.heading, color = Theme.colors.accent,
            )
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), Arrangement.spacedBy(12.dp)) {
                FlowRow(
                    Modifier.width(178.dp).clearAndSetSemantics { text = AnnotatedString(line.keys) },
                    Arrangement.spacedBy(if (line.chords.isEmpty()) 3.dp else 8.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically,
                ) {
                    if (line.chords.isEmpty()) for (part in gestureParts(line.keys, line.written)) {
                        if (part.key) Keycap(part.text) else Label(part.text, style = Theme.type.small, color = Theme.colors.textMuted)
                    } else for (chord in line.chords) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (step in chord.caps(mac)) Keycaps(step)
                    }
                }
                Label(line.does, Modifier.weight(1f), maxLines = 3)
            }
        }
    }
}

/** One word or key of a gesture as a person reads it. */
internal data class GesturePart(val text: String, val key: Boolean)

/**
 * What a gesture is written in, "Ctrl+click, Shift+click": the keys and the mouse's own parts each for a cap, the words
 * between them as they are. What stands behind a key, a comma, goes to the word after it.
 *
 * [gesture] is in the language shown, and the English it was [written] in says which of the mouse's words have a cap: a
 * part between commas that is one cap in English is one in every language, whatever its words, and inside a longer part
 * the words are found by their translation ([mouseNames]).
 */
internal fun gestureParts(gesture: String, written: String = gesture): List<GesturePart> {
    val keys = keyNames()
    val mouse = mouseNames()
    val english = pieces(written).map { parts(it, keys + mouse.keys) }
    if (gesture == written) return english.flatten()
    val capped = english.flatten().filter { it.key }.mapTo(mutableSetOf()) { it.text }
    val said = mouse.filterKeys { it in capped }.values.mapTo(mutableSetOf()) { it.lowercase() }
    val pieces = pieces(gesture)
    return pieces.flatMapIndexed { at, piece ->
        val whole = pieces.size == english.size && english[at].let { it.first().key && it.count { part -> part.key || part.text.any(Char::isLetterOrDigit) } == 1 }
        if (!whole) parts(piece, keys + mouse.keys, said) else {
            val name = piece.trimEnd { it in MARKS || it == ' ' }
            listOfNotNull(GesturePart(name, true), piece.drop(name.length).trim().takeIf { it.isNotEmpty() }?.let { GesturePart(it, false) })
        }
    }
}

/** [gesture] cut behind each comma, which some languages write without a space after it. */
private fun pieces(gesture: String): List<String> = buildList {
    var from = 0
    for (at in gesture.indices) if (gesture[at] in COMMAS) {
        add(gesture.substring(from, at + 1))
        from = at + 1
    }
    add(gesture.substring(from))
}.map { it.trim() }.filter { it.isNotEmpty() }

/** One word of a gesture without the marks [behind] it; [added] with a plus to the one before, "click" in "Ctrl+click". */
private class Word(val text: String, val behind: String, val added: Boolean)

/** [piece] in its words, those that [names] has, or [said] in lower case, as keys: "Page Up" is one, as the longest name is taken. */
private fun parts(piece: String, names: Set<String>, said: Set<String> = emptySet()): List<GesturePart> = buildList {
    val words = piece.split(' ').filter { it.isNotEmpty() }.flatMap { word ->
        val text = word.trimEnd { it in MARKS }
        val behind = word.drop(text.length)
        val added = if (text.length > 1) text.split('+').filter { it.isNotEmpty() } else listOf(text)
        added.mapIndexed { at, part -> Word(part, if (at == added.lastIndex) behind else "", at > 0) }
    }
    val longest = (names + said).maxOfOrNull { name -> name.count { it == ' ' } + 1 } ?: 1
    var at = 0
    while (at < words.size) {
        val key = (minOf(longest, words.size - at) downTo 1).firstOrNull { count ->
            val of = words.subList(at, at + count)
            val name = of.joinToString(" ") { it.text }
            (1 until count).none { of[it].added || of[it - 1].behind.isNotEmpty() } && (name in names || name.lowercase() in said || (count == 1 && isKey(name)))
        }
        val taken = words.subList(at, at + (key ?: 1))
        val behind = taken.last().behind
        val text = taken.joinToString(" ") { it.text }
        if (key == null) add(GesturePart(text + behind, false)) else {
            add(GesturePart(text, true))
            if (behind.isNotEmpty()) add(GesturePart(behind, false))
        }
        at += taken.size
    }
}

/** Whether [word] is a key by itself: a letter, a digit, F2. */
private fun isKey(word: String) = (word.length == 1 && (word[0].isUpperCase() || word[0].isDigit())) || FUNCTION_KEY.matches(word)

/** The names keys have in the language shown, and in English, which a module's own words may keep. */
private fun keyNames(): Set<String> = buildSet {
    val alone = listOf(KeyCodes.SHIFT, KeyCodes.CONTROL, KeyCodes.ALT, KeyCodes.META).map(KeyChord::alone)
    for (chord in alone + NAMED.map { KeyChord(it) }) {
        add(chord.toString())
        add(chord.named(false))
        add(chord.named(true))
    }
}

private val NAMED = listOf(
    KeyCodes.DELETE, KeyCodes.BACK_SPACE, KeyCodes.INSERT, KeyCodes.HOME, KeyCodes.END, KeyCodes.PAGE_UP, KeyCodes.PAGE_DOWN,
    KeyCodes.ENTER, KeyCodes.TAB, KeyCodes.SPACE, KeyCodes.ESCAPE, KeyCodes.LEFT, KeyCodes.RIGHT, KeyCodes.UP, KeyCodes.DOWN,
)

/** What a gesture does with the mouse, by its English, in the language shown: a program's own translation of one stands before the host's. */
private fun mouseNames(): Map<String, String> = mapOf(
    "Click" to "Click".loc(context = "a mouse gesture"),
    "Drag" to "Drag".loc(context = "a mouse gesture"),
    "Wheel" to "Wheel".loc(context = "a mouse gesture"),
    "Left click" to "Left click".loc(context = "a mouse gesture"),
    "Left drag" to "Left drag".loc(context = "a mouse gesture"),
    "Left press" to "Left press".loc(context = "a mouse gesture"),
    "Left button" to "Left button".loc(context = "a mouse gesture"),
    "Right click" to "Right click".loc(context = "a mouse gesture"),
    "Right drag" to "Right drag".loc(context = "a mouse gesture"),
    "Right press" to "Right press".loc(context = "a mouse gesture"),
    "Right button" to "Right button".loc(context = "a mouse gesture"),
    "Middle click" to "Middle click".loc(context = "a mouse gesture"),
    "Middle drag" to "Middle drag".loc(context = "a mouse gesture"),
    "Middle press" to "Middle press".loc(context = "a mouse gesture"),
    "Middle button" to "Middle button".loc(context = "a mouse gesture"),
)

/** Commas and semicolons, Chinese, Japanese and Arabic ones too, and with them the other marks that end a word. */
private const val COMMAS = ",;，；、،؛"
private const val MARKS = "$COMMAS.:。："
private val FUNCTION_KEY = Regex("F[0-9]{1,2}")

/** From how wide on the shortcuts stand in two columns. */
private val TWO_COLUMNS = 760.dp

/** How many lines from the middle a group may end for the columns to part there. */
private const val NEAR_MIDDLE = 3

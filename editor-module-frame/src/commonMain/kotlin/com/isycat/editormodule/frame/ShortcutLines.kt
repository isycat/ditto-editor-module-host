package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Keycap
import com.isycat.compose.ditto.Keycaps
import com.isycat.editormodule.Command
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.Keymap
import toolkit.appshell.keys.caps
import toolkit.text.loc
import toolkit.ui.Label
import toolkit.ui.ScrollColumn
import toolkit.ui.SearchField
import toolkit.ui.Theme

/** How large the shortcuts window opens. */
internal val SHORTCUTS_SIZE = DpSize(940.dp, 640.dp)

/** One line of the window: its keys, as [keys] says them, and what they do. A gesture has no [chords]. */
private class Line(val group: String, val keys: String, val chords: List<KeyChord>, val does: String, val names: List<String>) {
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
            is ShortcutRow.Gesture -> Line(group.title.loc, row.keys.loc, emptyList(), row.does.loc, listOf(row.keys.loc))
            is ShortcutRow.Of -> of(keymap.chords(row.command), row.command.title.loc)
            is ShortcutRow.Declared -> of(keymap.chords(row.key), row.key.title.loc)
            ShortcutRow.Given -> null
        }
    }
}

/** What [ShortcutsContent] shows. */
@Composable
internal fun ShortcutLines(keymap: Keymap<Command>, groups: List<ShortcutGroup>, modifier: Modifier) {
    var query by remember { mutableStateOf("") }
    val shown = lines(keymap, groups).filter { it.matches(query.trim()) }
    Column(modifier.background(Theme.colors.panel)) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 8.dp), Arrangement.End) {
            SearchField(query, { query = it }, Modifier.widthIn(max = 280.dp), placeholder = "Find a command, or keys such as Ctrl+D".loc)
        }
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
                    if (line.chords.isEmpty()) for (part in gestureParts(line.keys)) {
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
 */
internal fun gestureParts(gesture: String): List<GesturePart> = buildList {
    val names = keyNames()
    fun isKey(word: String) = word in names || word in MOUSE || (word.length == 1 && (word[0].isUpperCase() || word[0].isDigit())) || FUNCTION_KEY.matches(word)
    val words = gesture.split(' ').filter { it.isNotEmpty() }
    var at = 0
    while (at < words.size) {
        // Two words that are one: "Page Up", and "Right click", whose first alone is the arrow key.
        val pair = words.getOrNull(at + 1)?.let { words[at] + " " + it.trimEnd(',', ';', '.', ':') }
        val whole = pair?.takeIf { it in names || (words[at] in BUTTONS && it.substringAfter(' ').lowercase() in PRESSES) }
        val word = whole ?: words[at].trimEnd(',', ';', '.', ':')
        val behind = (if (whole != null) words[at + 1] else words[at]).takeLastWhile { it in ",;.:" }
        at += if (whole != null) 2 else 1
        val keys = if (whole == null && word.length > 1 && '+' in word) word.split('+').filter { it.isNotEmpty() } else listOf(word)
        for (key in keys) add(GesturePart(key, whole != null || isKey(key)))
        if (behind.isNotEmpty()) {
            val lastOne = last()
            if (lastOne.key) add(GesturePart(behind, false)) else set(lastIndex, lastOne.copy(text = lastOne.text + behind))
        }
    }
}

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
private val MOUSE = setOf("Click", "Drag", "Wheel")
private val BUTTONS = setOf("Left", "Right", "Middle")
private val PRESSES = setOf("click", "drag", "press", "button")
private val FUNCTION_KEY = Regex("F[0-9]{1,2}")

/** From how wide on the shortcuts stand in two columns. */
private val TWO_COLUMNS = 760.dp

/** How many lines from the middle a group may end for the columns to part there. */
private const val NEAR_MIDDLE = 3

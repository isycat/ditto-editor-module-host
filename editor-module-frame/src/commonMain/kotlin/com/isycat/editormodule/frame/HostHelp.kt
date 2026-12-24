package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.ShortcutLine
import toolkit.appshell.PreferencesPage
import toolkit.appshell.keys.KeyDeclaration
import toolkit.appshell.keys.Keymap
import toolkit.text.SourceText
import toolkit.text.loc
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.ScrollColumn
import toolkit.ui.Shape
import toolkit.ui.Theme
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions

/** A row of the shortcuts window: keys and a gesture, fixed, or a command, whose keys the person's keymap gives. */
sealed interface ShortcutRow {
    class Gesture(val keys: SourceText, val does: SourceText) : ShortcutRow

    class Of(val command: Command) : ShortcutRow

    /** A key a module declares, with the keys the person's keymap gives it. */
    class Declared(val key: KeyDeclaration) : ShortcutRow

    /**
     * Where in its group the lines modules give it go ([com.isycat.editormodule.extension.EditorExtensionHost.shortcuts]); a group
     * without it has them first. It shows as nothing itself.
     */
    data object Given : ShortcutRow

    companion object {
        /** A module's shortcut line as a row. */
        fun of(line: ShortcutLine): ShortcutRow = when (line) {
            is ShortcutLine.Gesture -> Gesture(line.keys, line.does)
            is ShortcutLine.Key -> Declared(line.key)
        }
    }
}

/** A group of a program's shortcuts: what each key or gesture does. */
class ShortcutGroup(val title: SourceText, val rows: List<ShortcutRow>)

/**
 * A program's shortcut groups, [own], each with the lines its modules give under its title ([HostExtensions.shortcuts])
 * where it marks them ([ShortcutRow.Given]) or else ahead of its own, then the groups only its modules give.
 */
fun shortcutGroups(own: List<ShortcutGroup>, given: Map<SourceText, List<ShortcutLine>>): List<ShortcutGroup> {
    val groups = own.map { group ->
        val lines = given[group.title].orEmpty().map(ShortcutRow::of)
        val at = group.rows.indexOf(ShortcutRow.Given)
        ShortcutGroup(group.title, if (at < 0) lines + group.rows else group.rows.take(at) + lines + group.rows.drop(at + 1))
    }
    return groups + given.filterKeys { title -> own.none { it.title == title } }.map { (title, lines) -> ShortcutGroup(title, lines.map(ShortcutRow::of)) }
}

/** The shortcuts every program on the host answers, by group, before its modules' own. */
val HOST_SHORTCUTS: List<ShortcutGroup> = listOf(
    ShortcutGroup("Files", listOf(Command.NEW, Command.OPEN, Command.SAVE, Command.SAVE_AS, Command.CLOSE_TAB).map(ShortcutRow::Of)),
    ShortcutGroup("Editing", listOf(Command.UNDO, Command.REDO, Command.CUT, Command.COPY, Command.PASTE, Command.DUPLICATE, Command.DELETE, Command.SELECT_ALL).map(ShortcutRow::Of)),
    ShortcutGroup(
        "Window",
        listOf(
            Command.QUICK_SEARCH, Command.NEXT_TAB, Command.PREVIOUS_TAB, Command.PREFERENCES, Command.SHORTCUTS,
            Command.LARGER_INTERFACE, Command.SMALLER_INTERFACE, Command.INTERFACE_AS_SET,
        ).map(ShortcutRow::Of),
    ),
)

/**
 * A program's Preferences pages: its own ([EditorProgram.pages]), Keyboard, with every key its modules declare and those of the document in front, and
 * the pages its modules add.
 */
fun hostPreferencesPages(state: HostDocuments, program: EditorProgram): List<PreferencesPage> = program.pages(state) + listOf(
    PreferencesPage("Keyboard", Icons.Keyboard, "Which keys run which commands") { modifier ->
        toolkit.appshell.keys.KeyboardPage(
            state.settings.keymap, modifier, state.front?.keyActions.orEmpty(),
            state.extensions.keySections + toolkit.appshell.keys.KeySection.byContext(program.keys), state.settings.mainView,
        )
    },
) + state.extensions.preferencesPages

/** The keyboard shortcuts, [groups], as the person's [keymap] has them: the shortcuts window's content, or a layer's where a program has one window. */
@Composable
fun ShortcutsContent(keymap: Keymap<Command>, groups: List<ShortcutGroup>, modifier: Modifier = Modifier) {
    ScrollColumn(modifier.background(Theme.colors.panel), Modifier.padding(18.dp)) {
        Label("Preferences ▸ Keyboard changes the keys of any command here.".loc, style = Theme.type.small, color = Theme.colors.textMuted)
        Spacer(Modifier.height(12.dp))
        for (group in groups) {
            Label(group.title.loc, style = Theme.type.heading)
            Spacer(Modifier.height(6.dp))
            for (row in group.rows) {
                val (keys, does) = when (row) {
                    is ShortcutRow.Gesture -> row.keys.loc to row.does.loc
                    is ShortcutRow.Of -> (keymap.chords(row.command).joinToString("  ") { keymap.text(it) }.ifEmpty { "None".loc }) to row.command.title.loc
                    is ShortcutRow.Declared -> (keymap.chords(row.key).joinToString("  ") { keymap.text(it) }.ifEmpty { "None".loc }) to row.key.title.loc
                    ShortcutRow.Given -> continue
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.width(210.dp)) {
                        Label(
                            keys,
                            Modifier.clip(Shape).background(Theme.colors.panelRaised).padding(horizontal = 6.dp, vertical = 2.dp),
                            // On more lines where their names, longer in some languages, do not fit on one.
                            style = Theme.type.small, color = Theme.colors.text, maxLines = 3,
                        )
                    }
                    Label(does, Modifier.weight(1f), style = Theme.type.small, color = Theme.colors.textSecondary, maxLines = 2)
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

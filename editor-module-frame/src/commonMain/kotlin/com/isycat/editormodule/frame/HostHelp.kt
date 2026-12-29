package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.ShortcutLine
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.ShortcutRow as Row
import toolkit.appshell.PreferencesPage
import toolkit.appshell.keys.Keymap
import toolkit.text.SourceText

/** Moved to the host, where [EditorProgram.shortcuts] has them; a row is made by the host's, as `ShortcutRow.Of(command)`. */
typealias ShortcutRow = com.isycat.editormodule.host.ShortcutRow

/** Moved to the host, where [EditorProgram.shortcuts] has them. */
typealias ShortcutGroup = com.isycat.editormodule.host.ShortcutGroup

/**
 * A program's shortcut groups, [own], each with the lines its modules give under its title ([HostExtensions.shortcuts])
 * where it marks them ([Row.Given]) or else ahead of its own, then the groups only its modules give.
 */
fun shortcutGroups(own: List<ShortcutGroup>, given: Map<SourceText, List<ShortcutLine>>): List<ShortcutGroup> {
    val groups = own.map { group ->
        val lines = given[group.title].orEmpty().map(Row::of)
        val at = group.rows.indexOf(Row.Given)
        ShortcutGroup(group.title, if (at < 0) lines + group.rows else group.rows.take(at) + lines + group.rows.drop(at + 1))
    }
    return groups + given.filterKeys { title -> own.none { it.title == title } }.map { (title, lines) -> ShortcutGroup(title, lines.map(Row::of)) }
}

/** The shortcuts every program on the host answers, by group, before its modules' own: what a program with none of its own shows ([EditorProgram.shortcuts]). */
val HOST_SHORTCUTS: List<ShortcutGroup> = listOf(
    ShortcutGroup("Files", listOf(Command.NEW, Command.OPEN, Command.SAVE, Command.SAVE_AS, Command.CLOSE_TAB, Command.REOPEN_TAB).map(Row::Of)),
    ShortcutGroup("Editing", listOf(Command.UNDO, Command.REDO, Command.CUT, Command.COPY, Command.PASTE, Command.DUPLICATE, Command.DELETE, Command.SELECT_ALL).map(Row::Of)),
    ShortcutGroup(
        "Window",
        listOf(
            Command.QUICK_SEARCH, Command.LAST_USED_TAB, Command.LONGEST_UNUSED_TAB, Command.NEXT_TAB, Command.PREVIOUS_TAB,
            Command.NEXT_AREA, Command.PREVIOUS_AREA, Command.PREFERENCES, Command.SHORTCUTS,
            Command.LARGER_INTERFACE, Command.SMALLER_INTERFACE, Command.INTERFACE_AS_SET,
        ).map(Row::Of),
    ),
)

/**
 * A program's Preferences pages: the first of its own ([EditorProgram.pages]), General in most; Keyboard, with every key
 * its modules declare and those of the document in front and the panels that show; the rest of its own; and the pages its
 * modules add. The two that every program has come first, as the design's boards have them.
 */
fun hostPreferencesPages(state: HostDocuments, program: EditorProgram): List<PreferencesPage> {
    val own = program.pages(state)
    val keyboard = toolkit.appshell.keys.keyboardPreferences(
        state.settings.keymap, (state.worksOn?.keyActions.orEmpty() + state.panelActions).distinctBy { it.key },
        state.extensions.keySections + toolkit.appshell.keys.KeySection.byContext(program.keys), state.settings.mainView,
    )
    return own.take(1) + keyboard + own.drop(1) + state.extensions.preferencesPages
}

/**
 * The keyboard shortcuts, [groups], as the person's [keymap] has them: the shortcuts window's content, or a layer's where a
 * program has one window. In two columns where there is room, the groups one after another through both.
 */
@Composable
fun ShortcutsContent(keymap: Keymap<Command>, groups: List<ShortcutGroup>, modifier: Modifier = Modifier) = ShortcutLines(keymap, groups, modifier)

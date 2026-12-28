package com.isycat.editormodule.host

import androidx.compose.runtime.Stable
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.ShortcutLine
import toolkit.appshell.keys.KeyDeclaration
import toolkit.text.SourceText

/** A row of a program's keyboard shortcuts: keys and a gesture, fixed, or a command, whose keys the person's keymap gives. */
sealed interface ShortcutRow {
    class Gesture(val keys: SourceText, val does: SourceText) : ShortcutRow

    @Stable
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
@Stable
class ShortcutGroup(val title: SourceText, val rows: List<ShortcutRow>)

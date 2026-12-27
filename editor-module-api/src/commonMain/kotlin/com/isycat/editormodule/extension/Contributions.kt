package com.isycat.editormodule.extension

import toolkit.text.SourceText

/** A command of an extension's: [title] as quick search finds it, said by [description], run by [run]. */
class ExtensionCommand(val title: SourceText, val description: SourceText, val run: () -> Unit)

/** A line of the keyboard shortcuts window an extension gives ([EditorExtensionHost.shortcuts]). */
sealed interface ShortcutLine {
    /** Keys or a gesture its tools answer, fixed, and what it does: "Shift while sculpting", "Lower the ground". */
    class Gesture(val keys: SourceText, val does: SourceText) : ShortcutLine

    /** A key it declares ([EditorExtensionHost.keys]), shown with the keys the person's keymap gives it. */
    class Key(val key: toolkit.appshell.keys.KeyDeclaration) : ShortcutLine
}

/**
 * Where in the main window an extension's panel docks until it is moved: a side, the lower half of the right or left side
 * ([RIGHT_LOWER], [LEFT_LOWER], under what docks there, as an inspector under a hierarchy), or the middle ([MIDDLE]), among
 * the documents, as a tab of the window's tab bar, a view the program always has beside its documents.
 */
enum class PanelSide { LEFT, RIGHT, BOTTOM, MIDDLE, RIGHT_LOWER, LEFT_LOWER }

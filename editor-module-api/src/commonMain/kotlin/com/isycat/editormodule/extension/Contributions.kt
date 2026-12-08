package com.isycat.editormodule.extension

import androidx.compose.ui.graphics.vector.ImageVector
import toolkit.text.SourceText

/** A command of an extension's: [title] as quick search finds it, said by [description], run by [run]. */
class ExtensionCommand(val title: SourceText, val description: SourceText, val icon: ImageVector? = null, val run: () -> Unit)

/** A line of the keyboard shortcuts window an extension gives ([EditorExtensionHost.shortcuts]). */
sealed interface ShortcutLine {
    /** Keys or a gesture its tools answer, fixed, and what it does: "Shift while sculpting", "Lower the ground". */
    class Gesture(val keys: SourceText, val does: SourceText) : ShortcutLine

    /** A key it declares ([EditorExtensionHost.keys]), shown with the keys the person's keymap gives it. */
    class Key(val key: toolkit.appshell.keys.KeyDeclaration) : ShortcutLine
}

/** The side of the main window an extension's panel docks on until it is moved. */
enum class PanelSide { LEFT, RIGHT, BOTTOM }

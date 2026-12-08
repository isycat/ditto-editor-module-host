package com.isycat.editormodule.extension

import androidx.compose.ui.input.key.KeyEvent
import com.isycat.editormodule.Command
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyDeclaration
import toolkit.appshell.keys.chordOf

/**
 * Whether [event] presses this key, for a view that hears its document's keys itself while it has the keyboard: by
 * [context]'s keymap, as the person bound it, or by the key's own defaults where the document is open without the editor.
 */
fun KeyDeclaration.pressedBy(event: KeyEvent, context: DocumentContext?): Boolean =
    context?.let { chordOf(event)?.let { chord -> it.runs(this, chord) } ?: false } ?: (chordOf(event) in defaults)

/** Whether [event] presses the editor's shared [Command], as [pressedBy] does for a module's own keys. */
fun Command.pressedBy(event: KeyEvent, context: DocumentContext?): Boolean =
    context?.runs(this, event) ?: (chordOf(event) in defaults)

/** What a menu or tip writes beside this key: its keys in [context]'s keymap, or its own without the editor. */
fun KeyDeclaration.keysIn(context: DocumentContext?): String? = if (context != null) context.keys(this) else defaults.firstOrNull()?.toString()

/** What a menu or tip writes beside [Command], as [keysIn] does for a module's own keys. */
fun Command.keysIn(context: DocumentContext?): String? = if (context != null) context.keys(this) else defaults.firstOrNull()?.toString()

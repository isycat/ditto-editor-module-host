package com.isycat.editormodule.host

import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import com.isycat.editormodule.Command
import java.awt.event.KeyEvent
import toolkit.appshell.keys.Keymap
import toolkit.appshell.keys.of

// The desktop window's keys, as AWT sends them to it: a browser's page takes its keys through Compose alone.

/**
 * The program's key for [key] pressed in its window, from wherever the system sends it: Close, and each command its keymap
 * gives it. While the interface has the keyboard ([interfaceHasKeys]), only the program's own commands are taken here and the
 * editing keys (undo, copy, delete and the rest) go on to what has the keyboard, a text field taking its own first, then
 * to the window's hook ([hostKeys]); while it does not, as when nothing in the window has it, every key is taken here, so
 * none is lost. Whether it was taken.
 */
fun hostKey(state: HostDocuments, key: KeyEvent, interfaceHasKeys: Boolean, onSearch: () -> Unit): Boolean {
    if (key.id != KeyEvent.KEY_PRESSED) return false
    val pressed = toolkit.appshell.keys.KeyChord.of(key) ?: return false
    return hostChord(state, pressed, interfaceHasKeys, onSearch)
}

/** The window's key hook: each key pressed that what has the keyboard in the interface did not take ([hostKey]). */
fun hostKeys(state: HostDocuments, onSearch: () -> Unit): (androidx.compose.ui.input.key.KeyEvent) -> Boolean = handler@{ event ->
    // The system's key event the window's own wraps: what the window hands its hook is
    // Compose's wrapping of it, never the system's event itself.
    val key = event.awtEventOrNull ?: return@handler false
    hostKey(state, key, interfaceHasKeys = false, onSearch)
}

/**
 * The space Alt+Space types after the chord (Windows' WM_SYSCHAR), where the keymap gives the chord a command: it is the
 * chord's, not that of the document in front's text.
 */
fun swallowsChordSpace(keymap: Keymap<Command>, event: androidx.compose.ui.input.key.KeyEvent): Boolean {
    if (event.type != androidx.compose.ui.input.key.KeyEventType.Unknown || event.utf16CodePoint != ' '.code || !event.isAltPressed || event.isCtrlPressed) return false
    if (event.awtEventOrNull?.isAltGraphDown == true) return false
    return keymap.runs(ALT_SPACE)
}

private val ALT_SPACE = toolkit.appshell.keys.KeyChord(KeyEvent.VK_SPACE, alt = true)

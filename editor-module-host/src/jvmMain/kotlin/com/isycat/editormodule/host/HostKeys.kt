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
 * [key] as AWT sends it to the window, from wherever the system sends it, to [router]: where the interface has the
 * keyboard ([interfaceHasKeys]) before the interface sees it ([InputRouter.first]), the rest coming back through the
 * window's hook ([hostKeys]); where it does not, as when a view of a document's own or nothing in the window has it,
 * the document in front's own hearing ([InputRouter.left]), pressed or let go, then every step at once
 * ([InputRouter.only]), so none is lost. Whether it was taken.
 */
fun hostKey(router: InputRouter, key: KeyEvent, interfaceHasKeys: Boolean): Boolean {
    // A view of the document in front's own that holds the keys, as a game playing: every key is its.
    if (!interfaceHasKeys && router.frontHoldsKeys()) {
        router.keyboardLeft()
        return false
    }
    if (key.id == KeyEvent.KEY_PRESSED || key.id == KeyEvent.KEY_RELEASED) {
        val code = key.keyCode
        val held = listOf(KeyEvent.VK_SHIFT to key.isShiftDown, KeyEvent.VK_CONTROL to key.isControlDown, KeyEvent.VK_ALT to key.isAltDown, KeyEvent.VK_META to key.isMetaDown)
        if (router.tapped(code, key.id == KeyEvent.KEY_PRESSED, held.filter { it.second }.mapTo(HashSet()) { it.first }, key.`when`, key.isAltGraphDown)) return true
    }
    val heard = key.id == KeyEvent.KEY_PRESSED || key.id == KeyEvent.KEY_RELEASED
    if (!interfaceHasKeys && heard && router.left(toolkit.ui.host.composeKeyEvent(key))) return true
    if (key.id != KeyEvent.KEY_PRESSED) return false
    val pressed = toolkit.appshell.keys.KeyChord.of(key) ?: return false
    return if (interfaceHasKeys) router.first(pressed) else router.only(pressed)
}

/**
 * The window's key hook: each key pressed or let go that what has the keyboard in the interface did not take, the
 * document in front's own first ([InputRouter.left]), then, pressed, [InputRouter.last].
 */
fun hostKeys(router: InputRouter): (androidx.compose.ui.input.key.KeyEvent) -> Boolean = handler@{ event ->
    if (router.left(event)) return@handler true
    // The system's key event the window's own wraps: what the window hands its hook is
    // Compose's wrapping of it, never the system's event itself.
    val key = event.awtEventOrNull ?: return@handler false
    if (key.id != KeyEvent.KEY_PRESSED) return@handler false
    val pressed = toolkit.appshell.keys.KeyChord.of(key) ?: return@handler false
    router.last(pressed)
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

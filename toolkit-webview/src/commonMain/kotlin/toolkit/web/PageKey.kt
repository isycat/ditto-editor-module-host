package toolkit.web

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.utf16CodePoint
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.code

/**
 * A key as a page hears it: [name], the DOM's `key` (the character it types, or its name); [code], the DOM's `code`, the
 * key's place on the keyboard; [virtual], Windows' code of it; and [text], what it types.
 */
internal class PageKey(val name: String, val code: String, val virtual: Int, val text: String) {
    companion object {
        private class Named(val name: String, val code: String, val virtual: Int, val text: String = "")

        private val NAMED: Map<Key, Named> = mapOf(
            Key.Enter to Named("Enter", "Enter", 0x0D, "\r"),
            Key.NumPadEnter to Named("Enter", "NumpadEnter", 0x0D, "\r"),
            Key.Tab to Named("Tab", "Tab", 0x09),
            Key.Backspace to Named("Backspace", "Backspace", 0x08),
            Key.Delete to Named("Delete", "Delete", 0x2E),
            Key.Insert to Named("Insert", "Insert", 0x2D),
            Key.Escape to Named("Escape", "Escape", 0x1B),
            Key.PageUp to Named("PageUp", "PageUp", 0x21),
            Key.PageDown to Named("PageDown", "PageDown", 0x22),
            Key.MoveEnd to Named("End", "End", 0x23),
            Key.MoveHome to Named("Home", "Home", 0x24),
            Key.DirectionLeft to Named("ArrowLeft", "ArrowLeft", 0x25),
            Key.DirectionUp to Named("ArrowUp", "ArrowUp", 0x26),
            Key.DirectionRight to Named("ArrowRight", "ArrowRight", 0x27),
            Key.DirectionDown to Named("ArrowDown", "ArrowDown", 0x28),
            Key.ShiftLeft to Named("Shift", "ShiftLeft", 0x10),
            Key.ShiftRight to Named("Shift", "ShiftRight", 0x10),
            Key.CtrlLeft to Named("Control", "ControlLeft", 0x11),
            Key.CtrlRight to Named("Control", "ControlRight", 0x11),
            Key.AltLeft to Named("Alt", "AltLeft", 0x12),
            Key.AltRight to Named("Alt", "AltRight", 0x12),
        )

        /** The keys that type a character, by their places on a US keyboard: the DOM's code and Windows' own. */
        private val PUNCTUATION: Map<Key, Pair<String, Int>> = mapOf(
            Key.Spacebar to ("Space" to 0x20), Key.Comma to ("Comma" to 0xBC), Key.Minus to ("Minus" to 0xBD), Key.Period to ("Period" to 0xBE),
            Key.Slash to ("Slash" to 0xBF), Key.Semicolon to ("Semicolon" to 0xBA), Key.Equals to ("Equal" to 0xBB), Key.LeftBracket to ("BracketLeft" to 0xDB),
            Key.Backslash to ("Backslash" to 0xDC), Key.RightBracket to ("BracketRight" to 0xDD), Key.Grave to ("Backquote" to 0xC0), Key.Apostrophe to ("Quote" to 0xDE),
        )

        /** The key [event] is, or null for one a page has no use of (a function key, a media key). */
        fun of(event: KeyEvent): PageKey? = of(event.key, event.utf16CodePoint)

        fun of(key: Key, codePoint: Int): PageKey? {
            NAMED[key]?.let { return PageKey(it.name, it.code, it.virtual, it.text) }
            val code = key.code
            val (place, virtual) = PUNCTUATION[key] ?: when (code) {
                // Java's codes of the letters and digits are Windows' own.
                in KeyCodes.A..KeyCodes.Z -> "Key${code.toChar()}" to code
                in KeyCodes.DIGIT_0..KeyCodes.DIGIT_9 -> "Digit${code.toChar()}" to code
                in KeyCodes.NUMPAD_0..KeyCodes.NUMPAD_9 -> "Numpad${code - KeyCodes.NUMPAD_0}" to code
                else -> "" to 0
            }
            val typed = textOf(codePoint)
            if (typed.isNotEmpty()) return PageKey(typed, place, virtual, typed)
            // With Ctrl held a key types nothing, or a control character: it is named by what it has on it.
            return if (place.isEmpty()) null else PageKey(if (virtual in 0x30..0x5A) code.toChar().lowercase() else place, place, virtual, "")
        }

        /** The character [codePoint] is, where a key types it: no control character, nor a system's private use one. */
        private fun textOf(codePoint: Int): String = when {
            codePoint < 0x20 || codePoint in 0x7F..0x9F || codePoint in 0xD800..0xF8FF || codePoint >= 0xFFFF && codePoint > 0x10FFFF || codePoint == 0xFFFF -> ""
            codePoint < 0x10000 -> codePoint.toChar().toString()
            else -> charArrayOf((0xD800 + ((codePoint - 0x10000) shr 10)).toChar(), (0xDC00 + ((codePoint - 0x10000) and 0x3FF)).toChar()).concatToString()
        }
    }
}

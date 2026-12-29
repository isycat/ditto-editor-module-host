// Compose makes its key events of the browser's for itself alone. Were it gone, this would not compile.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package toolkit.ui

import androidx.compose.ui.input.key.toComposeEvent
import org.w3c.dom.events.KeyboardEvent
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.chordOf
import kotlin.test.Test
import kotlin.test.assertEquals

/** The browser's keys, whose numbers are its own (Enter 13, Delete 46), are read as the [KeyCodes] a chord is made of. Not Print Screen: Compose for web tells of it as an unknown key. */
class PageKeyCodesTest {
    @Test
    fun eachKeyIsReadAsItsCode() {
        val wrong = KEYS.mapNotNull { (at, code) ->
            val (name, number, place) = at
            val read = chordOf(pressed(name, number, place).toComposeEvent())
            "$name ($number): $read instead of ${KeyChord(code)}".takeIf { read != KeyChord(code) }
        }
        assertEquals(emptyList(), wrong)
    }

    private companion object {
        const val PAD = 3

        fun key(name: String, number: Int, code: Int, place: Int = 0) = Triple(name, number, place) to code

        val KEYS = listOf(
            key("Enter", 13, KeyCodes.ENTER), key("NumpadEnter", 13, KeyCodes.ENTER, PAD),
            key("Backspace", 8, KeyCodes.BACK_SPACE), key("Tab", 9, KeyCodes.TAB), key("Escape", 27, KeyCodes.ESCAPE),
            key("Space", 32, KeyCodes.SPACE), key("PageUp", 33, KeyCodes.PAGE_UP), key("PageDown", 34, KeyCodes.PAGE_DOWN),
            key("End", 35, KeyCodes.END), key("Home", 36, KeyCodes.HOME), key("ArrowLeft", 37, KeyCodes.LEFT),
            key("ArrowUp", 38, KeyCodes.UP), key("ArrowRight", 39, KeyCodes.RIGHT), key("ArrowDown", 40, KeyCodes.DOWN),
            key("Insert", 45, KeyCodes.INSERT), key("Delete", 46, KeyCodes.DELETE),
            key("Semicolon", 186, KeyCodes.SEMICOLON), key("Equal", 187, KeyCodes.EQUALS), key("Comma", 188, KeyCodes.COMMA),
            key("Minus", 189, KeyCodes.MINUS), key("Period", 190, KeyCodes.PERIOD), key("Slash", 191, KeyCodes.SLASH),
            key("Backquote", 192, KeyCodes.BACK_QUOTE), key("BracketLeft", 219, KeyCodes.OPEN_BRACKET),
            key("Backslash", 220, KeyCodes.BACK_SLASH), key("BracketRight", 221, KeyCodes.CLOSE_BRACKET), key("Quote", 222, KeyCodes.QUOTE),
            // Firefox numbers these its own way.
            key("Semicolon", 59, KeyCodes.SEMICOLON), key("Equal", 61, KeyCodes.EQUALS), key("Minus", 173, KeyCodes.MINUS),
            key("NumpadMultiply", 106, KeyCodes.MULTIPLY, PAD), key("NumpadAdd", 107, KeyCodes.ADD, PAD),
            key("NumpadSubtract", 109, KeyCodes.SUBTRACT, PAD), key("NumpadDecimal", 110, KeyCodes.DECIMAL, PAD),
            key("NumpadDivide", 111, KeyCodes.DIVIDE, PAD),
        ) + (0..25).map { key("Key${'A' + it}", 65 + it, KeyCodes.A + it) } +
            (0..9).map { key("Digit$it", 48 + it, KeyCodes.DIGIT_0 + it) } +
            (0..9).map { key("Numpad$it", 96 + it, KeyCodes.NUMPAD_0 + it, PAD) } +
            (0..11).map { key("F${it + 1}", 112 + it, KeyCodes.F1 + it) }
    }
}

private fun pressed(code: String, number: Int, place: Int): KeyboardEvent =
    js("new KeyboardEvent('keydown', { key: code, code: code, keyCode: number, location: place })")

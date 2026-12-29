package toolkit.appshell.keys

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import com.isycat.compose.ditto.RenameKey
import toolkit.ui.isAltGraph

/**
 * The [KeyCodes] code of the key: on the JVM Java's own, which Compose's key carries; elsewhere by [KEY_CODES]. Compare
 * this with [KeyCodes], never Compose's `keyCode`, which in a page is the browser's own number: Enter 13, Delete 46.
 */
expect val Key.code: Int

/**
 * Compose's key of the [KeyCodes] [code], the one on the right of the keyboard where [right] and there is one (Shift,
 * Ctrl, Alt, Meta), as a window's own key events name it: [code]'s inverse. [Key.Unknown] for a code no key has.
 */
expect fun keyOf(code: Int, right: Boolean = false): Key

/**
 * The chord the key [event] presses, by the same key codes the window's shortcuts read, or null for a modifier alone;
 * on macOS Cmd as Ctrl and Control apart ([KeyChord.pressed]). With AltGr held ([isAltGraph]) the Ctrl and Alt the
 * system reports with it are AltGr's, which types a character, so a chord bound to Ctrl+Alt never takes it.
 */
fun chordOf(event: KeyEvent): KeyChord? {
    val altGraph = event.isAltGraph
    return KeyChord.pressed(event.key.code, event.isCtrlPressed && !altGraph, event.isMetaPressed, event.isShiftPressed, event.isAltPressed && !altGraph)
}

/**
 * The key by which the design's parts, as headings, lists and trees, rename what has the keyboard: the one [keymap] has
 * for [EditingCommands.RENAME]. The host's windows provide it as `LocalRenameKey`; a window a program makes itself does so with this.
 */
@Composable
fun rememberRenameKey(keymap: Keymap<*>): RenameKey {
    val chords = keymap.chords(EditingCommands.RENAME)
    val written = keymap.label(EditingCommands.RENAME).orEmpty()
    return remember(chords, written) { RenameKey(written) { event -> chordOf(event)?.let { it in chords } == true } }
}

/**
 * The double tap of a modifier key ([KeyChord.doubleTap]) that [event], a key going down or up at [at] milliseconds,
 * ends, as [taps] follows them; null for none.
 */
fun tapOf(taps: DoubleTaps, event: KeyEvent, at: Long): KeyChord? {
    val down = when (event.type) {
        KeyEventType.KeyDown -> true
        KeyEventType.KeyUp -> false
        else -> return null
    }
    return taps.key(event.key.code, down, modifiersOf(event), at)
}

/** The modifier keys [event] says are held, by their [KeyCodes]: those of Shift, Ctrl, Alt and Meta. */
fun modifiersOf(event: KeyEvent): Set<Int> = buildSet {
    if (event.isShiftPressed) add(KeyCodes.SHIFT)
    if (event.isCtrlPressed) add(KeyCodes.CONTROL)
    if (event.isAltPressed) add(KeyCodes.ALT)
    if (event.isMetaPressed) add(KeyCodes.META)
}

/** [KEY_CODES] the other way, each code's key on the left where there are two, and Enter's not on the number pad; and the right ones apart. */
internal val CODE_KEYS: Map<Int, Key> by lazy { KEY_CODES.entries.filter { it.key !in RIGHT_KEYS.values && it.key != Key.NumPadEnter }.associate { it.value to it.key } }
internal val RIGHT_KEYS: Map<Int, Key> = mapOf(
    KeyCodes.SHIFT to Key.ShiftRight, KeyCodes.CONTROL to Key.CtrlRight, KeyCodes.ALT to Key.AltRight, KeyCodes.META to Key.MetaRight,
)

/** Compose's keys by their [KeyCodes] codes, for a platform whose key events carry no Java code (a browser's, a native window's). */
internal val KEY_CODES: Map<Key, Int> = mapOf(
    Key.Enter to KeyCodes.ENTER,
    Key.NumPadEnter to KeyCodes.ENTER,
    Key.Backspace to KeyCodes.BACK_SPACE,
    Key.Tab to KeyCodes.TAB,
    Key.ShiftLeft to KeyCodes.SHIFT,
    Key.CtrlLeft to KeyCodes.CONTROL,
    Key.AltLeft to KeyCodes.ALT,
    Key.ShiftRight to KeyCodes.SHIFT,
    Key.CtrlRight to KeyCodes.CONTROL,
    Key.AltRight to KeyCodes.ALT,
    Key.MetaRight to KeyCodes.META,
    Key.Escape to KeyCodes.ESCAPE,
    Key.Spacebar to KeyCodes.SPACE,
    Key.PageUp to KeyCodes.PAGE_UP,
    Key.PageDown to KeyCodes.PAGE_DOWN,
    Key.MoveEnd to KeyCodes.END,
    Key.MoveHome to KeyCodes.HOME,
    Key.DirectionLeft to KeyCodes.LEFT,
    Key.DirectionUp to KeyCodes.UP,
    Key.DirectionRight to KeyCodes.RIGHT,
    Key.DirectionDown to KeyCodes.DOWN,
    Key.Comma to KeyCodes.COMMA,
    Key.Minus to KeyCodes.MINUS,
    Key.Period to KeyCodes.PERIOD,
    Key.Slash to KeyCodes.SLASH,
    Key.Semicolon to KeyCodes.SEMICOLON,
    Key.Equals to KeyCodes.EQUALS,
    Key.LeftBracket to KeyCodes.OPEN_BRACKET,
    Key.Backslash to KeyCodes.BACK_SLASH,
    Key.RightBracket to KeyCodes.CLOSE_BRACKET,
    Key.NumPadMultiply to KeyCodes.MULTIPLY,
    Key.NumPadAdd to KeyCodes.ADD,
    Key.NumPadSubtract to KeyCodes.SUBTRACT,
    Key.NumPadDot to KeyCodes.DECIMAL,
    Key.NumPadDivide to KeyCodes.DIVIDE,
    Key.Delete to KeyCodes.DELETE,
    Key.PrintScreen to KeyCodes.PRINTSCREEN,
    Key.Insert to KeyCodes.INSERT,
    Key.Grave to KeyCodes.BACK_QUOTE,
    Key.Apostrophe to KeyCodes.QUOTE,
    Key.MetaLeft to KeyCodes.META,
    Key.Plus to KeyCodes.PLUS,
    Key.A to KeyCodes.A,
    Key.B to KeyCodes.B,
    Key.C to KeyCodes.C,
    Key.D to KeyCodes.D,
    Key.E to KeyCodes.E,
    Key.F to KeyCodes.F,
    Key.G to KeyCodes.G,
    Key.H to KeyCodes.H,
    Key.I to KeyCodes.I,
    Key.J to KeyCodes.J,
    Key.K to KeyCodes.K,
    Key.L to KeyCodes.L,
    Key.M to KeyCodes.M,
    Key.N to KeyCodes.N,
    Key.O to KeyCodes.O,
    Key.P to KeyCodes.P,
    Key.Q to KeyCodes.Q,
    Key.R to KeyCodes.R,
    Key.S to KeyCodes.S,
    Key.T to KeyCodes.T,
    Key.U to KeyCodes.U,
    Key.V to KeyCodes.V,
    Key.W to KeyCodes.W,
    Key.X to KeyCodes.X,
    Key.Y to KeyCodes.Y,
    Key.Z to KeyCodes.Z,
    Key.Zero to KeyCodes.DIGIT_0,
    Key.One to KeyCodes.DIGIT_1,
    Key.Two to KeyCodes.DIGIT_2,
    Key.Three to KeyCodes.DIGIT_3,
    Key.Four to KeyCodes.DIGIT_4,
    Key.Five to KeyCodes.DIGIT_5,
    Key.Six to KeyCodes.DIGIT_6,
    Key.Seven to KeyCodes.DIGIT_7,
    Key.Eight to KeyCodes.DIGIT_8,
    Key.Nine to KeyCodes.DIGIT_9,
    Key.NumPad0 to KeyCodes.NUMPAD_0,
    Key.NumPad1 to KeyCodes.NUMPAD_1,
    Key.NumPad2 to KeyCodes.NUMPAD_2,
    Key.NumPad3 to KeyCodes.NUMPAD_3,
    Key.NumPad4 to KeyCodes.NUMPAD_4,
    Key.NumPad5 to KeyCodes.NUMPAD_5,
    Key.NumPad6 to KeyCodes.NUMPAD_6,
    Key.NumPad7 to KeyCodes.NUMPAD_7,
    Key.NumPad8 to KeyCodes.NUMPAD_8,
    Key.NumPad9 to KeyCodes.NUMPAD_9,
    Key.F1 to KeyCodes.F1,
    Key.F2 to KeyCodes.F2,
    Key.F3 to KeyCodes.F3,
    Key.F4 to KeyCodes.F4,
    Key.F5 to KeyCodes.F5,
    Key.F6 to KeyCodes.F6,
    Key.F7 to KeyCodes.F7,
    Key.F8 to KeyCodes.F8,
    Key.F9 to KeyCodes.F9,
    Key.F10 to KeyCodes.F10,
    Key.F11 to KeyCodes.F11,
    Key.F12 to KeyCodes.F12,
)

package toolkit.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint

/**
 * The keys pressed while a card a key opened is not there yet, as its window's picture is taken ([BugReporter]): kept in
 * the order they came, from [start] until the card's field has the keyboard and has written them ([end]).
 */
internal class HeldKeys {
    var holding = false
        private set

    private val events = ArrayList<KeyEvent>()

    /** The keys that went down while holding, whose letting go is held too. */
    private val down = HashSet<Key>()

    fun start() {
        end()
        holding = true
    }

    /** Holds no more; what is still held is dropped. */
    fun end() {
        holding = false
        events.clear()
        down.clear()
    }

    /** Whether [event] is held: everything while [holding] but the letting go of a key pressed before, which may be one the program had. */
    fun take(event: KeyEvent): Boolean {
        if (!holding) return false
        if (event.type == KeyEventType.KeyUp) return down.remove(event.key)
        if (event.type == KeyEventType.KeyDown) down += event.key
        events += event
        return true
    }

    /** What was held until now, in order. */
    fun taken(): List<KeyEvent> = events.toList().also { events.clear() }
}

/** [text] once [event] was pressed with the cursor at its end: the character it types, a new line, or its last character gone. */
internal fun writtenAfter(text: String, event: KeyEvent): String = when {
    event.type == KeyEventType.KeyDown && event.key == Key.Backspace -> text.dropLast(if (text.lastOrNull()?.isLowSurrogate() == true) 2 else 1)
    event.type == KeyEventType.KeyDown && event.isShiftPressed && (event.key == Key.Enter || event.key == Key.NumPadEnter) -> text + "\n"
    else -> text + typedBy(event)
}

/**
 * The character [event] types, empty where it types none, as a shortcut: a key's press has it, on AWT too, which leaves
 * out the typed event of a press that was taken. One typed with no press of its own, as an input method's, has it alone.
 */
private fun typedBy(event: KeyEvent): String {
    val point = event.utf16CodePoint
    if (event.type == KeyEventType.KeyUp || event.isMetaPressed || (event.isCtrlPressed && !event.isAltGraph)) return ""
    return when {
        // Control characters, and AWT's word for a key that types nothing.
        point < 0x20 || point in 0x7F..0x9F || point == 0xFFFF || point > 0x10FFFF -> ""
        point < 0x10000 -> point.toChar().toString()
        else -> charArrayOf((0xD800 + ((point - 0x10000) shr 10)).toChar(), (0xDC00 + ((point - 0x10000) and 0x3FF)).toChar()).concatToString()
    }
}

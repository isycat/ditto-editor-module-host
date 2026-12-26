package toolkit.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * Tells what was typed in a text field from an older text Compose hands back as the keyboard leaves it: first what is
 * typed, then, where something was chosen when the field was last composed, that older text with the caret at its end.
 * Typed and left within one frame, the older one would take the place of what was typed. One for each field.
 */
internal class HandedBackText {
    private var repeated = false

    /** Whether [next], as the field says it, is such an older text: [composed] is what it was last composed with, [now] its text by now. */
    fun older(next: TextFieldValue, composed: TextFieldValue, now: String): Boolean {
        val changed = next.text != now
        val older = changed && repeated && !composed.selection.collapsed && next.text == composed.text && next.selection == TextRange(composed.selection.max)
        repeated = !changed
        return older
    }
}

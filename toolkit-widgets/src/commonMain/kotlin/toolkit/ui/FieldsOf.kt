package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember

/** What the fields here show the values of ([FieldsOf]); null where nothing says. */
private val LocalSubject = compositionLocalOf<Any?> { null }

/**
 * The fields in [content] show values of [subject], as an inspector's show those of the object selected: by its identity
 * (its id, or itself where it equals no other), never a copy of its values, which would end typing as they change.
 *
 * What is typed into a field belongs to the subject it was typed for. Another subject shown while a [TextInput] or a
 * [NumberField] has text typed and not yet set, that text is set through the field's own `onCommit` or `onChange` as they
 * were for the subject before, and the field starts fresh for the new one, without the keyboard. Without this a field
 * can not tell another subject from the same one shown again where their values are equal, and sets the text on
 * the one it shows by then. A number field nobody has pressed or typed in since it was made holds nothing of the subject
 * before, so it stays and shows the new one's value (EDITOR-15). A [TextInput] is always made anew, as its text field keeps
 * the texts it showed to undo to: undoing would put one subject's text on another. So is a number field with a control in
 * it, whose own state is the caller's. The subject before may be gone by the time (deleted, as the selection moves on): what sets
 * the value should then do nothing.
 */
@Composable
fun FieldsOf(subject: Any?, content: @Composable () -> Unit) = CompositionLocalProvider(LocalSubject provides subject, content = content)

/** Whether a field was [used] since it was made: pressed, or given the keyboard. Only then can it hold something of its subject's. */
internal class FieldUse {
    var used = false
}

/** The subject a field was last shown for, and its use since it was made. */
private class ShownFor(var subject: Any?) {
    var use = FieldUse()
}

/**
 * A [field] of one subject ([FieldsOf]): made anew for another, the one before, going, setting what was typed in it as one
 * the keyboard leaves. Where it [keeps], as one does that holds nothing of its subject until it is used, and says so on the [FieldUse] it is given,
 * stays until then.
 */
@Composable
internal fun forSubject(keeps: Boolean = false, field: @Composable (FieldUse) -> Unit) {
    val subject = LocalSubject.current
    val shown = remember { ShownFor(subject) }
    if (shown.subject != subject) {
        if (!keeps || shown.use.used) shown.use = FieldUse()
        shown.subject = subject
    }
    key(shown.use) { field(shown.use) }
}

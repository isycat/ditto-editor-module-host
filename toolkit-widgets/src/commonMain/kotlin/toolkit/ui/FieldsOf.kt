package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key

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
 * the one it shows by then. The subject before may be gone by the time (deleted, as the selection moves on): what sets
 * the value should then do nothing.
 */
@Composable
fun FieldsOf(subject: Any?, content: @Composable () -> Unit) = CompositionLocalProvider(LocalSubject provides subject, content = content)

/** A [field] made anew for each subject ([FieldsOf]): the one before, going, sets what was typed in it as one the keyboard leaves. */
@Composable
internal fun forSubject(field: @Composable () -> Unit) = key(LocalSubject.current) { field() }

// Compose says whether text here can be selected (SelectionContainer, DisableSelection) only through a local of its own.
// Were it gone, this would not compile; LabelSharedTest checks that it still tells the two apart.
@file:Suppress("INVISIBLE_REFERENCE")

package toolkit.ui

import androidx.compose.foundation.text.selection.LocalSelectionRegistrar
import androidx.compose.runtime.Composable

/** Whether text here can be selected, as within a [androidx.compose.foundation.text.selection.SelectionContainer]. */
@Composable
internal fun selectable(): Boolean = LocalSelectionRegistrar.current != null

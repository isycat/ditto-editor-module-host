package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import toolkit.text.loc

/** How tall a document's toolbar is, under its tab. */
val DOCUMENT_TOOLBAR_HEIGHT = 36.dp

/** How wide a preferences page's names are in English ([forWords]). */
private val LABELS = 200.dp

/**
 * The top of a preferences page: what it holds, or its search, then "Reset this page" at the right, in the same place
 * and words on every page, enabled only while something on the page differs from the defaults.
 */
@Composable
fun PreferencesPageHeader(resetTip: String, enabled: Boolean, onReset: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        content()
        Spacer(Modifier.width(8.dp))
        Tip(resetTip) { Button("Reset this page".loc, icon = Icons.Reset, enabled = enabled, onClick = onReset) }
    }
}

/**
 * A preference's row: its name, its control, and, while it differs from the defaults ([defaultName]), a way
 * back to that, as the inspector's rows have.
 */
@Composable
fun PreferenceRow(
    label: String,
    tooltip: String,
    changed: Boolean,
    defaultName: String,
    onReset: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) = PreferenceRow(label, tooltip, changed, defaultName, onReset, wraps = false, content)

/** As the other [PreferenceRow], growing taller for content that [wraps], as a sentence beside its name, which stands beside the first line. */
@Composable
fun PreferenceRow(
    label: String,
    tooltip: String,
    changed: Boolean,
    defaultName: String,
    onReset: () -> Unit,
    wraps: Boolean,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    FieldRow(label, tooltip, labelWidth = LABELS.forWords(), labelColor = if (changed) Theme.colors.text else null, wraps = wraps, reset = RowReset(defaultName, changed, onReset), content = content)
}


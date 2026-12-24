package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import toolkit.text.loc

/** What went wrong (or with [icon], what was done), across the top of the window's content, with a button putting it away. */
@Composable
fun ProblemBar(problem: String, modifier: Modifier, icon: ImageVector = Icons.Warning, onDismiss: () -> Unit) {
    Row(
        modifier.padding(top = 10.dp).background(Theme.colors.panelRaised).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, tint = if (icon == Icons.Warning) Theme.colors.warning else Theme.colors.accent)
        Spacer(Modifier.width(8.dp))
        Label(problem, Modifier.weight(1f, fill = false), maxLines = 2)
        Spacer(Modifier.width(8.dp))
        IconButton(Icons.Close, "Put this away".loc) { onDismiss() }
    }
}

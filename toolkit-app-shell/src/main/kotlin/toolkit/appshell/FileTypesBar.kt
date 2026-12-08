package toolkit.appshell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import toolkit.text.loc
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.Theme

/**
 * A program's offer to open its files ([FileTypesOffer]), as a bar across the top of the window it shows in, in
 * the window itself, as IDEs make such offers: the question, "Don't ask again", Not now and Yes. It takes its height only
 * while the offer stands; a failure to take the files says why in its place. [onChanged] hears what taking them changed.
 */
@Composable
fun FileTypesBar(offer: FileTypesOffer, onChanged: (List<String>) -> Unit = {}) {
    if (!offer.asking) return
    val scope = rememberCoroutineScope()
    val colors = Theme.colors
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(40.dp).background(colors.panelRaised).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val failure = offer.failure
            Icon(if (failure == null) Icons.Directory else Icons.Warning, size = 14.dp, tint = if (failure == null) colors.accent else colors.warning)
            Spacer(Modifier.width(10.dp))
            Label(
                failure ?: offer.question,
                Modifier.weight(1f), style = Theme.type.body, color = if (failure == null) colors.text else colors.warning, maxLines = 1,
            )
            Spacer(Modifier.width(12.dp))
            if (failure == null) {
                // The box and its words tick together, as a checkbox's label does.
                Row(
                    Modifier.clickable(enabled = !offer.working) { offer.dontAskAgain = !offer.dontAskAgain }.pointerHoverIcon(PointerIcon.Hand),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(offer.dontAskAgain, { if (!offer.working) offer.dontAskAgain = it })
                    Spacer(Modifier.width(6.dp))
                    Label("Don't ask again".loc, style = Theme.type.small, color = colors.textSecondary)
                }
                Spacer(Modifier.width(14.dp))
                Button("Not now".loc, enabled = !offer.working, onClick = offer::decline)
                Spacer(Modifier.width(8.dp))
                Button(offer.answer, primary = true, enabled = !offer.working) {
                    scope.launch { offer.accept().takeIf { it.isNotEmpty() }?.let(onChanged) }
                }
            } else {
                Button("Close".loc, onClick = offer::decline)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
    }
}

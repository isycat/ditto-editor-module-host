package toolkit.appshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch

/**
 * A program's offer to open its files ([FileTypesOffer]), as the notice every other message is
 * ([com.isycat.compose.ditto.FileTypesBar]): the question, "Don't ask again", Not now and Yes. It is there only
 * while the offer stands; a failure to take the files says why in its place. [onChanged] hears what taking them changed.
 */
@Composable
fun FileTypesBar(offer: FileTypesOffer, modifier: Modifier = Modifier, onChanged: (List<String>) -> Unit = {}) {
    if (!offer.asking) return
    val scope = rememberCoroutineScope()
    com.isycat.compose.ditto.FileTypesBar(
        offer.program, offer.types,
        onDecline = { never ->
            offer.dontAskAgain = never
            offer.decline()
        },
        onAccept = { never ->
            offer.dontAskAgain = never
            scope.launch { offer.accept().takeIf { it.isNotEmpty() }?.let(onChanged) }
        },
        modifier, offer.failure, offer.working, offer.question, offer.answer,
    )
}

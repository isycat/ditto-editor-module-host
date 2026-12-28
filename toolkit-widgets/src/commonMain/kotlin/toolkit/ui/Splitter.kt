package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Splitter as DittoSplitter

/**
 * The edge between two parts of a pane, dragged to give one more of the room: [onDrag] is told how far the pointer
 * went, in pixels, between [onStart] and [onEnd], and [onReset], where there is one, that the edge was
 * double-clicked, which puts it back where it stands by default. Between docked parts it is one [line], as the design has it;
 * without, 2 of ground.
 */
@Composable
fun Splitter(
    vertical: Boolean, modifier: Modifier = Modifier, onStart: () -> Unit = {}, onEnd: () -> Unit = {}, onReset: (() -> Unit)? = null, line: Boolean = false,
    onDrag: (Float) -> Unit,
) {
    val density = LocalDensity.current
    val gone = remember { arrayOf(0.dp) }
    DittoSplitter(
        vertical, { first, by ->
            if (first) onStart() else onDrag(with(density) { (by - gone[0]).toPx() })
            gone[0] = by
        },
        { onReset?.invoke() }, modifier, onEnd, line,
    )
}

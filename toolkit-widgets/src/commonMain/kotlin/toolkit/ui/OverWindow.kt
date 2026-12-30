package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.isycat.compose.ditto.LocalQuestions

/**
 * A dialog of the design ([com.isycat.compose.ditto.Dialog], [com.isycat.compose.ditto.DialogFrame]) over the whole window
 * it is composed in, which it shades and blurs: a layer of that window, never one of its own. It has the keyboard to
 * itself: what it leaves reaches nothing behind it, not the window's own keys. What sees each of the window's keys first
 * ([LocalLayerKeys]) sees its keys too, then [onPreviewKey].
 */
@Composable
fun OverWindow(onPreviewKey: (KeyEvent) -> Boolean = { false }, dialog: @Composable () -> Unit) {
    val first = LocalLayerKeys.current
    val text = LocalTextFocus.current
    val over = LocalDialogsOver.current
    DisposableEffect(text, over) {
        text?.dialogOpened()
        over?.opened()
        onDispose {
            text?.dialogClosed()
            over?.closed()
        }
    }
    Popup(
        popupPositionProvider = WholeWindow,
        onDismissRequest = null,
        properties = PopupProperties(focusable = true),
        onPreviewKeyEvent = { first(it) || onPreviewKey(it) },
        // The program hears a key it had held as the dialog opened let go.
        onKeyEvent = { it.type != KeyEventType.KeyUp },
    ) { CompositionLocalProvider(LocalInDialog provides true, LocalQuestions provides null) { EditorTheme { PlacedPopup(dialog) } } }
}

/** Whether this is in a dialog of [OverWindow], which blurs what is behind it: its theme does not hold it as what is behind. */
internal val LocalInDialog = staticCompositionLocalOf { false }

/** Lies over the whole window a popup is composed in. */
internal object WholeWindow : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset = IntOffset.Zero
}

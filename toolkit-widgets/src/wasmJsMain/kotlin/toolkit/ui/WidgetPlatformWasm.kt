package toolkit.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.fromKeyword

/** A page draws its interface on one canvas: tips and popups are layers of it. */
internal actual val platformWidgets: WidgetPlatform = PageWidgets

/** [InWindow], with the browser's own open hand. */
private object PageWidgets : WidgetPlatform by InWindow {
    @OptIn(ExperimentalComposeUiApi::class)
    override val grabPointer: PointerIcon = PointerIcon.fromKeyword("grab")
}

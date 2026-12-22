package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * Where the popups drawn as layers of one window stand in it, in device pixels ([PlacedPopup]). What the system draws
 * over the interface, as a window embedded in the program's, stands over its layers too: it reads here whether a popup
 * needs its place ([over]).
 */
class PopupPlaces {
    private val places = mutableStateMapOf<Any, Rect>()

    /** Whether a popup open now overlaps [area] of the window. */
    fun over(area: Rect): Boolean = places.values.any { it.overlaps(area) }

    internal fun put(popup: Any, at: Rect) {
        places[popup] = at
    }

    internal fun remove(popup: Any) {
        places.remove(popup)
    }
}

/** The window's own popups' places, where something in it asks for them; null where nothing does. */
val LocalPopupPlaces: ProvidableCompositionLocal<PopupPlaces?> = staticCompositionLocalOf { null }

/** A popup's [content], its place kept in [LocalPopupPlaces] while it is open: what every [WidgetPlatform.Popup] shows its content in. */
@Composable
fun PlacedPopup(content: @Composable () -> Unit) {
    val places = LocalPopupPlaces.current ?: return content()
    val popup = remember { Any() }
    DisposableEffect(places) { onDispose { places.remove(popup) } }
    Box(Modifier.onGloballyPositioned { places.put(popup, it.boundsInWindow()) }, propagateMinConstraints = true) { content() }
}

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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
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

    private val notices = mutableStateMapOf<Any, Rect>()

    /**
     * What is left of [area] under the notices over it ([PlacedNotice]): a notice stands at the window's top for as long
     * as the person leaves it, and takes no more than the strip it is in.
     */
    fun underNotices(area: Rect): Rect {
        val foot = notices.values.filter { it.overlaps(area) }.maxOfOrNull { it.bottom } ?: return area
        return area.copy(top = foot.coerceAtMost(area.bottom))
    }

    /** Where the notices over [area] stand, for what shows the rest of it round them. */
    fun noticesOver(area: Rect): List<Rect> = notices.values.filter { it.overlaps(area) }

    /** Where the window's notices stand, all but [own]. */
    internal fun noticesBut(own: Any): List<Rect> = notices.filterKeys { it !== own }.values.toList()

    internal fun putNotice(notice: Any, at: Rect) {
        notices[notice] = at
    }

    internal fun removeNotice(notice: Any) {
        notices.remove(notice)
    }

    internal fun put(popup: Any, at: Rect) {
        places[popup] = at
    }

    internal fun remove(popup: Any) {
        places.remove(popup)
    }
}

/** The window's own popups' places, where something in it asks for them; null where nothing does. */
val LocalPopupPlaces: ProvidableCompositionLocal<PopupPlaces?> = staticCompositionLocalOf { null }

/** Told of each press of the mouse and turn of its wheel in a popup of the window's, before the popup hears it: what the window tells of its own. */
val LocalLayerPresses: ProvidableCompositionLocal<() -> Unit> = staticCompositionLocalOf { {} }

/** A popup's [content], its place kept in [LocalPopupPlaces] while it is open: what every [WidgetPlatform.Popup] shows its content in. */
@Composable
fun PlacedPopup(content: @Composable () -> Unit) {
    val places = LocalPopupPlaces.current ?: return content()
    val popup = remember { Any() }
    DisposableEffect(places) { onDispose { places.remove(popup) } }
    Box(Modifier.tellsPresses(LocalLayerPresses.current).onGloballyPositioned { places.put(popup, it.boundsInWindow()) }, propagateMinConstraints = true) { content() }
}

/** Tells [pressed] of each press and turn of the wheel, before what hears them ([LocalLayerPresses]). */
internal fun Modifier.tellsPresses(pressed: () -> Unit): Modifier = pointerInput(pressed) {
    awaitPointerEventScope {
        while (true) {
            val type = awaitPointerEvent(PointerEventPass.Initial).type
            if (type == PointerEventType.Press || type == PointerEventType.Scroll) pressed()
        }
    }
}

/** A notice's [content], its place kept in [LocalPopupPlaces] as [notice]'s while it shows. */
@Composable
internal fun PlacedNotice(modifier: Modifier, notice: Any = remember { Any() }, content: @Composable () -> Unit) {
    val places = LocalPopupPlaces.current
    DisposableEffect(places) { onDispose { places?.removeNotice(notice) } }
    Box(modifier.onGloballyPositioned { if (it.size.height > 0) places?.putNotice(notice, it.boundsInWindow()) else places?.removeNotice(notice) }) { content() }
}

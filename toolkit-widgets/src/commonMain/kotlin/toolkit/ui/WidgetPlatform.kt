package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.isycat.compose.ditto.Resizes
import kotlin.math.roundToInt

/**
 * What the widgets ask of the platform they draw on, where platforms differ: where a tip or a popup shows, whether a
 * popup's shadow can, and the pointer for dragging across. The widgets themselves are the same everywhere.
 *
 * On the desktop toolkit-ui gives its own (as a [java.util.ServiceLoader] service): tips and popups as layers of the
 * one window, as its host draws them. Elsewhere, as in a browser, [InWindow]: every tip and popup a layer of the one
 * surface the interface draws on.
 */
interface WidgetPlatform {
    /** The pointer shown over what drags across, as a dial or a column's edge. */
    val acrossPointer: PointerIcon

    /** The pointer shown over what drags up and down, as the edge between a panel and the one under it. */
    val upDownPointer: PointerIcon

    /** The pointer over what is taken hold of and carried: an open hand, or the pointing one where the system has no other. */
    val grabPointer: PointerIcon get() = PointerIcon.Hand

    /** Whether a popup can draw its shadow, what lies under it showing through round it. */
    val popupShadows: Boolean

    /**
     * Shows [content] [offset] from the pointer, which is at [pointer] in the layout it tips, as a tip shows; where the
     * pointer can stray without that layout seeing it go (out of the window), the platform calls [onStray] as it does.
     */
    @Composable
    fun Tip(offset: DpOffset, pointer: Offset, onStray: () -> Unit, content: @Composable () -> Unit)

    /** Shows [content] where [placement] puts it, as [EditorPopup] asks, in the editor's theme. */
    @Composable
    fun Popup(
        placement: PopupPositionProvider,
        onDismissRequest: (() -> Unit)?,
        focusable: Boolean,
        onPreviewKeyEvent: ((KeyEvent) -> Boolean)?,
        content: @Composable () -> Unit,
    )
}

/**
 * What sees each key before whatever has the keyboard as a layer over the window: a menu, a dialog, quick search. Such a
 * layer takes the window's keys, so what the window does with one whatever has the keyboard, as F12's feedback card, is
 * given here by a window whose keys come through Compose. Where the platform hands the window its keys first (the
 * JVM's), none is needed.
 */
val LocalLayerKeys = staticCompositionLocalOf<(KeyEvent) -> Boolean> { { false } }

/** The platform the widgets draw on now. */
val widgetPlatform: WidgetPlatform get() = platformWidgets

/** The platform's own, else [InWindow]. */
internal expect val platformWidgets: WidgetPlatform

/** Tips and popups as layers of the one surface the interface draws on: a browser page's canvas, say. */
object InWindow : WidgetPlatform {
    // The ditto parts' own on every platform: arrows, never the hand.
    override val acrossPointer: PointerIcon get() = Resizes.Across.pointer

    override val upDownPointer: PointerIcon get() = Resizes.UpDown.pointer

    /** None: the menus draw no shadow, on a page as on the desktop. */
    override val popupShadows: Boolean get() = false

    @Composable
    override fun Tip(offset: DpOffset, pointer: Offset, onStray: () -> Unit, content: @Composable () -> Unit) {
        // Beside the pointer, kept inside the window: below it where it fits, above it where not. Nothing in it takes
        // the pointer. The widget it tips sees the pointer go, as everything here is drawn on the one surface.
        val density = LocalDensity.current
        val provider = remember(pointer, offset, density) {
            with(density) { BesidePointer(pointer, IntOffset(offset.x.roundToPx(), offset.y.roundToPx()), 4.dp.roundToPx()) }
        }
        androidx.compose.ui.window.Popup(popupPositionProvider = provider, properties = PopupProperties(focusable = false)) { EditorTheme(content) }
    }

    @Composable
    override fun Popup(
        placement: PopupPositionProvider,
        onDismissRequest: (() -> Unit)?,
        focusable: Boolean,
        onPreviewKeyEvent: ((KeyEvent) -> Boolean)?,
        content: @Composable () -> Unit,
    ) {
        val first = LocalLayerKeys.current
        androidx.compose.ui.window.Popup(
            popupPositionProvider = placement,
            onDismissRequest = onDismissRequest,
            properties = PopupProperties(focusable = focusable),
            onPreviewKeyEvent = if (focusable) ({ first(it) || onPreviewKeyEvent?.invoke(it) == true }) else onPreviewKeyEvent,
        ) { EditorTheme { PlacedPopup(content) } }
    }
}

/**
 * [offset] from the pointer at [pointer] in the layout it shows from, kept inside the window: below the pointer where
 * there is room, else [gap] above it.
 */
private class BesidePointer(private val pointer: Offset, private val offset: IntOffset, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.left + pointer.x.roundToInt()
        val y = anchorBounds.top + pointer.y.roundToInt()
        val left = (x + offset.x).coerceAtMost(windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val below = y + offset.y
        val top = if (below + popupContentSize.height <= windowSize.height) below else (y - popupContentSize.height - gap).coerceAtLeast(0)
        return IntOffset(left, top)
    }
}

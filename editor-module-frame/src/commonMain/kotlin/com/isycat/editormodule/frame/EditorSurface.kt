package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.isycat.editormodule.extension.LocalDocumentShown
import kotlin.math.roundToInt
import toolkit.ui.LocalPopupPlaces

/**
 * A child view's position in the host's client area, in device pixels. The parent belongs to the host: the window as its
 * system names it (an X11 window, an HWND, an NSView), and in a browser always 1, the page.
 */
data class EditorBounds(val parent: Long, val x: Int, val y: Int, val width: Int, val height: Int, val density: Float) {
    init {
        require(parent != 0L && width > 0 && height > 0 && density > 0 && density.isFinite())
    }
}

/** The window an embedded view goes in ([EditorBounds.parent]); 0 while it can take none. */
internal val LocalEditorParent = staticCompositionLocalOf<() -> Long> { { 0L } }

/** A document supplies its surface once. Hidden tabs and removed views release their place. */
fun interface EditorSurface {
    /** Queue the latest position, or hide on null. Never call into another runtime on the layout thread. */
    fun place(bounds: EditorBounds?)
}

internal class Placement(private val surface: EditorSurface) {
    private var last: EditorBounds? = null

    fun update(next: EditorBounds?) {
        if (next != last) {
            last = next
            surface.place(next)
        }
    }
}

/** Position the embedded editor only while its tab is visible, unobscured by a host overlay or a popup, and nonempty. */
@Composable
fun EmbeddedEditor(surface: EditorSurface, modifier: Modifier = Modifier) {
    val parent = LocalEditorParent.current
    val popups = LocalPopupPlaces.current
    val shown = LocalDocumentShown.current && !LocalEmbeddedObscured.current()
    val focusHost = LocalHostFocus.current
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val placement = remember(surface, parent, shown) { Placement(surface) }
    DisposableEffect(placement) {
        onDispose {
            placement.update(null)
            if (shown) focusHost()
        }
    }
    if (!shown) return
    var area by remember(placement) { mutableStateOf<EditorBounds?>(null) }
    // The system draws the editor's own window, and a browser its element, over every layer of this one: over a popup it would hide the popup.
    val covered by remember(placement, popups) {
        derivedStateOf { area?.let { at -> popups?.over(Rect(Offset(at.x.toFloat(), at.y.toFloat()), Size(at.width.toFloat(), at.height.toFloat()))) } == true }
    }
    // Under a notice it gives up the strip that stands in.
    val shows by remember(placement, popups) {
        derivedStateOf {
            val at = area
            if (at == null || covered || popups == null) return@derivedStateOf at.takeUnless { covered }
            val left = popups.underNotices(Rect(Offset(at.x.toFloat(), at.y.toFloat()), Size(at.width.toFloat(), at.height.toFloat())))
            val top = kotlin.math.ceil(left.top).toInt()
            at.takeIf { top == at.y } ?: at.copy(y = top, height = at.y + at.height - top).takeIf { it.height > 0 }
        }
    }
    LaunchedEffect(placement, shows) { placement.update(shows) }
    Box(modifier.onGloballyPositioned { coordinates ->
        val at = coordinates.boundsInWindow()
        val left = at.left.roundToInt()
        val top = at.top.roundToInt()
        val width = at.right.roundToInt() - left
        val height = at.bottom.roundToInt() - top
        val handle = parent()
        area = if (handle == 0L || width <= 0 || height <= 0) null else EditorBounds(handle, left, top, width, height, density)
        // At once, not a frame after the layout it follows.
        placement.update(shows)
    })
}

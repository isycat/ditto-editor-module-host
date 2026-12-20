package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.isycat.editormodule.extension.LocalDocumentShown
import kotlin.math.roundToInt

/** A child view's position in the host's client area, in device pixels. The parent belongs to the host. */
data class EditorBounds(val parent: Long, val x: Int, val y: Int, val width: Int, val height: Int, val density: Float) {
    init {
        require(parent != 0L && width > 0 && height > 0 && density > 0 && density.isFinite())
    }
}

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

/** Position the embedded editor only while its tab is visible, unobscured by a host overlay, and nonempty. */
@Composable
fun EmbeddedEditor(surface: EditorSurface, modifier: Modifier = Modifier) {
    val parent = LocalEditorParent.current
    val shown = LocalDocumentShown.current && !LocalEmbeddedObscured.current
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
    Box(modifier.onGloballyPositioned { coordinates ->
        val at = coordinates.boundsInWindow()
        val left = at.left.roundToInt()
        val top = at.top.roundToInt()
        val width = at.right.roundToInt() - left
        val height = at.bottom.roundToInt() - top
        val handle = parent()
        placement.update(if (handle == 0L || width <= 0 || height <= 0) null
            else EditorBounds(handle, left, top, width, height, density))
    })
}

package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs

/** What a program's own window shows, and what asks it to close. */
internal class WindowContent(
    val onCloseRequest: ((quit: () -> Unit) -> Unit)?,
    val draw: @Composable () -> Unit,
) {
    /** Called once, from within the first frame it is drawn in. */
    var onDrawn: (() -> Unit)? = null
}

/**
 * What a program's own window shows, which another content may take the place of ([become]) with nothing blank between:
 * the new one is composed, laid out at the size it is coming to and drawn under the old one, which stays the one seen;
 * once drawn, the window itself changes, and the frame at its new size shows the new one alone.
 */
internal class WindowContents(first: WindowContent) {
    /** The content the person sees, or that has just given way to [next]. */
    var shown: WindowContent by mutableStateOf(first)
        private set

    /** Device pixels per dp where the window stands. */
    var scale = 1f
        private set

    private var next: Next? by mutableStateOf(null)

    /** A content on its way: laid out at [size], and seen once the window [arrives] there. */
    private class Next(val content: WindowContent, val size: IntSize) {
        /** The window is changing: its first frame at about [size] shows this content. */
        var changing by mutableStateOf(false)

        /** The window changed, whatever size its system gave it. */
        var arrived by mutableStateOf(false)

        fun seenAt(window: IntSize) = arrived ||
            (changing && abs(window.width - size.width) <= NEAR && abs(window.height - size.height) <= NEAR)
    }

    /** Draws [content] unseen at [size], then calls [onDrawn] from within that frame; a content still on its way gives way to it. */
    fun prepare(content: WindowContent, size: IntSize, onDrawn: () -> Unit) {
        content.onDrawn = onDrawn
        next = Next(content, size)
    }

    /** Whether [content] is still the one on its way. */
    fun awaits(content: WindowContent): Boolean = next?.content === content

    /** The window changes for the content on its way now. */
    fun changing() {
        next?.changing = true
    }

    /** The window changed: the content on its way is the one shown, and the old one leaves. */
    fun arrived() {
        val next = next ?: return
        next.arrived = true
        shown = next.content
        this.next = null
    }

    @Composable
    fun Show() {
        val next = next
        val shown = shown
        val density = LocalDensity.current.density
        SideEffect { scale = density }
        Layout(content = {
            // Each content under its own key at one place in the code, so one on its way keeps its state as it is shown.
            for (content in if (next == null) listOf(shown) else listOf(shown, next.content)) key(content) {
                Box(
                    Modifier.drawWithContent {
                        drawContent()
                        content.onDrawn?.let { drawn ->
                            content.onDrawn = null
                            drawn()
                        }
                    },
                    propagateMinConstraints = true,
                ) { content.draw() }
            }
            // Between the two; black, as what a content leaves undrawn is on the window alone.
            if (next != null) Spacer(Modifier.drawBehind { drawRect(Color.Black) })
        }) { measurables, constraints ->
            val window = IntSize(constraints.maxWidth, constraints.maxHeight)
            val seen = next?.seenAt(window) == true
            val coming = next?.let {
                measurables[1].measure(if (seen) constraints else Constraints(maxWidth = it.size.width, maxHeight = it.size.height))
            }
            val now = if (seen) null else measurables[0].measure(constraints)
            val cover = if (seen || next == null) null else measurables[2].measure(Constraints.fixed(window.width, window.height))
            layout(window.width, window.height) {
                coming?.place(0, 0)
                cover?.place(0, 0, zIndex = 1f)
                now?.place(0, 0, zIndex = 2f)
            }
        }
    }

    private companion object {
        /** How far from the size a content was laid out at the window's may be, in device pixels, for the system to have given it that one. */
        const val NEAR = 4
    }
}

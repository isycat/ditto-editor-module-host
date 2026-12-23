package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.SubcomposeLayoutState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalPlatformPrefetchScheduler
import androidx.compose.ui.platform.PlatformPrefetchRequest
import androidx.compose.ui.platform.PlatformPrefetchRequestScope
import androidx.compose.ui.platform.PlatformPrefetchScheduler
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs

/** What a program's own window shows, and what asks it to close. */
internal class WindowContent(
    val onCloseRequest: ((quit: () -> Unit) -> Unit)?,
    draw: @Composable () -> Unit,
) {
    /** Called once, from within the first frame it is drawn in. */
    var onDrawn: (() -> Unit)? = null

    /** Its composition, one and the same from the first time it is composed: what [WindowContents] composes it by. */
    val slot: @Composable () -> Unit = {
        Box(
            Modifier.drawWithContent {
                drawContent()
                onDrawn?.let { drawn ->
                    onDrawn = null
                    drawn()
                }
            },
            propagateMinConstraints = true,
        ) { draw() }
    }
}

/**
 * What a program's own window shows, which another content may take the place of ([become]) with nothing blank between:
 * the new one is composed, laid out at the size it is coming to and drawn under the old one, which stays the one seen;
 * once drawn, the window itself changes, and the frame at its new size shows the new one alone.
 */
@OptIn(InternalComposeUiApi::class)
internal class WindowContents(
    first: WindowContent,
    /** How each content draws its own file picker ([runWindow]); null for the system's dialogs. */
    val files: toolkit.ui.FilesInWindow? = null,
) {
    /** The content the person sees, or that has just given way to [next]. */
    var shown: WindowContent by mutableStateOf(first)
        private set

    /** Device pixels per dp where the window stands. */
    var scale = 1f
        private set

    /** Whether the window is to be on the screen ([OwnWindow.visible]), which any thread sets. */
    var visible by toolkit.text.processStateOf(true)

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
        // Its composition goes on from where it is, as part of the window's own.
        ahead.remove(content)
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
        prefetch = LocalPlatformPrefetchScheduler.current
        SubcomposeLayout(state) { constraints ->
            val window = IntSize(constraints.maxWidth, constraints.maxHeight)
            // Both stay composed while one gives way to the other, the old one leaving once the window changed.
            val old = subcompose(shown, shown.slot).single()
            val new = next?.let { subcompose(it.content, it.content.slot).single() }
            val seen = next?.seenAt(window) == true
            val coming = new?.measure(if (seen) constraints else unseen(next.size))
            val now = if (seen) null else old.measure(constraints)
            // Between the two; black, as what a content leaves undrawn is on the window alone.
            val cover = if (seen || next == null) null else {
                subcompose(COVER) { Spacer(Modifier.drawBehind { drawRect(Color.Black) }) }.single().measure(Constraints.fixed(window.width, window.height))
            }
            layout(window.width, window.height) {
                coming?.place(0, 0)
                cover?.place(0, 0, zIndex = 1f)
                now?.place(0, 0, zIndex = 2f)
            }
        }
    }

    private val state = SubcomposeLayoutState()
    private var prefetch: PlatformPrefetchScheduler? = null

    /** The contents composed before they are asked for ([ahead]). */
    private val ahead = HashMap<WindowContent, Ahead>()

    /**
     * Composes [content] and lays it out at [size] in the time between the window's frames, piece by piece, without
     * showing it: [prepare] then shows that composition, finishing it where it is not yet.
     */
    fun ahead(content: WindowContent, size: IntSize) {
        // None before the window's first composition: the content is then composed as it is asked for.
        val prefetch = prefetch ?: return
        ahead[content] = Ahead(content, size).also(prefetch::scheduleHighPriorityPrefetch)
    }

    /** Lets go of [content], composed [ahead] and not to be shown. */
    fun drop(content: WindowContent) {
        ahead.remove(content)?.drop()
    }

    private inner class Ahead(private val content: WindowContent, private val size: IntSize) : PlatformPrefetchRequest {
        private var composing: SubcomposeLayoutState.PausedPrecomposition? = null
        private var composed: SubcomposeLayoutState.PrecomposedSlotHandle? = null

        /** One piece, in the time there is; whether there is more to do. */
        override fun PlatformPrefetchRequestScope.execute(): Boolean {
            // Asked for meanwhile, or dropped.
            if (ahead[content] !== this@Ahead) return false
            composed?.let { handle ->
                // The layout is one piece, in a time of its own.
                for (i in 0 until handle.placeablesCount) handle.premeasure(i, unseen(size))
                return false
            }
            val composing = composing ?: state.createPausedPrecomposition(content, content.slot).also { composing = it }
            if (!composing.isComplete && !composing.resume { availableTimeNanos() <= 0 }) return true
            composed = composing.apply()
            return true
        }

        fun drop() {
            composed?.dispose() ?: composing?.cancel()
        }
    }

    /** What a content not yet seen is measured by, for a window of [size]. */
    private fun unseen(size: IntSize) = Constraints(maxWidth = size.width, maxHeight = size.height)

    private companion object {
        /** The slot of what stands between the content seen and the one on its way. */
        val COVER = Any()

        /** How far from the size a content was laid out at the window's may be, in device pixels, for the system to have given it that one. */
        const val NEAR = 4
    }
}

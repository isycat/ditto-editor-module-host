package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.SidePlaces
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.LocalDocumentShown
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import toolkit.ui.Splitter
import toolkit.ui.TabSplit
import toolkit.ui.TabStrip
import toolkit.ui.TabWindow
import kotlin.math.roundToInt

/** What marks the edge between a window's two sides. */
internal const val SIDES_EDGE_TAG = "sides-edge"

/** How much of the document's area, at its right, takes a tab let go there to show it beside the rest. */
private const val SPLIT_PART = 0.35f

/** The least width either side is dragged to; under half of it the side folds away. */
private val LEAST_SIDE = 220.dp

/** The sides of the window its bar and its documents are drawn in; null outside a window's screen. */
internal val LocalWindowSides = staticCompositionLocalOf<WindowSides?> { null }

/**
 * What a window's title bar and its documents share of its two sides: where they lie, each one's row of tabs, and a tab
 * pulled off the bar, with where it would go let go there.
 */
@Stable
internal class WindowSides(private val state: HostDocuments, private val program: EditorProgram, private val torn: TabWindow<EditorDocument>?) {
    val places = SidePlaces()

    /** Each side's row of tabs, the second's by true. */
    val strips = mutableStateMapOf<Boolean, TabStrip>()

    /** The documents' whole area in the window, in its pixels. */
    var area = Rect.Zero

    /** Whether the window is a phone's, which shows one document whatever its split. */
    var touch by mutableStateOf(false)

    /** The keys held as the pointer last did anything on the bar, a tab pulled off it included. */
    var held: PointerKeyboardModifiers? = null

    /** Whether the key that copies what is dragged is held, as for files (Option on a Mac, Ctrl elsewhere): a tab let go then stays, its document showing on the other side too. */
    private val copies: Boolean get() = held?.let { if (state.settings.keymap.mac) it.isAltPressed else it.isCtrlPressed } == true

    private var carried: Pair<EditorDocument, Offset>? by mutableStateOf(null)

    /** Whether a tab let go on the documents' area can show beside the rest there. */
    val splits: Boolean get() = program.splits && !touch

    /** Whether the window shows two sides now. */
    val shown: Boolean get() = !touch && state.splitOf(torn).split

    /** The side at a place in the window, the second by true; null where neither is, or it shows one. */
    fun at(place: Offset): Boolean? = if (!shown) null else if (places.second?.contains(place) == true) true else if (places.first?.contains(place) == true) false else null

    /** Hears where a tab pulled off the bar is; null once it is on the bar again or let go. */
    fun carries(document: EditorDocument, at: Offset?) {
        carried = at?.let { document to it }
    }

    /** What lights up as where the tab pulled off the bar would go; null where it would go nowhere among the documents. */
    val lit: Rect? get() = carried?.let { (document, at) -> dropOf(document, at) }

    /** Whether [document] let go on the other side stays on its own too: with the key held that copies, or as the only one there is to show beside itself. */
    private fun twice(document: EditorDocument): Boolean =
        state.showsTwice(document) && (copies || !state.splitOf(torn).split && !state.windows.splits(document))

    /** The part of the documents' area that takes [document] let go [at] in the window. */
    private fun dropOf(document: EditorDocument, at: Offset): Rect? {
        if (!splits || !area.contains(at) || document.coversWindow || state.frontOf(torn)?.coversWindow == true) return null
        val split = state.splitOf(torn)
        if (!split.split) {
            if (!state.windows.splits(document) && !twice(document) || at.x < area.right - area.width * SPLIT_PART) return null
            return Rect(area.left + area.width * split.share, area.top, area.right, area.bottom)
        }
        val other = !state.windows.inSecond(document)
        return (if (other) places.second else places.first)?.takeIf { split.folded != other && it.contains(at) }
    }

    /**
     * [document]'s tab, of the [second] side's row or the first's, was let go [at] in the window: among the other side's
     * tabs or on its document it moves there, and on the right part of the only one it splits. It shows on both sides where
     * it is let go to stay on its own too ([twice]). Whether it did any.
     */
    fun letGo(document: EditorDocument, at: Offset, second: Boolean?): Boolean {
        if (second != null) strips[!second]?.places?.takeIf { it.area?.contains(at) == true }?.let { bar ->
            // The first side's row has the middle's panels before its documents.
            val before = if (second && torn == null) state.docks.tabs.getValue(com.isycat.editormodule.host.Dock.CENTER).size else 0
            val index = (bar.indexAt(at.x) - before).coerceAtLeast(0)
            if (twice(document)) state.showTwice(document, index) else state.moveInto(document, torn, index, !second)
            return true
        }
        if (dropOf(document, at) == null) return false
        if (twice(document)) return state.showTwice(document)
        if (second == null) return state.split(document)
        state.moveInto(document, torn, Int.MAX_VALUE, !second)
        return true
    }
}

/**
 * The documents of the window [torn] is, the main one for null: the one it [works] on, or two side by side with an edge
 * between them that drags. Dragged under half its least width a side folds away, the edge staying to pull it back; a
 * double press puts the edge back in the middle. A press on a side, or the keyboard coming to it, has it in use.
 *
 * [content] draws one side, the second by true, both by null, with its document, whether it is in use and whether it is out of sight. A side goes
 * on as it was, its document not composed anew, as the other comes and goes.
 */
@Composable
internal fun DocumentSides(
    state: HostDocuments, torn: TabWindow<EditorDocument>?, sides: WindowSides?, works: EditorDocument?, covered: Boolean,
    content: @Composable (second: Boolean?, shown: EditorDocument?, inUse: Boolean, hidden: Boolean) -> Unit,
) {
    val split = state.splitOf(torn)
    val touch = Ditto.touch
    val two = split.split && !touch
    val density = LocalDensity.current
    // How wide both are, as laid out last, and where the edge has been dragged to, in pixels.
    val room = remember { floatArrayOf(1f, 0f) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { sides?.area = it.inWindow() }) {
        Layout(
            content = {
                for (second in if (two) listOf(false, true) else listOf(false)) key(if (second) split.secondKey else split.firstKey) {
                    val inUse = !two || split.inSecond == second
                    val folded = two && split.folded == second
                    val shown = if (inUse) works else split.frontOf(second)
                    val place = Modifier.layoutId(second).onGloballyPositioned { sides?.places?.put(second, it.inWindow()) }
                    Box(place.then(if (two) Modifier.turnsTo(state, torn, second) else Modifier)) {
                        InSight(!folded, Modifier.fillMaxSize()) {
                            DocumentShown(!folded && LocalDocumentShown.current) { content(if (two) second else null, shown, inUse, covered) }
                        }
                    }
                }
                if (two) Box(Modifier.layoutId(EDGE).testTag(SIDES_EDGE_TAG)) {
                    Splitter(
                        vertical = true,
                        onStart = { room[1] = split.edge() * room[0] },
                        onEnd = state::keepSplit,
                        onReset = {
                            state.windows.unfold(torn)
                            split.share = TabSplit.HALF
                            state.keepSplit()
                        },
                    ) { by ->
                        room[1] += by
                        val least = with(density) { LEAST_SIDE.toPx() }.coerceAtMost(room[0] / 2)
                        when {
                            room[1] < least / 2 -> state.windows.fold(torn, second = false)
                            room[1] > room[0] - least / 2 -> state.windows.fold(torn, second = true)
                            else -> {
                                state.windows.unfold(torn)
                                split.share = room[1].coerceIn(least, room[0] - least) / room[0]
                            }
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) { measurables, constraints ->
            val height = constraints.maxHeight
            val edge = measurables.firstOrNull { it.layoutId == EDGE }?.measure(Constraints(maxWidth = constraints.maxWidth, minHeight = height, maxHeight = height))
            val line = edge?.width ?: 0
            val both = (constraints.maxWidth - line).coerceAtLeast(0)
            room[0] = both.coerceAtLeast(1).toFloat()
            val first = if (edge == null) both else (split.edge() * both).roundToInt()
            fun side(second: Boolean, width: Int) = measurables.firstOrNull { it.layoutId == second }?.measure(Constraints.fixed(width, height))
            val left = side(false, first)
            val right = side(true, both - first)
            layout(constraints.maxWidth, height) {
                left?.place(0, 0)
                right?.place(first + line, 0)
                edge?.place(first, 0)
            }
        }
        sides?.lit?.let { DropHighlight(it) }
    }
}

private const val EDGE = "edge"

/** Where the edge stands between the two, 0 to 1: at an end where a side has folded away. */
private fun TabSplit<*>.edge(): Float = when (folded) {
    false -> 0f
    true -> 1f
    null -> share
}

private fun SidePlaces.put(second: Boolean, place: Rect) {
    if (second) this.second = place else first = place
}

/** Has [sides] know the keys held as the pointer moves and lets go here, before what it does is heard. */
internal fun Modifier.hearsKeysHeld(sides: WindowSides): Modifier = pointerInput(sides) {
    awaitPointerEventScope { while (true) sides.held = awaitPointerEvent(PointerEventPass.Initial).keyboardModifiers }
}

/** Its place in the window, in pixels, however little of it shows. */
private fun LayoutCoordinates.inWindow(): Rect = positionInWindow().let { Rect(it.x, it.y, it.x + size.width, it.y + size.height) }

/** A press here, heard before what is pressed hears it, or the keyboard coming here, has the [second] side of the window in use, or its first. */
private fun Modifier.turnsTo(state: HostDocuments, torn: TabWindow<EditorDocument>?, second: Boolean): Modifier =
    pointerInput(state, torn, second) {
        awaitPointerEventScope {
            while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) state.turnTo(torn, second)
        }
    }.onFocusChanged { if (it.hasFocus) state.turnTo(torn, second) }

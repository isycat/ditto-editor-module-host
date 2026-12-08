package toolkit.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Where a window's interface lies on the screen: its top left corner in the screen's points, as AWT counts them, and how
 * many of the interface's pixels make one ([scale]).
 */
class RootOnScreen(val x: Double, val y: Double, val scale: Double)

/**
 * Where the window an interface is drawn in lies on the screen; null where it is not known. A test gives its own;
 * else its window says ([LocalTabWindowPlace]).
 */
val LocalRootOnScreen = androidx.compose.runtime.staticCompositionLocalOf<(() -> RootOnScreen?)?> { null }

/**
 * What a window host tells a tab bar of the window it is drawn in, for a tab dragged off one window onto another's:
 * where the window's interface lies on the screen, where the pointer is on the screen, and how far in front the
 * window stands. Each host gives its own (the JVM's SceneWindow, a native window); none knows nothing of it.
 */
interface TabWindowPlace {
    /** Where the window's interface lies on the screen; null where it is not known. */
    fun rootOnScreen(): RootOnScreen?

    /** Where the pointer is on the screen, in the screen's points; null where it is not known. */
    fun pointerOnScreen(): IntOffset?

    /** Where the window stands among the program's: higher in front, the one in use highest. */
    fun inFront(): Int

    /** A window whose place is not known: one alone, as a test's. */
    object Unknown : TabWindowPlace {
        override fun rootOnScreen(): RootOnScreen? = null
        override fun pointerOnScreen(): IntOffset? = null
        override fun inFront(): Int = 0
    }
}

/** The window the interface is drawn in, as its host tells it ([TabWindowPlace]). */
val LocalTabWindowPlace = androidx.compose.runtime.staticCompositionLocalOf<TabWindowPlace> { TabWindowPlace.Unknown }

/** A tab let go off its bar ([TabStrip]): which, where on the screen in the screen's points, and where in its window in pixels. */
class TabLetGo(val key: Any, val screen: IntOffset?, val inWindow: Offset)

/**
 * A window's row of tabs as they are dragged, the same in the editor, its apps and the IDE. Along the bar the tab
 * dragged follows the pointer and the others slide aside as it passes half of each, its place changing as it does
 * ([onMove]), as the owner's compose-lib title bar does; pulled [TEAR_OFF] off the bar it lifts away, drawn under the
 * pointer, and let go it goes to another window's bar of the same [family] under the pointer ([onReceive] there), or
 * to what [onLetGo] does, as a window of its own; brought back onto the bar it drops in again.
 */
@Stable
class TabStrip internal constructor(internal val family: Any?) {
    /** The tabs that drag, in the order they are drawn. */
    internal var tabs: List<Any> = emptyList()
    internal var groupOf: (Any) -> Any? = { null }
    internal var onMove: (Any, List<Any>) -> Unit = { _, _ -> }
    internal var onLetGo: ((TabLetGo) -> Unit)? = null
    internal var onReceive: ((Any, Int) -> Boolean)? = null
    internal var onScreen: () -> RootOnScreen? = { null }
    internal var pointerOnScreen: () -> IntOffset? = { null }
    internal lateinit var scope: CoroutineScope

    /** The tab being dragged, if one is. */
    var dragged: Any? by mutableStateOf(null)
        private set

    /** How far along the bar the tab dragged is drawn from its place, in pixels. */
    internal var offset by mutableStateOf(0f)

    /** Whether the tab dragged is pulled off the bar. */
    var lifted by mutableStateOf(false)
        private set

    /** Where the pointer is in the window while a tab is lifted, in pixels. */
    internal var pointer by mutableStateOf(Offset.Unspecified)

    /** Where on the tab dragged it was taken hold of. */
    internal var grip = Offset.Zero

    internal val widths = HashMap<Any, Int>()
    internal val lefts = HashMap<Any, Float>()

    /** The row the tabs lie in, scrolled with them, and where it shows in the window. */
    internal var area: LayoutCoordinates? = null
    internal var shown: Rect = Rect.Zero

    private var settling: Job? = null

    /** The bar's bounds on the screen, in the screen's points; null where the window's place is not known. */
    internal fun screenBounds(): IntRect? {
        val root = onScreen() ?: return null
        if (shown.isEmpty) return null
        val left = (root.x + shown.left / root.scale).roundToInt()
        val top = (root.y + shown.top / root.scale).roundToInt()
        return IntRect(left, top, left + (shown.width / root.scale).roundToInt(), top + (shown.height / root.scale).roundToInt())
    }

    /** How many of this bar's tabs lie before [screen], counted from the left: where a tab let go there goes. */
    internal fun indexAt(screen: IntOffset): Int {
        val root = onScreen() ?: return tabs.size
        val x = ((screen.x - root.x) * root.scale).toFloat()
        val area = area ?: return tabs.size
        val origin = if (area.isAttached) area.positionInRoot().x else 0f
        return tabs.count { key -> lefts[key]?.let { origin + it + (widths[key] ?: 0) / 2f < x } == true }
    }

    internal fun start(key: Any, grip: Offset) {
        settling?.cancel()
        this.grip = grip
        dragged = key
        offset = 0f
        lifted = false
    }

    /**
     * The pointer holding [key] is at [at] in the window: along the bar the tab is drawn under it, where it was taken
     * hold of, passing the others; [tear] past the bar's top or bottom it lifts off, and comes back as the pointer does.
     */
    internal fun drag(key: Any, at: Offset, tear: Float) {
        val bar = shown
        // Off the bar above or below it: along it, past its ends, the tab stays on it, at its end.
        val off = at.y < bar.top - tear || at.y > bar.bottom + tear
        if (lifted && !off && at.y in bar.top..bar.bottom) lifted = false
        else if (!lifted && off && (onLetGo != null || family != null)) lifted = true
        pointer = at
        if (lifted) return
        val origin = area?.takeIf { it.isAttached }?.positionInRoot()?.x ?: 0f
        offset = at.x - grip.x - origin - (lefts[key] ?: 0f)
        while (step(key)) Unit
    }

    /**
     * Swaps the tab dragged with the neighbour of its kind it has passed half of, if any: whether it did. Their places
     * along the bar change with them at once, as the bar lays them out next.
     */
    private fun step(key: Any): Boolean {
        val at = tabs.indexOf(key)
        if (at < 0) return false
        val group = groupOf(key)
        val width = widths[key] ?: return false
        val next = tabs.getOrNull(at + 1)?.takeIf { groupOf(it) == group }
        val previous = tabs.getOrNull(at - 1)?.takeIf { groupOf(it) == group }
        val nextWidth = next?.let(widths::get)
        val previousWidth = previous?.let(widths::get)
        when {
            next != null && nextWidth != null && offset > nextWidth / 2f -> {
                move(at, at + 1)
                lefts[key] = (lefts[key] ?: 0f) + nextWidth
                lefts[next] = (lefts[next] ?: 0f) - width
                offset -= nextWidth
            }
            previous != null && previousWidth != null && offset < -previousWidth / 2f -> {
                move(at, at - 1)
                lefts[key] = (lefts[key] ?: 0f) - previousWidth
                lefts[previous] = (lefts[previous] ?: 0f) + width
                offset += previousWidth
            }
            else -> return false
        }
        return true
    }

    private fun move(from: Int, to: Int) {
        val key = tabs[from]
        tabs = tabs.toMutableList().apply { add(to, removeAt(from)) }
        val group = groupOf(key)
        onMove(key, tabs.filter { groupOf(it) == group })
    }

    /** The tab dragged let go with the pointer at [at] in the window. */
    internal fun release(key: Any, at: Offset) {
        val wasLifted = lifted
        lifted = false
        pointer = Offset.Unspecified
        if (wasLifted) {
            dragged = null
            offset = 0f
            val screen = screenPoint(at)
            val target = screen?.let { point -> bars.filter { it !== this && family != null && it.family == family && it.screenBounds()?.holds(point) == true }.maxByOrNull { it.inFront() } }
            if (target != null && screen != null && target.onReceive?.invoke(key, target.indexAt(screen)) == true) return
            onLetGo?.invoke(TabLetGo(key, screen, at))
            return
        }
        settle()
    }

    /** The drag ended without a let go, as a gesture taken away does: the tab goes back to its place. */
    internal fun cancel(key: Any) {
        if (dragged != key) return
        lifted = false
        pointer = Offset.Unspecified
        settle()
    }

    /** The tab dragged slides into its place from where it was drawn. */
    private fun settle() {
        val from = offset
        val job = scope.launch {
            animate(from, 0f, animationSpec = tween(SLIDE_MILLIS)) { value, _ -> offset = value }
        }
        settling = job
        // Taken hold of again while it slid, the tab is the new drag's: only the slide that ends on its own lets it go.
        job.invokeOnCompletion {
            if (settling === job && dragged != null && !lifted && job.isCancelled.not()) {
                offset = 0f
                dragged = null
            }
        }
    }

    /** Where [at] in the window is on the screen, in the screen's points. */
    private fun screenPoint(at: Offset): IntOffset? {
        val root = onScreen() ?: return pointerOnScreen()
        return IntOffset((root.x + at.x / root.scale).roundToInt(), (root.y + at.y / root.scale).roundToInt())
    }

    /** Whether [point] lies in the rectangle, its right and bottom edges outside it, as a screen's pixels are counted. */
    private fun IntRect.holds(point: IntOffset): Boolean = point.x >= left && point.x < right && point.y >= top && point.y < bottom

    /** Where this bar's window stands among the application's: higher in front, the one in use highest. */
    internal var inFront: () -> Int = { 0 }

    internal fun register() = bars.add(this)

    internal fun unregister() = bars.remove(this)

    companion object {
        /** How long a tab takes to slide into a new place. */
        const val SLIDE_MILLIS = 140

        /** How far past the bar's edge a tab is pulled before it lifts away. */
        val TEAR_OFF = 28.dp

        /** Every window's bar, for a tab let go over another window's. On the interface's thread, as every bar's drag is. */
        private val bars = ArrayList<TabStrip>()
    }
}

/**
 * A window's row of [tabs] that drag ([TabStrip]), each reorderable among those of its kind ([groupOf]): [onMove] gives
 * a tab moved and its kind's new order ([follow] puts a list in it). A tab pulled off the bar and let go goes to another
 * bar of [family] it is let go on ([onReceive] there, with how many of that bar's tabs lie before where it lands, true
 * once taken), or else to [onLetGo].
 */
@Composable
fun rememberTabStrip(
    tabs: List<Any>,
    family: Any? = null,
    groupOf: (Any) -> Any? = { null },
    onReceive: ((key: Any, index: Int) -> Boolean)? = null,
    onLetGo: ((TabLetGo) -> Unit)? = null,
    onMove: (key: Any, order: List<Any>) -> Unit,
): TabStrip {
    val strip = remember(family) { TabStrip(family) }
    strip.scope = rememberCoroutineScope()
    val given = LocalRootOnScreen.current
    val place = LocalTabWindowPlace.current
    SideEffect {
        // While a tab drags its own order stands, the bar's catching up with it.
        if (strip.dragged == null) strip.tabs = tabs
        strip.groupOf = groupOf
        strip.onMove = onMove
        strip.onReceive = onReceive
        strip.onLetGo = onLetGo
        strip.pointerOnScreen = place::pointerOnScreen
        strip.inFront = place::inFront
        strip.onScreen = given ?: place::rootOnScreen
    }
    DisposableEffect(strip) {
        strip.register()
        onDispose { strip.unregister() }
    }
    return strip
}

/** The row [strip]'s tabs lie in: inside its scrolling, so a tab's place along it is the same however far it is scrolled. */
fun Modifier.tabStripArea(strip: TabStrip): Modifier = onPlaced { strip.area = it }.onGloballyPositioned { strip.shown = it.boundsInRoot() }

/**
 * A tab of [strip] as [key]: a press brings it forward ([onSelect]); dragged it moves along the bar or lifts off it, as
 * [TabStrip] says; it slides to a new place when another moves past it, as tabs close or open beside it too. Its
 * presses are heard where it is laid out, before it is drawn moved, so the pointer is read in the window's terms
 * whatever the drawing shows.
 */
@Composable
internal fun Modifier.stripTab(strip: TabStrip, key: Any, onSelect: () -> Unit): Modifier {
    val slide = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val select by androidx.compose.runtime.rememberUpdatedState(onSelect)
    val placed = remember { FloatArray(1) { Float.NaN } }
    val node = remember { arrayOfNulls<LayoutCoordinates>(1) }
    DisposableEffect(strip, key) {
        onDispose {
            strip.widths.remove(key)
            strip.lefts.remove(key)
        }
    }
    return this
        .onSizeChanged { strip.widths[key] = it.width }
        .onPlaced { coordinates ->
            node[0] = coordinates
            val area = strip.area?.takeIf { it.isAttached } ?: return@onPlaced
            val x = area.localPositionOf(coordinates, Offset.Zero).x
            strip.lefts[key] = x
            val was = placed[0]
            placed[0] = x
            // Moved along the bar by another tab's move: slides there from where it was drawn.
            if (!was.isNaN() && abs(was - x) > 0.5f && strip.dragged != key) {
                val from = slide.value + was - x
                scope.launch {
                    slide.snapTo(from)
                    slide.animateTo(0f, tween(TabStrip.SLIDE_MILLIS))
                }
            }
        }
        .pointerInput(strip, key) { tabGesture(strip, key, { node[0]?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero }) { select() } }
        .zIndex(if (strip.dragged == key) 1f else 0f)
        .graphicsLayer {
            translationX = if (strip.dragged == key) strip.offset else slide.value
            alpha = if (strip.dragged == key && strip.lifted) 0.35f else 1f
        }
}

/**
 * A press, drag and let-go on a tab of [strip], laid out at [origin] in the window: the press is the tab's own, so the
 * title bar round it, which moves the window from a press nothing else took, never sees it. Other buttons' presses are
 * left to whatever else takes them.
 */
private suspend fun PointerInputScope.tabGesture(strip: TabStrip, key: Any, origin: () -> Offset, onSelect: () -> Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        // A press its close button took is the button's.
        if (!currentEvent.buttons.isPrimaryPressed || down.isConsumed) return@awaitEachGesture
        down.consume()
        onSelect()
        val tear = TabStrip.TEAR_OFF.toPx()
        var travelled = Offset.Zero
        var dragging = false
        try {
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                val at = origin() + change.position
                if (!change.pressed) {
                    if (dragging) {
                        strip.release(key, at)
                        dragging = false
                    }
                    break
                }
                travelled += change.positionChange()
                if (!dragging && travelled.getDistance() > viewConfiguration.touchSlop) {
                    dragging = true
                    strip.start(key, down.position)
                }
                if (dragging) {
                    change.consume()
                    strip.drag(key, at, tear)
                }
            }
        } finally {
            if (dragging) strip.cancel(key)
        }
    }
}

/**
 * The tab [strip] has lifted off its bar, drawn under the pointer by [face], inside the window, while it is [key]'s.
 */
@Composable
internal fun LiftedTab(strip: TabStrip, key: Any, face: @Composable () -> Unit) {
    if (strip.dragged != key || !strip.lifted || strip.pointer == Offset.Unspecified) return
    val at = strip.pointer - strip.grip
    EditorPopup(at = androidx.compose.ui.unit.IntOffset(at.x.roundToInt(), at.y.roundToInt())) {
        androidx.compose.foundation.layout.Box(Modifier.graphicsLayer { alpha = 0.92f }) { face() }
    }
}

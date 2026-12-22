package toolkit.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntOffset

/**
 * A window beside an app's main one, holding tabs dragged out of a tab bar to it ([TabWindows]): where it opens, the
 * tab in front of it, and each time it is asked to come before the app's other windows.
 */
@Stable
class TabWindow<T : Any> internal constructor(
    /** Where on the screen its first tab was let go, in the screen's points (AWT's on the desktop), for it to open there; null where the system puts it. */
    val at: IntOffset?,
) {
    /** Its tab in front; null shows what the app shows with no document open. */
    var front: T? by mutableStateOf(null)

    /** How many times it has been asked to come before the app's other windows, as a tab of it is brought forward. */
    var raised by mutableIntStateOf(0)
        private set

    internal fun raise() {
        raised++
    }
}

/**
 * An app's open documents spread over its windows, the same for the editor's apps and the IDE: the main one, and those
 * tabs were dragged out to ([windows]), each with its own document in front. The documents' order is the app's own
 * list ([all]), which [reorder] moves one in, as [follow] does; each window shows those it holds in that order. The
 * window in use ([active]) is the one the app's commands act on, and where a document opened goes. A window left with
 * none closes; closing one puts its tabs back in the main window.
 */
@Stable
class TabWindows<T : Any>(
    private val all: () -> List<T>,
    /** Whether the tab after one that leaves comes forward in its place, as a browser's; else the one before it. */
    private val nextComesForward: Boolean = false,
    private val reorder: (order: List<T>, item: T) -> Unit,
) {
    /** The windows beside the main one, in the order they opened. */
    val windows = mutableStateListOf<TabWindow<T>>()

    /** The window in use, the one last turned to; null for the main one. */
    var active: TabWindow<T>? by mutableStateOf(null)

    /** The main window's document in front; null shows the app's start. Each change is told [mainFrontChanged] as it is made. */
    var mainFront: T?
        get() = mainFrontState
        set(value) {
            if (mainFrontState === value) return
            mainFrontState = value
            mainFrontChanged(value)
        }

    private var mainFrontState: T? by mutableStateOf(null)

    /**
     * Told each new document in front of the main window, as it comes, in the same change: what lays out round it (the
     * host's panels, by the editor in front) follows it with no frame between.
     */
    var mainFrontChanged: (T?) -> Unit = {}

    /** How many times the main window has been asked to come before the app's others, as a document of it is brought forward. */
    var mainRaised by mutableIntStateOf(0)
        private set

    private val placed = mutableStateMapOf<T, TabWindow<T>>()

    /** The document in front of the window in use; set, it is put in front there. */
    var front: T?
        get() = active.let { if (it != null) it.front else mainFront }
        set(value) {
            val window = active
            if (window != null) window.front = value else mainFront = value
        }

    /** The window holding [item]; null for the main one. */
    fun windowOf(item: T): TabWindow<T>? = placed[item]

    /** The documents [window] holds, the main one's for null, in the app's order. */
    fun itemsIn(window: TabWindow<T>?): List<T> = all().filter { placed[it] === window }

    /** The document in front of [window], the main one for null. */
    fun frontOf(window: TabWindow<T>?): T? = if (window == null) mainFront else window.front

    /** [item] has just been added to the app's documents: it opens in the window in use. */
    fun opened(item: T) {
        active?.let { place(item, it) }
    }

    /** Brings [item] forward in the window holding it, which comes forward and is in use. */
    fun show(item: T) {
        val window = placed[item]
        if (window != null) {
            window.front = item
            window.raise()
        } else {
            mainFront = item
            if (active != null) mainRaised++
        }
        active = window
    }

    /** The window in use comes before the app's others, as something opens in it that was asked for from elsewhere. */
    fun raiseActive() {
        active?.raise() ?: mainRaised++
    }

    /** Moves [item] out of its window into a window of its own, opening at [at] on the screen, in use and showing it. */
    fun tearOff(item: T, at: IntOffset?) {
        leaveMain(item)
        val window = TabWindow<T>(at)
        windows += window
        place(item, window)
        active = window
    }

    /**
     * Moves [item] into [window], the main one for null, with [index] of that window's other tabs before it, in front
     * and in use there; the window it left shows the tab beside it, or closes, empty.
     */
    fun moveInto(item: T, window: TabWindow<T>?, index: Int) {
        val others = itemsIn(window) - item
        leaveMain(item)
        place(item, window)
        reorder(others.toMutableList().apply { add(index.coerceIn(0, size), item) }, item)
        if (window == null) mainFront = item
        active = window
    }

    /** Closes [window]: its documents go back to the main window, the one it showed in front there. */
    fun close(window: TabWindow<T>) {
        val shown = window.front
        for (item in itemsIn(window)) placed.remove(item)
        windows.remove(window)
        if (active === window) active = null
        if (shown != null) mainFront = shown
    }

    /** [item] is closing, still among the app's documents: the tab beside it comes forward in its window, or that window closes. */
    fun closing(item: T) {
        leaveMain(item)
        val from = placed[item] ?: return
        val before = itemsIn(from)
        placed.remove(item)
        left(from, item, before)
    }

    /** Puts [item] in [window], in front there; the window it left shows the tab beside it, or closes, empty. */
    private fun place(item: T, window: TabWindow<T>?) {
        val from = placed[item]
        if (from !== window) {
            val before = from?.let(::itemsIn)
            if (window == null) placed.remove(item) else placed[item] = window
            if (from != null && before != null) left(from, item, before)
        }
        window?.front = item
    }

    /** [item] leaves the main window: were it in front there, the tab beside it is, or the app's start. */
    private fun leaveMain(item: T) {
        if (mainFront !== item) return
        val main = itemsIn(null)
        val rest = main - item
        mainFront = rest.getOrNull(neighbour(main.indexOf(item), rest.size))
    }

    /** [item] left [window], which held [before]: the tab beside it comes forward there, or the window closes, empty. */
    private fun left(window: TabWindow<T>, item: T, before: List<T>) {
        val rest = before - item
        if (rest.isEmpty()) {
            windows.remove(window)
            if (active === window) active = null
            return
        }
        if (window.front === item) window.front = rest[neighbour(before.indexOf(item), rest.size)]
    }

    /** Where among [left] tabs the one coming forward lies, the tab at [at] having gone. */
    private fun neighbour(at: Int, left: Int): Int = (if (nextComesForward) at else at - 1).coerceIn(0, (left - 1).coerceAtLeast(0))
}

/**
 * Moves [item] in this list to where [order], the new order of the tabs of its kind, puts it: before the one that
 * follows it there, or after the one before it where it is last. Items of the list [order] does not hold keep their places.
 */
fun <T> MutableList<T>.follow(order: List<T>, item: T) {
    val at = order.indexOf(item)
    if (at < 0 || item !in this) return
    remove(item)
    val next = order.getOrNull(at + 1)?.let(::indexOf)?.takeIf { it >= 0 }
    val previous = order.getOrNull(at - 1)?.let(::indexOf)?.takeIf { it >= 0 }
    add(next ?: previous?.plus(1) ?: size, item)
}

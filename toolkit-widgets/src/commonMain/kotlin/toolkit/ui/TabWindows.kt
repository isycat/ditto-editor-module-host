package toolkit.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
    internal val sides = TabSplit<T> { false }

    /** Its tab in front, of the side in use where it shows two ([TabSplit]); null shows what the app shows with no document open. */
    var front: T?
        get() = sides.front
        set(value) = sides.put(sides.inSecond, value)

    /** How many times it has been asked to come before the app's other windows, as a tab of it is brought forward. */
    var raised by mutableIntStateOf(0)
        private set

    internal fun raise() {
        raised++
    }
}

/**
 * How a window shows its documents: one at a time, or two side by side ([split]), each side with tabs of its own and one
 * of them in front. One side is in use, the one last turned to: its document in front is the window's.
 */
@Stable
class TabSplit<T : Any> internal constructor(
    /** Whether a document takes the whole window while it is in front, and so holds no side open by itself. */
    internal val covers: (T) -> Boolean,
) {
    /** Whether the window shows two documents side by side. */
    var split by mutableStateOf(false)
        internal set

    /** Whether the second side, the one at the right, is in use. */
    var inSecond by mutableStateOf(false)
        internal set

    /** The first side's part of the room for both, 0 to 1; kept while the window shows one. */
    var share by mutableFloatStateOf(HALF)

    /** The side dragged so narrow that it folded away, the second where true; null while both show. */
    var folded: Boolean? by mutableStateOf(null)
        internal set

    private var first: T? by mutableStateOf(null)
    private var second: T? by mutableStateOf(null)
    private var underFirst: T? by mutableStateOf(null)
    private var underSecond: T? by mutableStateOf(null)

    /**
     * What tells each side from the other for as long as it shows, whichever place it has: the second, left alone as the
     * first closes, is still itself, and what it shows goes on as it was.
     */
    var firstKey: Any by mutableStateOf(Any())
        private set
    var secondKey: Any by mutableStateOf(Any())
        private set

    /** The document in front of the side in use. */
    internal val front: T? get() = frontOf(inSecond)

    /** The document in front of the [second] side, or of the first. */
    fun frontOf(second: Boolean): T? = if (second) this.second else first

    /** As [frontOf], or what that covers, last in front there before it. */
    internal fun under(second: Boolean): T? = if (second) underSecond else underFirst

    internal fun put(second: Boolean, item: T?) {
        val under = item == null || !covers(item)
        if (second) this.second = item else first = item
        if (under) if (second) underSecond = item else underFirst = item
    }

    /** Shows two, the second showing [item], in use. */
    internal fun part(item: T) {
        folded = null
        split = true
        put(true, item)
        inSecond = true
    }

    /** Shows one again: the side that [stays], the second where true, with [shown] in front. */
    internal fun join(stays: Boolean, shown: T?) {
        val under = under(stays)
        if (stays) firstKey = secondKey
        secondKey = Any()
        put(false, under)
        put(false, shown)
        put(true, null)
        folded = null
        split = false
        inSecond = false
    }

    companion object {
        /** The first side's part as a window is split, and as its edge is put back. */
        const val HALF = 0.5f
    }
}

/**
 * An app's open documents spread over its windows, the same for the editor's apps and the IDE: the main one, and those
 * tabs were dragged out to ([windows]), each with its own document in front, or two side by side ([split]). The documents' order is the app's own
 * list ([all]), which [reorder] moves one in, as [follow] does; each window shows those it holds in that order. The
 * window in use ([active]) is the one the app's commands act on, and where a document opened goes, in its side in use. A window left with
 * none closes, and a side left with none goes, the other filling its window; closing a window puts its tabs back in the main one.
 */
@Stable
class TabWindows<T : Any>(
    private val all: () -> List<T>,
    /** Whether the tab after one that leaves comes forward in its place, as a browser's; else the one before it. */
    private val nextComesForward: Boolean = false,
    /** Whether a document covers the whole main window while it is in front there, both its sides, as Preferences do. */
    covers: (T) -> Boolean = { false },
    private val reorder: (order: List<T>, item: T) -> Unit,
) {
    @Deprecated("Kept for programs built against 0.50.0", level = DeprecationLevel.HIDDEN)
    constructor(all: () -> List<T>, nextComesForward: Boolean = false, reorder: (order: List<T>, item: T) -> Unit) : this(all, nextComesForward, { false }, reorder)

    /** The windows beside the main one, in the order they opened. */
    val windows = mutableStateListOf<TabWindow<T>>()

    /** The window in use, the one last turned to; null for the main one. */
    var active: TabWindow<T>? by mutableStateOf(null)

    private val main = TabSplit(covers)

    /** Whether the main window's first side has tabs besides its documents, as panels docked among them: it then stays without one. */
    var mainHolds: () -> Boolean = { false }

    /** How [window], the main one for null, shows its documents: one, or two side by side. */
    fun splitOf(window: TabWindow<T>?): TabSplit<T> = window?.sides ?: main

    /**
     * The main window's document in front, of its side in use; null shows the app's start. Each change is told
     * [mainFrontChanged] as it is made.
     */
    var mainFront: T?
        get() = main.front
        set(value) = changing { bring(null, value) }

    /**
     * Told each new document in front of the main window, as it comes, in the same change: what lays out round it (the
     * host's panels, by the editor in front) follows it with no frame between.
     */
    var mainFrontChanged: (T?) -> Unit = {}

    private var changes = 0
    private var told: T? = null

    /** [change] as one: what is in front of the main window is told once it is done, not on the way. */
    private inline fun changing(change: () -> Unit) {
        changes++
        try {
            change()
        } finally {
            changes--
        }
        if (changes > 0 || told === main.front) return
        told = main.front
        mainFrontChanged(told)
    }

    /** How many times the main window has been asked to come before the app's others, as a document of it is brought forward. */
    var mainRaised by mutableIntStateOf(0)
        private set

    private val placed = mutableStateMapOf<T, TabWindow<T>>()

    /** Those on the second side of their window. */
    private val seconds = mutableStateMapOf<T, Unit>()

    /** The document in front of the window in use; set, it is put in front there. */
    var front: T?
        get() = splitOf(active).front
        set(value) = changing { bring(active, value) }

    /** The window holding [item]; null for the main one. */
    fun windowOf(item: T): TabWindow<T>? = placed[item]

    /** Whether [item] is on the second side of its window ([TabSplit]). */
    fun inSecond(item: T): Boolean = item in seconds

    /** The documents [window] holds, the main one's for null, in the app's order, one side's after the other's. */
    fun itemsIn(window: TabWindow<T>?): List<T> = if (splitOf(window).split) itemsIn(window, false) + itemsIn(window, true) else all().filter { placed[it] === window }

    /** The documents of [window]'s [second] side, or of its first, in the app's order. */
    fun itemsIn(window: TabWindow<T>?, second: Boolean): List<T> = all().filter { placed[it] === window && it in seconds == second }

    /** The document in front of [window], the main one for null: of its side in use. */
    fun frontOf(window: TabWindow<T>?): T? = splitOf(window).front

    /** What the document in front of [window] covers, last in front there before it and still there; else as [frontOf]. */
    fun underIn(window: TabWindow<T>?): T? = splitOf(window).let { under(window, it.inSecond) }

    /** As [underIn], of [window]'s [second] side or its first. */
    fun underIn(window: TabWindow<T>?, second: Boolean): T? = under(window, second)

    private fun under(window: TabWindow<T>?, second: Boolean): T? {
        val under = splitOf(window).under(second)
        // Closed or moved meanwhile, the last tab beside it; the second side is never without one.
        return if (if (under == null) !second else under in itemsIn(window, second)) under else itemsIn(window, second).lastOrNull { !splitOf(window).covers(it) }
    }

    /** [item] has just been added to the app's documents: it opens in the window in use, on its side in use. */
    fun opened(item: T) = changing {
        if (splitOf(active).inSecond) seconds[item] = Unit
        active?.let { window ->
            placed[item] = window
            window.sides.put(window.sides.inSecond, item)
        }
    }

    /** [item] has just been added to the app's documents: it is where [beside], one of them, is, behind what is in front there. */
    fun opened(item: T, beside: T) {
        placed[beside]?.let { placed[item] = it }
        if (beside in seconds) seconds[item] = Unit
    }

    /** Brings [item] forward in the window holding it, which comes forward and is in use. */
    fun show(item: T) = changing {
        val window = placed[item]
        if (window != null) window.raise() else if (active != null) mainRaised++
        bring(window, item)
        active = window
    }

    /** Puts [item] in front of [window], on the side it is on, which comes into use; none, on the first. */
    private fun bring(window: TabWindow<T>?, item: T?) {
        val second = item != null && item in seconds
        turn(window, second)
        splitOf(window).put(second, item)
    }

    /**
     * [window], the main one for null, has its [second] side in use, or its first: what is in front there is what the app's
     * commands act on once the window is in use. One folded away shows again.
     */
    fun turn(window: TabWindow<T>?, second: Boolean) {
        val sides = splitOf(window)
        if (!sides.split) return
        if (sides.folded == second) sides.folded = null
        if (sides.inSecond == second) return
        changing {
            uncover(window, sides.inSecond)
            sides.inSecond = second
        }
    }

    /** Where what covers the whole window is in front of the [second] side, or the first, which is no longer in use, what it covers shows there again. */
    private fun uncover(window: TabWindow<T>?, second: Boolean) {
        val sides = splitOf(window)
        if (sides.frontOf(second)?.let(sides.covers) == true) sides.put(second, under(window, second))
    }

    /** Folds [window]'s [second] side away, or its first, the other in use. */
    fun fold(window: TabWindow<T>?, second: Boolean) {
        val sides = splitOf(window)
        if (!sides.split) return
        turn(window, !second)
        sides.folded = second
    }

    /** Shows again the side folded away of [window] ([fold]). */
    fun unfold(window: TabWindow<T>?) {
        splitOf(window).folded = null
    }

    /**
     * Whether [item] can show beside the rest of its window ([split]): not where the window shows two already, nor where
     * nothing would be left to show beside it.
     */
    fun splits(item: T): Boolean {
        val window = placed[item]
        val sides = splitOf(window)
        return !sides.split && !sides.covers(item) && holds(window, second = false, without = item)
    }

    /**
     * Shows [item] beside the rest of its window, on a second side of its own at the right, in use there; the tab beside
     * it comes forward on the first. Whether it did ([splits]).
     */
    fun split(item: T): Boolean {
        if (!splits(item)) return false
        val window = placed[item]
        val sides = splitOf(window)
        changing {
            if (sides.front === item) {
                val before = itemsIn(window).filter { !sides.covers(it) }
                sides.put(false, beside(item, before))
            } else uncover(window, second = false)
            seconds[item] = Unit
            sides.part(item)
            active = window
        }
        return true
    }

    /** The window in use comes before the app's others, as something opens in it that was asked for from elsewhere. */
    fun raiseActive() {
        active?.raise() ?: mainRaised++
    }

    /** Moves [item] out of its window into a window of its own, opening at [at] on the screen, in use and showing it. */
    fun tearOff(item: T, at: IntOffset?) = changing {
        leave(item)
        val window = TabWindow<T>(at)
        windows += window
        placed[item] = window
        window.front = item
        active = window
    }

    /**
     * Moves [item] into [window], the main one for null, with [index] of that window's other tabs before it, in front
     * and in use there; the window it left shows the tab beside it, or closes, empty. In a window of two sides it goes to
     * the one in use.
     */
    fun moveInto(item: T, window: TabWindow<T>?, index: Int) = moveInto(item, window, index, splitOf(window).inSecond)

    /** As [moveInto], to [window]'s [second] side or its first, with [index] of that side's other tabs before it; the side it left goes where it was the last there. */
    fun moveInto(item: T, window: TabWindow<T>?, index: Int, second: Boolean) = changing {
        val to = second && splitOf(window).split
        val others = itemsIn(window, to) - item
        if (placed[item] !== window || item in seconds != to) {
            leave(item)
            if (window == null) placed.remove(item) else placed[item] = window
            // The side it left may have been its window's other: that then shows one.
            if (to && splitOf(window).split) seconds[item] = Unit
        }
        reorder(others.toMutableList().apply { add(index.coerceIn(0, size), item) }, item)
        bring(window, item)
        active = window
    }

    /** Closes [window]: its documents go back to the main window, the one it showed in front there. */
    fun close(window: TabWindow<T>) = changing {
        val shown = window.front
        for (item in itemsIn(window)) {
            placed.remove(item)
            seconds.remove(item)
        }
        windows.remove(window)
        if (active === window) active = null
        if (shown != null) bring(null, shown)
    }

    /** [item] is closing, still among the app's documents: the tab beside it comes forward in its window, or that window closes. */
    fun closing(item: T) = changing {
        leave(item)
        placed.remove(item)
    }

    /**
     * [item], still among the app's documents, leaves its window: were it in front there, the tab beside it is, or, in the
     * main one, the app's start. The side it was the last on goes, and so does a window beside the main one.
     */
    private fun leave(item: T) {
        val window = placed[item]
        val second = item in seconds
        val sides = splitOf(window)
        if (sides.frontOf(second) === item) sides.put(second, beside(item, itemsIn(window, second)))
        seconds.remove(item)
        if (window != null && itemsIn(window).all { it === item }) {
            windows.remove(window)
            if (active === window) active = null
            return
        }
        if (!sides.split) return
        val holdsFirst = holds(window, second = false, without = item)
        val holdsSecond = holds(window, second = true, without = item)
        if (holdsFirst && holdsSecond) return
        val stays = !holdsFirst && holdsSecond
        // What covers the whole window may be all the side in use has left: it is still in front.
        val shown = if (sides.inSecond != stays) sides.front ?: sides.frontOf(stays) else sides.front
        for (rest in itemsIn(window, true)) seconds.remove(rest)
        sides.join(stays, shown)
    }

    /** Whether [window]'s [second] side, or its first, has something to show besides [without]: more than what covers the whole window. */
    private fun holds(window: TabWindow<T>?, second: Boolean, without: T): Boolean =
        !second && window == null && mainHolds() || itemsIn(window, second).any { it !== without && !splitOf(window).covers(it) }

    /** The tab of [tabs] that comes forward as [item], one of them, leaves; null with no other. */
    private fun beside(item: T, tabs: List<T>): T? {
        val rest = tabs - item
        val at = tabs.indexOf(item)
        return rest.getOrNull((if (nextComesForward) at else at - 1).coerceIn(0, (rest.size - 1).coerceAtLeast(0)))
    }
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

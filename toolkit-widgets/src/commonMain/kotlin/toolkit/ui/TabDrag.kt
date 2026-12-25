package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import com.isycat.compose.ditto.TabPlaces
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
@Stable
class TabLetGo(val key: Any, val screen: IntOffset?, val inWindow: Offset)

/**
 * A window's row of tabs (com.isycat.compose.ditto.TabSet, whose [places] this gives) among those of the program's
 * other windows: a tab pulled off its bar and let go ([letGo]) goes to another window's bar of the same family under the
 * pointer, the one furthest in front, or else to what the row's own window does with it, as a window of its own.
 */
@Stable
class TabStrip internal constructor(private val family: Any?) {
    val places = TabPlaces()

    internal var onLetGo: ((TabLetGo) -> Unit)? = null
    internal var onReceive: ((Any, Int) -> Boolean)? = null
    internal var onScreen: () -> RootOnScreen? = { null }
    internal var pointerOnScreen: () -> IntOffset? = { null }

    /** Where this bar's window stands among the application's: higher in front, the one in use highest. */
    internal var inFront: () -> Int = { 0 }

    /** The tab [key] let go off this bar, [at] in its window in pixels. */
    fun letGo(key: Any, at: Offset) {
        // Where that is on the screen, in the screen's points.
        val screen = onScreen()?.let { root -> IntOffset((root.x + at.x / root.scale).roundToInt(), (root.y + at.y / root.scale).roundToInt()) } ?: pointerOnScreen()
        if (screen != null && family != null) {
            val target = strips.filter { it !== this && it.family == family && it.holds(screen) }.maxByOrNull { it.inFront() }
            if (target != null && target.receives(key, screen)) return
        }
        onLetGo?.invoke(TabLetGo(key, screen, at))
    }

    /** [screen] in this bar's window, in pixels; null where the window's place is not known. */
    private fun inWindow(screen: IntOffset): Offset? =
        onScreen()?.let { root -> Offset(((screen.x - root.x) * root.scale).toFloat(), ((screen.y - root.y) * root.scale).toFloat()) }

    private fun holds(screen: IntOffset): Boolean = inWindow(screen)?.let { places.area?.contains(it) } == true

    private fun receives(key: Any, screen: IntOffset): Boolean =
        inWindow(screen)?.let { onReceive?.invoke(key, places.indexAt(it.x)) } == true

    internal companion object {
        /** Every window's row, for a tab let go over another window's. On the interface's thread, as every bar's drag is. */
        val strips = ArrayList<TabStrip>()
    }
}

/**
 * A window's row of tabs among those of the program's other windows ([TabStrip]). One let go on another bar of [family]
 * is given to [onReceive] there, with how many of that bar's tabs lie before where it lands, which is true once it took
 * it; one let go elsewhere to [onLetGo].
 */
@Composable
fun rememberTabStrip(family: Any?, onReceive: (key: Any, index: Int) -> Boolean, onLetGo: (TabLetGo) -> Unit): TabStrip {
    val strip = remember(family) { TabStrip(family) }
    val given = LocalRootOnScreen.current
    val place = LocalTabWindowPlace.current
    SideEffect {
        strip.onReceive = onReceive
        strip.onLetGo = onLetGo
        strip.pointerOnScreen = place::pointerOnScreen
        strip.inFront = place::inFront
        strip.onScreen = given ?: place::rootOnScreen
    }
    DisposableEffect(strip) {
        TabStrip.strips.add(strip)
        onDispose { TabStrip.strips.remove(strip) }
    }
    return strip
}

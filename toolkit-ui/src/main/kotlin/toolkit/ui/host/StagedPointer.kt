package toolkit.ui.host

import java.awt.Component
import java.awt.Rectangle

/**
 * The pointer of a run nobody's hand is on ([PointerSystem.current] there): a run off the screen, or a capture that
 * stages its own clicks and moves ([stage]). A view holding it moves, confines and follows this one, as it would the
 * system's, and the system's own pointer is left where whoever uses the machine has it: nothing here calls the
 * system. Where a window lies is AWT's, scaled to the system's pixels as the window's screen scales it. The mouse's own
 * motion is what [feed] gives it, as a staged hover's moves do, to every view following it.
 */
object StagedPointer : PointerSystem {
    @Volatile private var staged = false

    /** Gives this run the staged pointer from now on, as a capture that stages input asks. */
    fun stage() {
        staged = true
    }

    /** Whether this run's pointer is this one: off the screen, or staged. */
    val running: Boolean get() = staged || toolkit.ui.OffScreen.running

    /** Where it was last moved to, in the system's pixels; null before it first was. */
    @Volatile var at: java.awt.Point? = null
        private set

    /** What it is kept within, until freed; null while it is free. */
    @Volatile var confined: Rectangle? = null
        private set

    private val following = java.util.concurrent.CopyOnWriteArrayList<(Int, Int) -> Unit>()

    override fun screenPixels(component: Component): Rectangle? {
        if (!component.isShowing) return null
        val scale = component.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
        val origin = component.locationOnScreen
        return Rectangle(
            Math.round(origin.x * scale).toInt(), Math.round(origin.y * scale).toInt(),
            Math.round(component.width * scale).toInt(), Math.round(component.height * scale).toInt(),
        )
    }

    override fun moveTo(x: Int, y: Int): Boolean {
        val area = confined
        at = java.awt.Point(if (area == null) x else x.coerceIn(area.x, area.x + area.width - 1), if (area == null) y else y.coerceIn(area.y, area.y + area.height - 1))
        return true
    }

    override fun confine(area: Rectangle): Boolean {
        confined = Rectangle(area)
        return true
    }

    override fun free() {
        confined = null
    }

    override fun rawMotion(component: Component, take: (dx: Int, dy: Int) -> Unit): AutoCloseable {
        following += take
        return AutoCloseable { following -= take }
    }

    /** The mouse moved by ([dx], [dy]) counts: given to every view following its motion; whether any is. */
    fun feed(dx: Int, dy: Int): Boolean {
        val takers = following.toList()
        for (take in takers) take(dx, dy)
        return takers.isNotEmpty()
    }
}

package toolkit.ui.host

import java.awt.Component
import java.awt.Rectangle

/**
 * The system's own pointer, below what AWT offers, for a view that holds it while the mouse turns it, as games and
 * Unreal's viewports do: where a native window lies on the screen in the system's own pixels, moving the pointer there,
 * keeping it within a rectangle, and the mouse's own motion rather than the pointer's. Each system's is one
 * implementation ([system]): Windows' ([Win32Pointer]), X11's ([X11Pointer]), macOS's ([MacPointer]); none where the system offers none (a
 * Wayland session gives programs neither), and the view then makes do with AWT's. A run off the screen or staged
 * holds a pointer of its own instead ([StagedPointer], [current]).
 *
 * Positions and rectangles are the screen's, in the system's pixels, whatever the display's scale. Calls come on AWT's
 * event thread.
 */
interface PointerSystem {
    /** Where [component]'s native window lies on the screen; null if it has none, or does not show. */
    fun screenPixels(component: Component): Rectangle?

    /** Moves the pointer to ([x], [y]); whether it could. */
    fun moveTo(x: Int, y: Int): Boolean

    /** Keeps the pointer within [area] until [free], or until the system frees it; whether it could. */
    fun confine(area: Rectangle): Boolean

    fun free()

    /**
     * Gives the mouse's own motion while the pointer is over [component]'s window to [take], on a thread of the
     * system's, until the returned handle is closed; null where it cannot. Motion is the mouse's counts, unaccelerated,
     * as far as the system tells them.
     */
    fun rawMotion(component: Component, take: (dx: Int, dy: Int) -> Unit): AutoCloseable?

    companion object {
        /**
         * The pointer a view holds: the system's ([system]), but in a run nobody's hand is on, off the screen or
         * staged, the [StagedPointer], so such a run never moves or confines the pointer of whoever uses the machine.
         */
        val current: PointerSystem? get() = if (StagedPointer.running) StagedPointer else system

        /** This system's own pointer, where there is one. */
        val system: PointerSystem? by lazy {
            val os = System.getProperty("os.name").orEmpty()
            when {
                os.startsWith("Windows") -> Win32Pointer
                os.startsWith("Linux") -> X11Pointer.open()
                os.startsWith("Mac") -> MacPointer
                else -> null
            }
        }
    }
}

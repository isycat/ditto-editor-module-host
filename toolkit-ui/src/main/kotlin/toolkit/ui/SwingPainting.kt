package toolkit.ui

import java.awt.Component
import java.awt.Dimension
import javax.swing.RepaintManager

/**
 * How Swing double-buffers the program's windows: through one small tile it paints a larger area across, piece by piece,
 * rather than an image as large as what it repaints. What the windows show, Compose draws through Skia and the views
 * through Vulkan; Swing paints only the backgrounds under them. Its buffer, made anew for each monitor whenever a larger
 * area repaints (a window resized or maximised, or moved to another monitor), lives in the Java heap while Java2D draws
 * without Direct3D, as the editor's windows do: allocating one for a whole window at a 150% scale, 32 MB, held the
 * interface 1.2 s on a machine short of memory. A tile is made once, small, and never again.
 */
object SwingPainting {
    /** How far across and down Swing's double buffer reaches, before the screen's scale. */
    const val TILE = 512

    /** The interface's darkest colour, its window's, which Swing paints behind everything ([dark]). */
    val BEHIND = java.awt.Color(0x14, 0x15, 0x1A)

    /**
     * Swing paints the backgrounds under what Compose and the views draw in the interface's own dark, never the look and
     * feel's near-white, which showed across the whole window as it opened and as a tab's view came and went: windows,
     * their root and content panes, and panels, made after this. Before any window is made, on the interface's thread.
     */
    fun dark() {
        val behind = javax.swing.plaf.ColorUIResource(BEHIND)
        for (key in listOf("control", "window", "Panel.background", "RootPane.background", "Viewport.background")) javax.swing.UIManager.put(key, behind)
    }

    /** Double-buffers the program's windows through a [TILE]-sized buffer; before any is shown, on the interface's thread. */
    fun tiled() {
        RepaintManager.currentManager(null as Component?).doubleBufferMaximumSize = Dimension(TILE, TILE)
    }
}

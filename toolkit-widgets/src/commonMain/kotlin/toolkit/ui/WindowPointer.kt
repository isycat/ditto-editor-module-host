package toolkit.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntRect

/**
 * The system's own pointer, for a view that holds it while the mouse turns what it shows, as games and flying through a
 * scene do: hidden and kept in the window, however far the mouse goes. Of the window the view is in ([LocalWindowPointer]).
 * Called on the window's thread.
 */
interface WindowPointer {
    /**
     * Where the window's content lies on the screen, in the system's own units (device pixels on Windows and X11, points
     * on macOS); null while the window is closed or the system does not say.
     */
    fun contentOnScreen(): IntRect?

    /**
     * Holds the pointer until the returned hold is let go of. Meanwhile it is hidden and rests [at] a place of the
     * window's content, in the interface's pixels from its left top corner; where none is given, where it was, or in the
     * content's middle where it was outside it. The interface under it hears of buttons and the wheel there, and of moves
     * that mean nothing. [onMove] is told how far the mouse itself moved, right and down positive, as often as the
     * window's thread is free to hear of it: in the mouse's own counts, without the system's acceleration, on Windows and
     * X11, and in points, accelerated as the person set the mouse, on macOS. Keys come as ever. Let go of, the pointer is
     * back where it was as it was taken, and is seen again.
     *
     * The window losing the keyboard, closing or leaving the screen lets go of it too: [onLetGo] is called for that
     * alone, not for [PointerHold.letGo]. A view lets go as it leaves the composition. Both are called on the window's
     * thread, outside a frame.
     *
     * Null where the pointer cannot be held: the window does not have the keyboard, or the system has no way to. A press
     * of a button in a window that does not have it yet brings the keyboard there: held within that press, the pointer is
     * held at once. A window holds it once at a time: another hold lets go of the one before, as if the window had lost
     * the keyboard.
     */
    fun hold(at: Offset? = null, onLetGo: () -> Unit = {}, onMove: (dx: Float, dy: Float) -> Unit): PointerHold?
}

/** The pointer held by a view ([WindowPointer.hold]). */
interface PointerHold {
    /** Whether it is held still. */
    val held: Boolean

    /** Lets go of it; nothing is told of the mouse after this. Does nothing the second time. */
    fun letGo()
}

/**
 * The pointer of the window a view is in, its dialogs' own in a dialog: in the native windows (editor-module-frame's
 * runEditor and runWindow). Null in a browser, and in the JVM's windows, where a view has toolkit-ui's PointerSystem.
 */
val LocalWindowPointer = staticCompositionLocalOf<WindowPointer?> { null }

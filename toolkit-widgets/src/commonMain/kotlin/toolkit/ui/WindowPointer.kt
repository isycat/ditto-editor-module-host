package toolkit.ui

import androidx.compose.runtime.staticCompositionLocalOf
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
     * Holds the pointer until the returned hold is let go of. Meanwhile it is hidden and rests where it was, or in the
     * middle of the window where it was outside it, so the interface under it hears of buttons and the wheel, not of
     * moves; and [onMove] is told how far the mouse itself moved, right and down positive, as often as the window's
     * thread is free to hear of it. That is the mouse's own counts, without the system's acceleration, on Windows and
     * X11, and points, accelerated as the person set the mouse, on macOS. Let go of, the pointer is back where it was
     * and is seen again.
     *
     * The system's window losing the keyboard, closing or leaving the screen lets go of it too: [onLetGo] is called for
     * that alone, not for [PointerHold.letGo]. A view lets go as it leaves the composition. Both are called on the
     * window's thread, outside a frame.
     *
     * Null where the pointer cannot be held: the window does not have the keyboard, or the system has no way to. A
     * window holds it once at a time: another hold lets go of the one before, as if the window had lost the keyboard.
     */
    fun hold(onLetGo: () -> Unit = {}, onMove: (dx: Float, dy: Float) -> Unit): PointerHold?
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

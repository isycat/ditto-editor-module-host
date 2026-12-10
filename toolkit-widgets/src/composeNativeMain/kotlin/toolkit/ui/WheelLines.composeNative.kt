package toolkit.ui

import androidx.compose.ui.input.pointer.DesktopNativeWheel
import androidx.compose.ui.input.pointer.PointerEvent

// As the native window read the system's setting with the turn (DesktopNativeWheel, the JVM's MouseWheelEvent's): its
// lines a notch, or a page where the system scrolls by pages.
actual fun PointerEvent.wheelLines(notches: Float, page: Float): Float {
    val wheel = nativeEvent as? DesktopNativeWheel ?: return notches * 3f
    return if (wheel.byPage) notches * page else notches * wheel.scrollAmount.coerceAtLeast(0)
}

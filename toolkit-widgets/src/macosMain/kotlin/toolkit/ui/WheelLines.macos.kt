package toolkit.ui

import androidx.compose.ui.input.pointer.PointerEvent

// macOS has no lines-a-notch setting: a notch scrolls one line, as the JVM's AWT reads it there (scroll amount 1).
actual fun PointerEvent.wheelLines(notches: Float, page: Float): Float = notches

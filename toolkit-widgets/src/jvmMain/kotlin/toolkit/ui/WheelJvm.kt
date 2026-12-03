package toolkit.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent

/** A desktop's scroll deltas are its wheel's notches already, a trackpad's fractions of one. */
actual fun PointerEvent.wheelNotches(): Offset {
    var sum = Offset.Zero
    for (change in changes) sum += change.scrollDelta
    return sum
}

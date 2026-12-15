package toolkit.ui

import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.SystemPointerIcon

// By their names in the freedesktop cursor specification, which compose-native's windows map to the system's own
// (Windows' size cursors, X11's double arrows).
internal actual val acrossPointerIcon: PointerIcon = SystemPointerIcon("ew-resize")

internal actual val upDownPointerIcon: PointerIcon = SystemPointerIcon("ns-resize")

internal actual val scrollPointerIcon: PointerIcon = SystemPointerIcon("all-scroll")

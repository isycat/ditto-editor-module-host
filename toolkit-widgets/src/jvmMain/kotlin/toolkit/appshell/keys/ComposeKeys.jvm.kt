package toolkit.appshell.keys

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.nativeKeyCode

actual val Key.code: Int get() = nativeKeyCode

// By the same table as elsewhere, which gives each key Compose's own constant (Shift on the left, as Java's location says).
actual fun keyOf(code: Int, right: Boolean): Key = (if (right) RIGHT_KEYS[code] else null) ?: CODE_KEYS[code] ?: Key(code)

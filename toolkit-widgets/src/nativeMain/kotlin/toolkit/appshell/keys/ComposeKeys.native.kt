package toolkit.appshell.keys

import androidx.compose.ui.input.key.Key

actual val Key.code: Int get() = KEY_CODES[this] ?: KeyCodes.UNDEFINED

actual fun keyOf(code: Int, right: Boolean): Key = (if (right) RIGHT_KEYS[code] else null) ?: CODE_KEYS[code] ?: Key.Unknown

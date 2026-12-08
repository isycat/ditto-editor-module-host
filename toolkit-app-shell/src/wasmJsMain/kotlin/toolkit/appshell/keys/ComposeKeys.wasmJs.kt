package toolkit.appshell.keys

import androidx.compose.ui.input.key.Key

actual val Key.code: Int get() = KEY_CODES[this] ?: KeyCodes.UNDEFINED

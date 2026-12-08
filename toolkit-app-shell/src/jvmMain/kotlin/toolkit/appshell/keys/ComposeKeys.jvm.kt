package toolkit.appshell.keys

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.nativeKeyCode

actual val Key.code: Int get() = nativeKeyCode

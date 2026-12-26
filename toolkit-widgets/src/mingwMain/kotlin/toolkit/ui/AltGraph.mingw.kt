package toolkit.ui

import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltGraphPressed

// As compose-native's window read the keyboard's modifiers as the key went down or up.
actual val KeyEvent.isAltGraph: Boolean
    get() = isAltGraphPressed

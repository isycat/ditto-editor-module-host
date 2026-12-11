package toolkit.ui

import androidx.compose.ui.input.key.KeyEvent

// A page sees the character AltGr typed, never AltGr itself.
actual val KeyEvent.isAltGraph: Boolean
    get() = false

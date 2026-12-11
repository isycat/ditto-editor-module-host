package toolkit.ui

import androidx.compose.ui.input.key.KeyEvent

// macOS has no AltGr: Option types the character, and AWT says false there too.
actual val KeyEvent.isAltGraph: Boolean
    get() = false

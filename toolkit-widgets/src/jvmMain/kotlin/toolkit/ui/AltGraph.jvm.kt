package toolkit.ui

import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.key.KeyEvent

actual val KeyEvent.isAltGraph: Boolean
    get() = awtEventOrNull?.isAltGraphDown == true

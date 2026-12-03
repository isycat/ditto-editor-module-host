package toolkit.ui

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.platform.Font

internal actual fun symbolFont(): Font? =
    EditorType::class.java.getResourceAsStream("/fonts/toolkit-symbols.ttf")?.use { Font("Toolkit Symbols", it.readBytes()) }

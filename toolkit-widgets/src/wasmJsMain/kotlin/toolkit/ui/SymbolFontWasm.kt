package toolkit.ui

import androidx.compose.ui.text.font.Font

/** Toolkit Symbols, fetched from beside the page with the interface's letters (showWebApp). */
internal var fetchedSymbolFont: Font? = null

internal actual fun symbolFont(): Font? = fetchedSymbolFont

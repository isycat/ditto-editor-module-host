package toolkit.ui

import androidx.compose.ui.draganddrop.DragAndDropEvent
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.decimalSeparator
import toolkit.files.FilePath

internal actual val decimalSign: String get() = NSLocale.currentLocale.decimalSeparator

// Compose's own macOS window takes no drops from Finder yet: its DragAndDropEvent carries nothing.
internal actual fun DragAndDropEvent.bringsFiles(): Boolean = false

internal actual fun DragAndDropEvent.filesDropped(): List<FilePath> = emptyList()

package toolkit.ui

import toolkit.files.FilePath
import toolkit.files.filePath
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection

// AWT's clipboard, which Compose's text on the JVM uses too.
internal actual fun clipboardText(): String? =
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as String }.getOrNull()

internal actual fun clipboardFiles(): List<FilePath> = runCatching {
    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
    if (!clipboard.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) return@runCatching emptyList()
    (clipboard.getData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<java.io.File>().map { it.toPath().filePath }
}.getOrDefault(emptyList())

internal actual fun putClipboardText(text: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}

package toolkit.ui

import toolkit.files.FilePath
import toolkit.files.filePath
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import javax.swing.ImageIcon

// AWT's clipboard, which Compose's text on the JVM uses too.
internal actual fun clipboardText(): String? =
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as String }.getOrNull()

internal actual fun clipboardFiles(): List<FilePath> = runCatching {
    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
    if (!clipboard.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) return@runCatching emptyList()
    (clipboard.getData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<java.io.File>().map { it.toPath().filePath }
}.getOrDefault(emptyList())

internal actual fun clipboardPicture(): ByteArray? = runCatching {
    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
    if (clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) (clipboard.getData(DataFlavor.imageFlavor) as Image).png() else null
}.getOrNull()

/** This picture, loaded whole, as a PNG file's bytes. */
internal fun Image.png(): ByteArray? {
    val drawn = this as? BufferedImage ?: ImageIcon(this).let { loaded ->
        if (loaded.iconWidth <= 0 || loaded.iconHeight <= 0) return null
        BufferedImage(loaded.iconWidth, loaded.iconHeight, BufferedImage.TYPE_INT_ARGB).also { into ->
            val graphics = into.createGraphics()
            graphics.drawImage(loaded.image, 0, 0, null)
            graphics.dispose()
        }
    }
    val bytes = ByteArrayOutputStream()
    return if (ImageIO.write(drawn, "png", bytes)) bytes.toByteArray() else null
}

internal actual fun putClipboardText(text: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}

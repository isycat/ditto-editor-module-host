@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package toolkit.ui.host

import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.text.AnnotatedString
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection

/** An AWT clipboard as the interface copies to and pastes from it: the system's, or a test's own. */
internal object SceneClipboard {
    /** What it holds is AWT's transferable, as Compose's own windows hand it over. */
    fun of(clipboard: java.awt.datatransfer.Clipboard): Clipboard = object : Clipboard {
        override suspend fun getClipEntry(): ClipEntry? = runCatching { clipboard.getContents(null) }.getOrNull()?.let(::ClipEntry)

        override suspend fun setClipEntry(clipEntry: ClipEntry?) {
            clipboard.setContents(clipEntry?.nativeClipEntry as? java.awt.datatransfer.Transferable ?: StringSelection(""), null)
        }

        override val nativeClipboard: Any get() = clipboard
    }

    /** Its plain text, for the older clipboard text fields made on a TextFieldValue use. */
    @Suppress("DEPRECATION")
    fun textOf(clipboard: java.awt.datatransfer.Clipboard) = object : androidx.compose.ui.platform.ClipboardManager {
        override fun setText(annotatedString: AnnotatedString) = clipboard.setContents(StringSelection(annotatedString.text), null)

        override fun getText(): AnnotatedString? =
            runCatching { clipboard.getData(DataFlavor.stringFlavor) as String }.getOrNull()?.let(::AnnotatedString)
    }
}

package toolkit.ui

import androidx.compose.ui.platform.systemClipboard
import toolkit.files.FilePath

// The clipboard compose-native's window host gives (an X11 selection, the Windows clipboard), the one Compose's text
// copies to and pastes from; before a window gives one, nothing is read or kept.
internal actual fun clipboardText(): String? = systemClipboard?.text()

internal actual fun clipboardFiles(): List<FilePath> = systemClipboard?.files().orEmpty().map(FilePath::of)

internal actual fun clipboardPicture(): ByteArray? = systemClipboard?.picture()

internal actual fun putClipboardText(text: String) {
    systemClipboard?.setText(text)
}

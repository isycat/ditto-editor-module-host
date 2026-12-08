package androidx.compose.ui.platform

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.AnnotatedString

/**
 * The system's clipboard as a native desktop window's host reaches it (an X11 or Wayland selection, the Windows
 * clipboard): plain text, as the JVM desktop's clipboard holds for Compose's text. The host gives it ([systemClipboard])
 * before its window first composes; without one, nothing is copied or pasted.
 */
interface DesktopNativeClipboard {
    fun text(): String?

    fun setText(text: String?)
}

/** The clipboard the window's host gives ([DesktopNativeClipboard]). */
var systemClipboard: DesktopNativeClipboard? = null

// What nativeClipboard gives: the host's DesktopNativeClipboard.
actual typealias NativeClipboard = Any

private object NoClipboard : DesktopNativeClipboard {
    override fun text(): String? = null

    override fun setText(text: String?) {}
}

@Suppress("DEPRECATION")
private class DesktopNativeClipboardManager : ClipboardManager {
    override fun getText(): AnnotatedString? = systemClipboard?.text()?.let { AnnotatedString(it) }

    override fun setText(annotatedString: AnnotatedString) {
        systemClipboard?.setText(annotatedString.text)
    }

    override fun hasText(): Boolean = !systemClipboard?.text().isNullOrEmpty()

    override fun getClip(): ClipEntry? = null

    @Suppress("GetterSetterNames")
    override fun setClip(clipEntry: ClipEntry?) = Unit
}

private class DesktopNativePlatformClipboard : Clipboard {
    override suspend fun getClipEntry(): ClipEntry? = systemClipboard?.text()?.takeIf { it.isNotEmpty() }?.let(ClipEntry::withPlainText)

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        systemClipboard?.setText(clipEntry?.getPlainText())
    }

    override val nativeClipboard: NativeClipboard
        get() = systemClipboard ?: NoClipboard
}

@Suppress("DEPRECATION")
internal actual fun createPlatformClipboardManager(): ClipboardManager = DesktopNativeClipboardManager()

internal actual fun createPlatformClipboard(): Clipboard = DesktopNativePlatformClipboard()

actual class ClipEntry internal constructor(private val plainText: String?) {
    actual val clipMetadata: ClipMetadata
        get() = throw UnsupportedOperationException("a native desktop's clip entry holds plain text alone: getPlainText()")

    @ExperimentalComposeUiApi
    fun getPlainText(): String? = plainText

    companion object {
        @ExperimentalComposeUiApi
        fun withPlainText(text: String): ClipEntry = ClipEntry(text)
    }
}

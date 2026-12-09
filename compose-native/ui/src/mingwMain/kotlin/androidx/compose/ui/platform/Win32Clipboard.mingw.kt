@file:OptIn(ExperimentalForeignApi::class)

package androidx.compose.ui.platform

import kotlinx.cinterop.*
import platform.windows.*

/**
 * The Windows clipboard as text (CF_UNICODETEXT), opened for [owner], a window of the program's: what the program
 * copies it puts there whole, and what another program put there it reads at once.
 */
internal class Win32Clipboard(private val owner: HWND) : DesktopNativeClipboard {
    override fun setText(text: String?) {
        if (OpenClipboard(owner) == 0) return
        try {
            EmptyClipboard()
            if (text == null) return
            val units = text.length + 1
            val memory = GlobalAlloc(GMEM_MOVEABLE.toUInt(), (units * 2).convert()) ?: return
            val target = GlobalLock(memory)?.reinterpret<UShortVar>()
            if (target == null) {
                GlobalFree(memory)
                return
            }
            for (i in text.indices) target[i] = text[i].code.toUShort()
            target[text.length] = 0u
            GlobalUnlock(memory)
            // The clipboard owns the memory once it takes it; where it does not, it is ours to free.
            if (SetClipboardData(CF_UNICODETEXT.toUInt(), memory) == null) GlobalFree(memory)
        } finally {
            CloseClipboard()
        }
    }

    override fun text(): String? {
        if (IsClipboardFormatAvailable(CF_UNICODETEXT.toUInt()) == 0 || OpenClipboard(owner) == 0) return null
        try {
            val memory = GetClipboardData(CF_UNICODETEXT.toUInt()) ?: return null
            val source = GlobalLock(memory)?.reinterpret<UShortVar>() ?: return null
            try {
                return source.reinterpret<WCHARVar>().toKString()
            } finally {
                GlobalUnlock(memory)
            }
        } finally {
            CloseClipboard()
        }
    }
}

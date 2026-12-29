@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.windows.CP_ACP
import platform.windows.ExpandEnvironmentStringsW
import platform.windows.MultiByteToWideChar
import toolkit.files.FilePath

internal actual object ShortcutSystem {
    actual fun isAlias(file: FilePath): Boolean = false

    actual fun letters(letters: ByteArray): String = if (letters.isEmpty()) "" else memScoped {
        // Never more letters than there are bytes.
        val wide = allocArray<UShortVar>(letters.size)
        val count = letters.usePinned { MultiByteToWideChar(CP_ACP.convert(), 0u, it.addressOf(0), letters.size, wide, letters.size) }
        CharArray(count) { wide[it].toInt().toChar() }.concatToString()
    }

    actual fun expanded(path: String): String = memScoped {
        val size = ExpandEnvironmentStringsW(path, null, 0u)
        if (size == 0u) return path
        val wide = allocArray<UShortVar>(size.toInt())
        if (ExpandEnvironmentStringsW(path, wide, size) == 0u) path else wide.toKString()
    }
}

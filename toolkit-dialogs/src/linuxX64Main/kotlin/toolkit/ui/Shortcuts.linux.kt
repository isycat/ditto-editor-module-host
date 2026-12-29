package toolkit.ui

import toolkit.files.FilePath

/** Linux has links alone, which its file calls follow. */
internal actual object ShortcutSystem {
    actual fun isAlias(file: FilePath): Boolean = false

    actual fun letters(letters: ByteArray): String = letters.decodeToString()

    actual fun expanded(path: String): String = path
}

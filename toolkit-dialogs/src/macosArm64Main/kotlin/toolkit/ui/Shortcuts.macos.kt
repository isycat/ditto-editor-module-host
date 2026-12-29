@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsAliasFileKey
import platform.Foundation.NSURLIsSymbolicLinkKey
import toolkit.files.FilePath

internal actual object ShortcutSystem {
    actual fun isAlias(file: FilePath): Boolean {
        val about = NSURL.fileURLWithPath(file.text).resourceValuesForKeys(listOf(NSURLIsAliasFileKey, NSURLIsSymbolicLinkKey), null) ?: return false
        // The system calls a link an alias too, and follows it by itself.
        return (about[NSURLIsAliasFileKey] as? NSNumber)?.boolValue == true && (about[NSURLIsSymbolicLinkKey] as? NSNumber)?.boolValue != true
    }

    actual fun letters(letters: ByteArray): String = letters.decodeToString()

    actual fun expanded(path: String): String = path
}

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.toKString
import platform.posix._wgetenv
import platform.windows.GetFileAttributesW
import platform.windows.FILE_ATTRIBUTE_DIRECTORY
import platform.windows.INVALID_FILE_ATTRIBUTES
import platform.windows.SW_SHOWNORMAL
import platform.windows.ShellExecuteW
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.wcstr
import toolkit.files.FilePath

/**
 * Explorer shows a file selected in its directory's window (`/select,` and the path in quotes, as one parameter, which is
 * how Explorer reads it), and opens a directory, started by ShellExecuteW in UTF-16, as the JVM's fallback starts it.
 */
internal actual fun showInFileManager(path: String): Boolean {
    val windowsPath = path.replace('/', '\\')
    val parameters = if (isDirectory(windowsPath)) "\"$windowsPath\"" else "/select,\"$windowsPath\""
    // ShellExecuteW says it started the program by a value above 32.
    val result = ShellExecuteW(null, "open", "explorer.exe", parameters, null, SW_SHOWNORMAL)
    return (result?.rawValue?.toLong() ?: 0L) > 32
}

/** A link or a file opened as Explorer opens it: ShellExecuteW's `open`, the program the system has for the link's or file's kind. */
internal actual fun openForPerson(target: String, isLink: Boolean): Boolean {
    val result = ShellExecuteW(null, "open", if (isLink) target else target.replace('/', '\\'), null, null, SW_SHOWNORMAL)
    return (result?.rawValue?.toLong() ?: 0L) > 32
}

private fun isDirectory(path: String): Boolean {
    val attributes = GetFileAttributesW(path)
    return attributes != INVALID_FILE_ATTRIBUTES && attributes and FILE_ATTRIBUTE_DIRECTORY.convert() != 0u
}

/** `Documents` in the person's profile where they have one, else their profile. */
actual fun documentsDirectory(): FilePath {
    val profile = memScoped { _wgetenv("USERPROFILE".wcstr.ptr)?.toKString() } ?: "C:\\"
    val documents = profile.trimEnd('\\') + "\\Documents"
    return FilePath.of(if (isDirectory(documents)) documents else profile)
}
